package com.suzu.downloader.ui.util

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import com.suzu.downloader.data.model.AppLanguage
import java.util.Locale

object LocaleHelper {

    fun getLocale(appLanguage: AppLanguage): Locale {
        return when (appLanguage) {
            AppLanguage.ENGLISH -> Locale.forLanguageTag("en")
            AppLanguage.INDONESIAN -> Locale.forLanguageTag("id")
            AppLanguage.SYSTEM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val systemLocales = android.content.res.Resources.getSystem().configuration.locales
                    if (!systemLocales.isEmpty) systemLocales[0] else Locale.getDefault()
                } else {
                    @Suppress("DEPRECATION")
                    android.content.res.Resources.getSystem().configuration.locale ?: Locale.getDefault()
                }
            }
        }
    }

    fun applyLocale(context: Context, appLanguage: AppLanguage): Context {
        if (appLanguage == AppLanguage.SYSTEM) {
            return context
        }
        val locale = getLocale(appLanguage)
        Locale.setDefault(locale)

        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
