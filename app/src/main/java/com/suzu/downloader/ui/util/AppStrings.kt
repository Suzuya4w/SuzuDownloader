package com.suzu.downloader.ui.util

import android.content.Context
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Lightweight, unit-test-safe localization helper for non-Composable layers
 * (scrapers, download engines, RAR/ZIP streaming, ViewModels, and repositories).
 *
 * At runtime, resolves strings through [LocaleHelper.getLocalizedContext] so every
 * format label and error message matches the user's active in-app language (EN / ID).
 * In JVM unit tests where [init] has not been called, returns the English [fallback].
 */
object AppStrings {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext ?: context
    }

    fun get(@StringRes resId: Int, fallback: String): String {
        val ctx = appContext ?: return fallback
        return try {
            LocaleHelper.getLocalizedContext(ctx).getString(resId)
        } catch (_: Throwable) {
            fallback
        }
    }

    fun get(@StringRes resId: Int, fallback: String, vararg formatArgs: Any): String {
        val ctx = appContext ?: return formatFallback(fallback, *formatArgs)
        return try {
            LocaleHelper.getLocalizedContext(ctx).getString(resId, *formatArgs)
        } catch (_: Throwable) {
            formatFallback(fallback, *formatArgs)
        }
    }

    private fun formatFallback(template: String, vararg args: Any): String {
        return try {
            if (args.isEmpty()) template else String.format(Locale.US, template, *args)
        } catch (_: Throwable) {
            template
        }
    }
}
