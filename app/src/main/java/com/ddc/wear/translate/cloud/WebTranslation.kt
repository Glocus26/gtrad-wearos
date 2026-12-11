package com.ddc.wear.translate.cloud

import com.ddc.wear.translate.data.AppJson
import com.ddc.wear.translate.data.Language
import com.ddc.wear.translate.data.Languages
import java.io.IOException
import kotlinx.serialization.json.JsonArray
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Google Translate without an API key: the endpoint behind translate.google.com and the browser
 * extensions. Same translations as the website, free, but not an official API: Google may limit
 * or refuse it at any time (it then answers 429 and a "Sorry..." page), which is reported as
 * [CloudError.FREE_REFUSED]. Used only while no Google Cloud key is set up.
 *
 * Answer: `[[["Hello","Bonjour",...],["world.","monde.",...]],null,"fr",...]`, one inner array
 * per sentence, then the source language.
 */
class WebTranslationEngine(
    private val http: OkHttpClient,
    private val base: () -> String = { DEFAULT_BASE },
) : TranslationEngine {

    override suspend fun translate(text: String, source: String?, target: String): Translated {
        if (source != null && Languages.normalize(source) == Languages.normalize(target)) {
            return Translated(text)
        }
        val url = (base().trimEnd('/') + "/translate_a/single").toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("client", "gtx")
            ?.addQueryParameter("sl", source ?: "auto")
            ?.addQueryParameter("tl", target)
            ?.addQueryParameter("dt", "t")
            ?: throw failure(CloudError.UNKNOWN, detail = "bad address")
        // A sentence travels in the address, as the website does; a long text would not fit.
        val short = url.build().newBuilder().addQueryParameter("q", text).build()
        val request = if (short.toString().length <= MAX_URL_LENGTH) {
            Request.Builder().url(short).build()
        } else {
            Request.Builder().url(url.build()).post(FormBody.Builder().add("q", text).build()).build()
        }

        val response = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            throw failure(CloudError.NETWORK, cause = e)
        }
        response.use {
            val body = try {
                it.body.string()
            } catch (e: IOException) {
                throw failure(CloudError.NETWORK, cause = e)
            }
            if (!it.isSuccessful) {
                throw when {
                    it.code == 429 || it.code == 403 -> failure(CloudError.FREE_REFUSED, it.code)
                    it.code == 400 || it.code == 404 -> failure(CloudError.BAD_REQUEST, it.code)
                    it.code >= 500 -> failure(CloudError.SERVER, it.code)
                    else -> failure(CloudError.UNKNOWN, it.code)
                }
            }
            val root = try {
                AppJson.parseToJsonElement(body) as JsonArray
            } catch (e: Exception) {
                // Not the usual answer (a web page, for instance): Google is turning us away.
                throw failure(CloudError.FREE_REFUSED, it.code, "unreadable answer", e)
            }
            val sentences = (root.getOrNull(0) as? JsonArray).orEmpty()
            val translated = sentences.joinToString("") { sentence -> (sentence as? JsonArray)?.getOrNull(0).string().orEmpty() }
            if (translated.isEmpty()) throw failure(CloudError.SERVER, it.code, "no translation in answer")
            val detected = root.getOrNull(2).string()?.let(Languages::normalize)
            return Translated(translated, detected.takeIf { source == null })
        }
    }

    /** This endpoint has no list of languages: the built-in one stays in use. */
    override suspend fun languages(displayLanguage: String): List<Language> = emptyList()

    private fun failure(error: CloudError, code: Int = 0, detail: String? = null, cause: Throwable? = null) =
        CloudException(error, CloudService.TRANSLATION, code, detail, cause)

    companion object {
        const val DEFAULT_BASE = "https://translate.googleapis.com"

        /** Well under what Google's front ends accept in an address. */
        private const val MAX_URL_LENGTH = 1800
    }
}
