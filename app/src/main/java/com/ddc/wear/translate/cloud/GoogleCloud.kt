package com.ddc.wear.translate.cloud

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import com.ddc.wear.translate.data.AppJson

/** The Google Cloud APIs the app talks to. All three accept the same API key. */
enum class CloudService { TRANSLATION, SPEECH, VOICE }

/** Why a call to Google Cloud did not succeed, in terms the user can act on. */
enum class CloudError {
    /** No API key has been set up yet. */
    NO_KEY,
    /** Google does not know this key. */
    INVALID_KEY,
    /** The API is not enabled in the key's Google Cloud project. */
    API_DISABLED,
    /** The project has no billing account (the free quota still requires one). */
    BILLING,
    /** The key's restrictions (API list, Android app) forbid this call. */
    KEY_RESTRICTED,
    /** Quota exhausted or too many requests. */
    QUOTA,
    /** Google refused the request itself, e.g. an unsupported language. */
    BAD_REQUEST,
    /** No connection, or it dropped. */
    NETWORK,
    /** Google's side failed. */
    SERVER,
    /** Without a key: Google is limiting or refusing its free web translation for now. */
    FREE_REFUSED,
    UNKNOWN,
}

class CloudException(
    val error: CloudError,
    val service: CloudService,
    val httpCode: Int = 0,
    val detail: String? = null,
    cause: Throwable? = null,
) : IOException("$service: $error${detail?.let { " ($it)" } ?: ""}", cause)

/** Where the three services live; replaced by a local server in tests. */
data class CloudEndpoints(
    val translation: String = "https://translation.googleapis.com",
    val speech: String = "https://speech.googleapis.com",
    val voice: String = "https://texttospeech.googleapis.com",
    /** Google Translate's keyless web endpoint, used while no key is set up. */
    val web: String = WebTranslationEngine.DEFAULT_BASE,
) {
    fun of(service: CloudService): String = when (service) {
        CloudService.TRANSLATION -> translation
        CloudService.SPEECH -> speech
        CloudService.VOICE -> voice
    }

    companion object {
        /** Every service on one host, as the test server does. */
        fun single(base: String): CloudEndpoints = base.trimEnd('/').let { CloudEndpoints(it, it, it, it) }
    }
}

/**
 * Who is calling: sent with every request so that the API key can be restricted, in the Google
 * Cloud console, to this very app (package name + SHA-1 of the signing certificate).
 */
data class AppIdentity(val packageName: String, val certificateSha1: String)

/** Thin JSON-over-HTTPS client for Google Cloud, authenticated with an API key. */
class GoogleCloud(
    private val http: OkHttpClient,
    private val apiKey: () -> String,
    private val identity: AppIdentity?,
    private val endpoints: () -> CloudEndpoints = { CloudEndpoints() },
) {
    val hasKey: Boolean get() = apiKey().isNotBlank()

    suspend fun get(service: CloudService, path: String): JsonObject =
        call(service, path, null)

    suspend fun post(service: CloudService, path: String, body: JsonObject): JsonObject =
        call(service, path, body)

    private suspend fun call(service: CloudService, path: String, body: JsonObject?): JsonObject {
        val key = apiKey().trim()
        if (key.isEmpty()) throw CloudException(CloudError.NO_KEY, service)

        val request = Request.Builder()
            .url(endpoints().of(service) + path)
            .header("X-Goog-Api-Key", key)
            .apply {
                if (identity != null) {
                    header("X-Android-Package", identity.packageName)
                    header("X-Android-Cert", identity.certificateSha1)
                }
                if (body != null) post(body.toString().toRequestBody(JSON))
            }
            .build()

        val response = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            throw CloudException(CloudError.NETWORK, service, cause = e)
        }
        response.use {
            val text = try {
                it.body.string()
            } catch (e: IOException) {
                throw CloudException(CloudError.NETWORK, service, cause = e)
            }
            if (!it.isSuccessful) throw failure(service, it.code, text)
            return try {
                AppJson.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                throw CloudException(CloudError.SERVER, service, it.code, "unreadable answer", e)
            }
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Turns one of Google's error answers into something the UI can explain. */
        fun failure(service: CloudService, httpCode: Int, body: String): CloudException {
            val root = runCatching { AppJson.parseToJsonElement(body).jsonObject["error"] as? JsonObject }.getOrNull()
            val message = (root?.get("message") as? JsonPrimitive)?.content.orEmpty()
            val status = (root?.get("status") as? JsonPrimitive)?.content.orEmpty()
            val reasons = buildSet {
                for (list in listOf("details", "errors")) {
                    (root?.get(list) as? JsonArray)?.forEach { item ->
                        ((item as? JsonObject)?.get("reason") as? JsonPrimitive)?.content?.let { add(it.uppercase()) }
                    }
                }
            }
            fun reason(vararg names: String) = names.any { it.uppercase() in reasons }
            val text = message.lowercase()

            val error = when {
                reason("API_KEY_INVALID") || "api key not valid" in text || "api key expired" in text ->
                    CloudError.INVALID_KEY
                reason("SERVICE_DISABLED", "accessNotConfigured") || "has not been used in project" in text ||
                    "it is disabled" in text -> CloudError.API_DISABLED
                reason("BILLING_DISABLED", "billingNotEnabled") || "billing" in text -> CloudError.BILLING
                reason(
                    "API_KEY_SERVICE_BLOCKED",
                    "API_KEY_ANDROID_APP_BLOCKED",
                    "API_KEY_IP_ADDRESS_BLOCKED",
                    "API_KEY_HTTP_REFERRER_BLOCKED",
                    "API_KEY_IOS_APP_BLOCKED",
                ) || "are blocked" in text -> CloudError.KEY_RESTRICTED
                httpCode == 429 || status == "RESOURCE_EXHAUSTED" || reason(
                    "RATE_LIMIT_EXCEEDED",
                    "rateLimitExceeded",
                    "userRateLimitExceeded",
                    "dailyLimitExceeded",
                    "quotaExceeded",
                ) -> CloudError.QUOTA
                // An unknown caller: the key was not sent or not recognised at all.
                reason("ACCESS_DENIED") || "unregistered callers" in text || httpCode == 401 ->
                    CloudError.INVALID_KEY
                httpCode == 403 -> CloudError.KEY_RESTRICTED
                httpCode == 400 || httpCode == 404 -> CloudError.BAD_REQUEST
                httpCode >= 500 -> CloudError.SERVER
                else -> CloudError.UNKNOWN
            }
            return CloudException(error, service, httpCode, message.ifBlank { null })
        }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}

internal fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
