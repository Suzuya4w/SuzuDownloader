package com.suzu.downloader.ui.util

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import java.util.Locale

object LocaleHelper {

    fun getLocale(appLanguage: AppLanguage): Locale {
        return when (appLanguage) {
            AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.INDONESIAN -> Locale.forLanguageTag("in-ID")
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

    fun wrapBaseContext(newBase: Context): Context {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(newBase)
        return applyLocale(newBase, appLanguage)
    }

    fun applyOverrideLocale(context: Context, overrideConfiguration: Configuration?) {
        if (overrideConfiguration != null) {
            val appLanguage = UserPreferencesRepository.getAppLanguageSync(context)
            if (appLanguage != AppLanguage.SYSTEM) {
                val locale = getLocale(appLanguage)
                overrideConfiguration.setLocale(locale)
                overrideConfiguration.setLayoutDirection(locale)
            }
        }
    }

    fun createLocalizedContextWrapper(context: Context, locale: Locale): Context {
        val config = Configuration(context.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val configContext = context.createConfigurationContext(config)
        return object : ContextWrapper(context) {
            override fun getResources(): Resources = configContext.resources
            override fun getAssets(): AssetManager = configContext.assets
        }
    }

    fun getLocalizedContext(context: Context): Context {
        val lang = UserPreferencesRepository.getAppLanguageSync(context)
        return applyLocale(context, lang)
    }
}
