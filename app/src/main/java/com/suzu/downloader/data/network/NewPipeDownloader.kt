package com.suzu.downloader.data.network

import com.suzu.downloader.data.repository.CookieStorageRepository
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException

class NewPipeDownloader(
    private val clientProvider: () -> OkHttpClient = { NetworkClientProvider.defaultClient },
) : Downloader() {

    constructor(client: OkHttpClient) : this({ client })

    @Throws(IOException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val reqBuilder = okhttp3.Request.Builder().url(url)

        headers.forEach { (headerName, headerValues) ->
            if (headerValues.size == 1) {
                reqBuilder.header(headerName, headerValues[0])
            } else if (headerValues.size > 1) {
                reqBuilder.removeHeader(headerName)
                for (v in headerValues) {
                    reqBuilder.addHeader(headerName, v)
                }
            }
        }

        val hasCookieHeader = headers.keys.any { it.equals("Cookie", ignoreCase = true) }
        if (!hasCookieHeader && isYouTubeDomain(url)) {
            val ytCookie = CookieStorageRepository.getSavedCookie(CookieStorageRepository.PLATFORM_YOUTUBE)
            if (!ytCookie.isNullOrBlank()) {
                reqBuilder.header("Cookie", ytCookie)
            }
        }

        val requestBody = dataToSend?.let {
            it.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
        }

        when (httpMethod.uppercase()) {
            "GET" -> reqBuilder.get()
            "HEAD" -> reqBuilder.head()
            "POST" -> reqBuilder.post(requestBody ?: ByteArray(0).toRequestBody(null))
            "PUT" -> reqBuilder.put(requestBody ?: ByteArray(0).toRequestBody(null))
            "DELETE" -> reqBuilder.delete(requestBody)
            else -> throw IOException("Unsupported HTTP method: $httpMethod")
        }

        val okResponse = clientProvider().newCall(reqBuilder.build()).execute()
        val responseBodyString = okResponse.body?.string().orEmpty()
        val latestUrl = okResponse.request.url.toString()

        return Response(
            okResponse.code,
            okResponse.message,
            okResponse.headers.toMultimap(),
            responseBodyString,
            latestUrl
        )
    }

    private fun isYouTubeDomain(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be") || lower.contains("googlevideo.com")
    }
}
