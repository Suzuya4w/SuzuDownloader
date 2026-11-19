package com.suzu.downloader.data.model

enum class AppLanguage(val code: String) {
    SYSTEM(""),
    ENGLISH("en"),
    INDONESIAN("id");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
        }
    }
}
