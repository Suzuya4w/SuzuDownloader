package com.suzu.downloader.data.model

enum class AppLanguage(val code: String) {
    SYSTEM(""),
    ENGLISH("en"),
    INDONESIAN("id");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            if (code.equals("in", ignoreCase = true) || code.equals("id", ignoreCase = true)) {
                return INDONESIAN
            }
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
        }
    }
}
