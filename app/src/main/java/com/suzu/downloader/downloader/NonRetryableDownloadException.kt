package com.suzu.downloader.downloader

import java.io.IOException

/**
 * Exception untuk kesalahan permanen yang tidak boleh di-retry sebagai putus jaringan
 * (misalnya server mengembalikan halaman HTML tak terduga alih-alih media/file biner,
 * atau respons HTTP 4xx permanen seperti 404 Not Found).
 */
class NonRetryableDownloadException(
    message: String,
    val isUnexpectedHtml: Boolean = false,
) : IOException(message)
