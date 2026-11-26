#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "archive.h"
#include "archive_entry.h"

#define READ_BUF_SIZE (64 * 1024)

#define RES_OK 0
#define RES_CANCELLED -1
#define RES_NOT_FOUND -2
#define RES_ENCRYPTED -3
#define RES_ARCHIVE_ERROR -4
#define RES_IO_ERROR -5

typedef struct {
    JNIEnv *env;
    jobject callback_obj;
    jmethodID mid_read;
    jmethodID mid_seek;
    jmethodID mid_on_bytes_written;
    jbyteArray io_buffer;
    uint8_t native_buf[READ_BUF_SIZE];
    int cancelled;
} suzu_rar_ctx;

static void normalize_slashes(char *s) {
    if (!s) return;
    for (char *p = s; *p; ++p) {
        if (*p == '\\') *p = '/';
    }
}

static int paths_match(const char *entry_path, const char *target_path) {
    if (!entry_path || !target_path) return 0;
    char *norm_entry = strdup(entry_path);
    char *norm_target = strdup(target_path);
    if (!norm_entry || !norm_target) {
        free(norm_entry);
        free(norm_target);
        return strcmp(entry_path, target_path) == 0;
    }
    normalize_slashes(norm_entry);
    normalize_slashes(norm_target);

    const char *e = norm_entry;
    const char *t = norm_target;
    while (*e == '/') e++;
    while (*t == '/') t++;

    int eq = (strcmp(e, t) == 0);
    free(norm_entry);
    free(norm_target);
    return eq;
}

static la_ssize_t suzu_read_cb(struct archive *a, void *client_data, const void **buff) {
    (void)a;
    suzu_rar_ctx *ctx = (suzu_rar_ctx *)client_data;
    if (ctx->cancelled) {
        return -1;
    }

    jint n = (*ctx->env)->CallIntMethod(ctx->env, ctx->callback_obj, ctx->mid_read, ctx->io_buffer);
    if ((*ctx->env)->ExceptionCheck(ctx->env)) {
        (*ctx->env)->ExceptionClear(ctx->env);
        ctx->cancelled = 1;
        return -1;
    }
    if (n < 0) {
        ctx->cancelled = 1;
        return -1;
    }
    if (n == 0) {
        *buff = NULL;
        return 0;
    }
    if (n > READ_BUF_SIZE) {
        n = READ_BUF_SIZE;
    }
    (*ctx->env)->GetByteArrayRegion(ctx->env, ctx->io_buffer, 0, n, (jbyte *)ctx->native_buf);
    if ((*ctx->env)->ExceptionCheck(ctx->env)) {
        (*ctx->env)->ExceptionClear(ctx->env);
        ctx->cancelled = 1;
        return -1;
    }
    *buff = ctx->native_buf;
    return (la_ssize_t)n;
}

static la_int64_t suzu_seek_cb(struct archive *a, void *client_data, la_int64_t offset, int whence) {
    (void)a;
    suzu_rar_ctx *ctx = (suzu_rar_ctx *)client_data;
    if (ctx->cancelled) {
        return ARCHIVE_FATAL;
    }
    jlong pos = (*ctx->env)->CallLongMethod(
        ctx->env, ctx->callback_obj, ctx->mid_seek, (jlong)offset, (jint)whence
    );
    if ((*ctx->env)->ExceptionCheck(ctx->env)) {
        (*ctx->env)->ExceptionClear(ctx->env);
        ctx->cancelled = 1;
        return ARCHIVE_FATAL;
    }
    if (pos < 0) {
        return ARCHIVE_FATAL;
    }
    return (la_int64_t)pos;
}

static la_int64_t suzu_skip_cb(struct archive *a, void *client_data, la_int64_t request) {
    (void)a;
    suzu_rar_ctx *ctx = (suzu_rar_ctx *)client_data;
    if (ctx->cancelled) {
        return 0;
    }
    jlong cur = (*ctx->env)->CallLongMethod(
        ctx->env, ctx->callback_obj, ctx->mid_seek, (jlong)0, (jint)1 /* SEEK_CUR */
    );
    if ((*ctx->env)->ExceptionCheck(ctx->env) || cur < 0) {
        if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
        return 0;
    }
    jlong next = (*ctx->env)->CallLongMethod(
        ctx->env, ctx->callback_obj, ctx->mid_seek, (jlong)request, (jint)1 /* SEEK_CUR */
    );
    if ((*ctx->env)->ExceptionCheck(ctx->env) || next < cur) {
        if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
        return 0;
    }
    return (la_int64_t)(next - cur);
}

static int write_all_fd(int fd, const uint8_t *data, size_t len) {
    size_t written = 0;
    while (written < len) {
        ssize_t w = write(fd, data + written, len - written);
        if (w < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        written += (size_t)w;
    }
    return 0;
}

static int write_zeros_fd(int fd, la_int64_t count) {
    uint8_t zeros[4096];
    memset(zeros, 0, sizeof(zeros));
    la_int64_t rem = count;
    while (rem > 0) {
        size_t chunk = (size_t)(rem > (la_int64_t)sizeof(zeros) ? (la_int64_t)sizeof(zeros) : rem);
        if (write_all_fd(fd, zeros, chunk) != 0) return -1;
        rem -= (la_int64_t)chunk;
    }
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_suzu_downloader_scraper_RarArchiveBridge_nativeStreamEntryToFile(
    JNIEnv *env,
    jclass clazz,
    jobject callback_obj,
    jstring target_entry_name,
    jstring output_path
) {
    (void)clazz;
    if (!callback_obj || !target_entry_name || !output_path) {
        return RES_ARCHIVE_ERROR;
    }

    jclass cb_cls = (*env)->GetObjectClass(env, callback_obj);
    if (!cb_cls) return RES_ARCHIVE_ERROR;

    jmethodID mid_read = (*env)->GetMethodID(env, cb_cls, "read", "([B)I");
    jmethodID mid_seek = (*env)->GetMethodID(env, cb_cls, "seek", "(JI)J");
    jmethodID mid_on_written = (*env)->GetMethodID(env, cb_cls, "onBytesWritten", "(J)Z");
    (*env)->DeleteLocalRef(env, cb_cls);

    if (!mid_read || !mid_seek || !mid_on_written) {
        return RES_ARCHIVE_ERROR;
    }

    const char *c_target = (*env)->GetStringUTFChars(env, target_entry_name, NULL);
    const char *c_out_path = (*env)->GetStringUTFChars(env, output_path, NULL);
    if (!c_target || !c_out_path) {
        if (c_target) (*env)->ReleaseStringUTFChars(env, target_entry_name, c_target);
        if (c_out_path) (*env)->ReleaseStringUTFChars(env, output_path, c_out_path);
        return RES_ARCHIVE_ERROR;
    }

    jbyteArray io_buf = (*env)->NewByteArray(env, READ_BUF_SIZE);
    if (!io_buf) {
        (*env)->ReleaseStringUTFChars(env, target_entry_name, c_target);
        (*env)->ReleaseStringUTFChars(env, output_path, c_out_path);
        return RES_IO_ERROR;
    }

    suzu_rar_ctx *ctx = (suzu_rar_ctx *)calloc(1, sizeof(suzu_rar_ctx));
    if (!ctx) {
        (*env)->DeleteLocalRef(env, io_buf);
        (*env)->ReleaseStringUTFChars(env, target_entry_name, c_target);
        (*env)->ReleaseStringUTFChars(env, output_path, c_out_path);
        return RES_IO_ERROR;
    }
    ctx->env = env;
    ctx->callback_obj = callback_obj;
    ctx->mid_read = mid_read;
    ctx->mid_seek = mid_seek;
    ctx->mid_on_bytes_written = mid_on_written;
    ctx->io_buffer = io_buf;
    ctx->cancelled = 0;

    struct archive *a = archive_read_new();
    int result = RES_NOT_FOUND;

    if (!a) {
        result = RES_ARCHIVE_ERROR;
        goto cleanup;
    }

    archive_read_support_format_rar(a);
    archive_read_support_format_rar5(a);
    archive_read_set_read_callback(a, suzu_read_cb);
    archive_read_set_seek_callback(a, suzu_seek_cb);
    archive_read_set_skip_callback(a, suzu_skip_cb);
    archive_read_set_callback_data(a, ctx);

    if (archive_read_open1(a) != ARCHIVE_OK) {
        result = ctx->cancelled ? RES_CANCELLED : RES_ARCHIVE_ERROR;
        goto cleanup;
    }

    struct archive_entry *entry = NULL;
    int hdr_rc;
    while ((hdr_rc = archive_read_next_header(a, &entry)) == ARCHIVE_OK) {
        if (ctx->cancelled) {
            result = RES_CANCELLED;
            goto cleanup;
        }

        const char *entry_name = archive_entry_pathname_utf8(entry);
        if (!entry_name) {
            entry_name = archive_entry_pathname(entry);
        }

        if (paths_match(entry_name, c_target)) {
            if (archive_entry_is_encrypted(entry)) {
                result = RES_ENCRYPTED;
                goto cleanup;
            }

            int fd = open(c_out_path, O_WRONLY | O_CREAT | O_TRUNC, 0600);
            if (fd < 0) {
                result = RES_IO_ERROR;
                goto cleanup;
            }

            const void *block_buf = NULL;
            size_t block_size = 0;
            la_int64_t block_offset = 0;
            la_int64_t current_written = 0;
            int data_rc;

            while ((data_rc = archive_read_data_block(a, &block_buf, &block_size, &block_offset)) == ARCHIVE_OK) {
                if (ctx->cancelled) {
                    close(fd);
                    result = RES_CANCELLED;
                    goto cleanup;
                }
                if (block_offset > current_written) {
                    if (write_zeros_fd(fd, block_offset - current_written) != 0) {
                        close(fd);
                        result = RES_IO_ERROR;
                        goto cleanup;
                    }
                    current_written = block_offset;
                }
                if (block_size > 0 && block_buf != NULL) {
                    if (write_all_fd(fd, (const uint8_t *)block_buf, block_size) != 0) {
                        close(fd);
                        result = RES_IO_ERROR;
                        goto cleanup;
                    }
                    current_written += (la_int64_t)block_size;
                }

                jboolean keep_going = (*env)->CallBooleanMethod(
                    env, callback_obj, mid_on_written, (jlong)current_written
                );
                if ((*env)->ExceptionCheck(env)) {
                    (*env)->ExceptionClear(env);
                    ctx->cancelled = 1;
                    close(fd);
                    result = RES_CANCELLED;
                    goto cleanup;
                }
                if (!keep_going) {
                    ctx->cancelled = 1;
                    close(fd);
                    result = RES_CANCELLED;
                    goto cleanup;
                }
            }

            close(fd);
            if (ctx->cancelled) {
                result = RES_CANCELLED;
            } else if (data_rc == ARCHIVE_EOF) {
                result = RES_OK;
            } else {
                const char *err = archive_error_string(a);
                if (err && (strstr(err, "Passphrase") || strstr(err, "passphrase") || strstr(err, "encrypted"))) {
                    result = RES_ENCRYPTED;
                } else {
                    result = RES_ARCHIVE_ERROR;
                }
            }
            goto cleanup;
        }

        if (archive_read_data_skip(a) != ARCHIVE_OK) {
            result = ctx->cancelled ? RES_CANCELLED : RES_ARCHIVE_ERROR;
            goto cleanup;
        }
    }

    if (ctx->cancelled) {
        result = RES_CANCELLED;
    } else if (hdr_rc == ARCHIVE_EOF) {
        result = RES_NOT_FOUND;
    } else {
        const char *err = archive_error_string(a);
        if (err && (strstr(err, "Passphrase") || strstr(err, "passphrase") || strstr(err, "encrypted"))) {
            result = RES_ENCRYPTED;
        } else {
            result = RES_ARCHIVE_ERROR;
        }
    }

cleanup:
    if (a) {
        archive_read_free(a);
    }
    (*env)->DeleteLocalRef(env, io_buf);
    (*env)->ReleaseStringUTFChars(env, target_entry_name, c_target);
    (*env)->ReleaseStringUTFChars(env, output_path, c_out_path);
    free(ctx);
    return result;
}
