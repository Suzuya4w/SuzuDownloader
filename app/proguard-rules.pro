# Suzu Downloader ProGuard / R8 Rules

# Kotlin Standard Library & Coroutines
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }
-keep class kotlin.text.** { *; }
-keep class kotlin.collections.** { *; }
-keep class kotlin.jvm.** { *; }
-keep class kotlin.reflect.** { *; }
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**

-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# AndroidX Core & Startup
-keep class androidx.startup.** { *; }
-dontwarn androidx.startup.**

# WorkManager
-keep class androidx.work.WorkManagerInitializer { *; }
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends androidx.work.InputMerger { *; }
-dontwarn androidx.work.**

# Room Database
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
-keep class * extends androidx.room.migration.Migration
-keep @androidx.room.Dao interface * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomOpenDelegate { *; }
-keep class * extends androidx.room.SharedSQLiteStatement { *; }
-keep class androidx.room.** { *; }

# App Models & Entities
-keep class com.suzu.downloader.data.local.entity.** { *; }
-keep class com.suzu.downloader.data.model.** { *; }

# Native JNI Bridges & Callbacks
-keep class com.suzu.downloader.adblock.BraveAdblockBridge { *; }
-keep class com.suzu.downloader.scraper.RarArchiveBridge { *; }
-keep class com.suzu.downloader.scraper.RarArchiveBridge$* { *; }
-keep class * implements com.suzu.downloader.scraper.RarArchiveBridge$RarStreamCallback {
    public int read(byte[]);
    public long seek(long, int);
    public boolean onBytesWritten(long);
}

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }

# Jsoup
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# Coil Image Loader
-keep class coil.** { *; }
-dontwarn coil.**

# NewPipeExtractor (YouTube Native Extractor & JS Engine)
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.**

# Prevent R8 single-caller inlining from merging extracted Compose overlays,
# effects, state helpers, and modals back into VideoPlayerSlide (which can exceed
# 256 DEX registers and trigger an R8 register-allocator VerifyError on ART).
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerOverlaysKt {
    public static *** *(...);
}
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerOverlaysKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.ComposableSingletons$VideoPlayerOverlaysKt { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.ComposableSingletons$VideoPlayerOverlaysKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoChapterSponsorOverlaysKt {
    public static *** *(...);
}
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoChapterSponsorOverlaysKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerState { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerStateKt {
    public static *** *(...);
}
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerStateKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerEffectsKt {
    public static *** *(...);
}
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerEffectsKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerSurfaceAndModalsKt {
    public static *** *(...);
}
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.VideoPlayerSurfaceAndModalsKt$* { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.ComposableSingletons$VideoPlayerSurfaceAndModalsKt { *; }
-keep,allowobfuscation class com.suzu.downloader.ui.viewer.ComposableSingletons$VideoPlayerSurfaceAndModalsKt$* { *; }


