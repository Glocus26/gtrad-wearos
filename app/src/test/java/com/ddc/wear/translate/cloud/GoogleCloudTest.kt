package com.ddc.wear.translate.cloud

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The Google Cloud client against a local server that answers like Google does. */
class GoogleCloudTest {
    private val server = MockWebServer()
    private var key = "AIzaSyTestKeyTestKeyTestKeyTestKeyTest12"
    private lateinit var cloud: GoogleCloud
    private lateinit var engine: CloudTranslationEngine

    @Before
    fun setUp() {
        server.start()
        cloud = GoogleCloud(
            http = OkHttpClient(),
            apiKey = { key },
            identity = AppIdentity("com.ddc.wear.translate", "0A1B2C"),
            endpoints = { CloudEndpoints.single(server.url("/").toString()) },
        )
        engine = CloudTranslationEngine(cloud)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("cloud/$name")!!.readText()

    private fun failureOf(block: suspend () -> Unit): CloudException = try {
        runBlocking { block() }
        fail("expected a CloudException")
        throw AssertionError()
    } catch (e: CloudException) {
        e
    }

    // ───────────────────────────── Translation ─────────────────────────────

    @Test
    fun translate_sendsTextAndLanguages_andReadsTheAnswer() = runBlocking {
        enqueue("""{"data":{"translations":[{"translatedText":"Where is the train station?"}]}}""")

        val result = engine.translate("Où se trouve la gare ?", "fr", "en")

        assertEquals("Where is the train station?", result.text)
        assertNull(result.detectedSource)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/language/translate/v2", request.url.encodedPath)
        // The key travels in a header, never in the URL (URLs end up in logs).
        assertNull(request.url.queryParameter("key"))
        assertEquals(key, request.headers["X-Goog-Api-Key"])
        assertEquals("com.ddc.wear.translate", request.headers["X-Android-Package"])
        assertEquals("0A1B2C", request.headers["X-Android-Cert"])
        assertTrue(request.headers["Content-Type"]!!.startsWith("application/json"))
        val body = request.json()
        assertEquals("Où se trouve la gare ?", body["q"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("fr", body["source"]!!.jsonPrimitive.content)
        assertEquals("en", body["target"]!!.jsonPrimitive.content)
        // Without this Google answers in HTML: "l&#39;addition".
        assertEquals("text", body["format"]!!.jsonPrimitive.content)
    }

    @Test
    fun translate_withoutSource_letsGoogleDetect() = runBlocking {
        enqueue("""{"data":{"translations":[{"translatedText":"שלום","detectedSourceLanguage":"iw"}]}}""")

        val result = engine.translate("Hello", null, "fr")

        // Google still answers with the old code for Hebrew.
        assertEquals("he", result.detectedSource)
        assertTrue("source" !in server.takeRequest().json())
    }

    @Test
    fun translate_sameLanguageOnBothSides_doesNotCallGoogle() = runBlocking {
        val result = engine.translate("Bonjour", "fr", "fr")

        assertEquals("Bonjour", result.text)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun translate_answerWithoutTranslation_isAServerError() {
        enqueue("""{"data":{"translations":[]}}""")
        assertEquals(CloudError.SERVER, failureOf { engine.translate("Hello", "en", "fr") }.error)
    }

    @Test
    fun unreadableAnswer_isAServerError() {
        enqueue("<html>captive portal</html>")
        assertEquals(CloudError.SERVER, failureOf { engine.translate("Hello", "en", "fr") }.error)
    }

    @Test
    fun noKey_failsWithoutCallingGoogle() {
        key = "  "
        val failure = failureOf { engine.translate("Hello", "en", "fr") }

        assertEquals(CloudError.NO_KEY, failure.error)
        assertEquals(CloudService.TRANSLATION, failure.service)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun serverGone_isANetworkError() {
        server.close()
        assertEquals(CloudError.NETWORK, failureOf { engine.translate("Hello", "en", "fr") }.error)
    }

    // ───────────────────────────── Languages ─────────────────────────────

    @Test
    fun languages_areNamedInTheAskedLanguage_withoutDuplicates() = runBlocking {
        enqueue(
            """{"data":{"languages":[
                {"language":"en","name":"Anglais"},
                {"language":"iw","name":"Hébreu"},
                {"language":"he","name":"Hébreu"},
                {"language":"zh","name":"Chinois (simplifié)"},
                {"language":"zh-CN","name":"Chinois (simplifié)"},
                {"name":"no code"}
            ]}}""",
        )

        val languages = engine.languages("fr")

        assertEquals(listOf("en", "he", "zh-CN"), languages.map { it.code })
        assertEquals("Anglais", languages.first().name)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/language/translate/v2/languages", request.url.encodedPath)
        assertEquals("fr", request.url.queryParameter("target"))
    }

    @Test
    fun languages_whenGoogleCannotNameThemInThatLanguage_fallBackToCodes() = runBlocking {
        enqueue("""{"error":{"code":400,"message":"Invalid Value","status":"INVALID_ARGUMENT"}}""", code = 400)
        enqueue("""{"data":{"languages":[{"language":"en"},{"language":"fr"}]}}""")

        val languages = engine.languages("br")

        assertEquals(listOf("en", "fr"), languages.map { it.code })
        server.takeRequest()
        assertNull(server.takeRequest().url.queryParameter("target"))
    }

    // ───────────────────────────── Errors, as Google words them ─────────────────────────────

    @Test
    fun realAnswers_keyMissingOrUnknown() {
        // Captured from translation.googleapis.com, speech.googleapis.com, texttospeech.googleapis.com.
        assertEquals(CloudError.INVALID_KEY, GoogleCloud.failure(CloudService.TRANSLATION, 403, fixture("translate_no_key.json")).error)
        assertEquals(CloudError.INVALID_KEY, GoogleCloud.failure(CloudService.TRANSLATION, 400, fixture("translate_invalid_key.json")).error)
        assertEquals(CloudError.INVALID_KEY, GoogleCloud.failure(CloudService.SPEECH, 400, fixture("speech_invalid_key.json")).error)
        assertEquals(CloudError.INVALID_KEY, GoogleCloud.failure(CloudService.VOICE, 400, fixture("tts_invalid_key.json")).error)
    }

    @Test
    fun apiNotEnabled() {
        val body = """{"error":{"code":403,"message":"Cloud Translation API has not been used in project 123 before or it is disabled. Enable it by visiting https://console.developers.google.com/apis/api/translate.googleapis.com/overview?project=123 then retry.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"SERVICE_DISABLED","domain":"googleapis.com"}]}}"""
        val failure = GoogleCloud.failure(CloudService.TRANSLATION, 403, body)

        assertEquals(CloudError.API_DISABLED, failure.error)
        assertEquals(403, failure.httpCode)
        assertTrue(failure.detail!!.startsWith("Cloud Translation API has not been used"))
    }

    @Test
    fun billingMissing() {
        val body = """{"error":{"code":403,"message":"This API method requires billing to be enabled. Please enable billing on project #123.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"BILLING_DISABLED"}]}}"""
        assertEquals(CloudError.BILLING, GoogleCloud.failure(CloudService.TRANSLATION, 403, body).error)
    }

    @Test
    fun keyRestrictions() {
        val service = """{"error":{"code":403,"message":"Requests to this API translate.googleapis.com method google.cloud.translate.v2.TranslateService.TranslateText are blocked.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"API_KEY_SERVICE_BLOCKED"}]}}"""
        val app = """{"error":{"code":403,"message":"Requests from this Android client application <empty> are blocked.","status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"API_KEY_ANDROID_APP_BLOCKED"}]}}"""
        assertEquals(CloudError.KEY_RESTRICTED, GoogleCloud.failure(CloudService.TRANSLATION, 403, service).error)
        assertEquals(CloudError.KEY_RESTRICTED, GoogleCloud.failure(CloudService.SPEECH, 403, app).error)
        // A refusal that says nothing more is a restriction too.
        assertEquals(CloudError.KEY_RESTRICTED, GoogleCloud.failure(CloudService.VOICE, 403, """{"error":{"code":403,"message":"The caller does not have permission"}}""").error)
    }

    @Test
    fun quota() {
        val daily = """{"error":{"code":403,"message":"Daily Limit Exceeded","errors":[{"message":"Daily Limit Exceeded","domain":"usageLimits","reason":"dailyLimitExceeded"}]}}"""
        val rate = """{"error":{"code":429,"message":"Quota exceeded for quota metric 'v2 and v3 general model characters' of service 'translate.googleapis.com'.","status":"RESOURCE_EXHAUSTED"}}"""
        assertEquals(CloudError.QUOTA, GoogleCloud.failure(CloudService.TRANSLATION, 403, daily).error)
        assertEquals(CloudError.QUOTA, GoogleCloud.failure(CloudService.TRANSLATION, 429, rate).error)
    }

    @Test
    fun otherAnswers() {
        assertEquals(CloudError.BAD_REQUEST, GoogleCloud.failure(CloudService.TRANSLATION, 400, """{"error":{"code":400,"message":"Invalid Value","status":"INVALID_ARGUMENT"}}""").error)
        assertEquals(CloudError.SERVER, GoogleCloud.failure(CloudService.TRANSLATION, 503, "Service Unavailable").error)
        assertEquals(CloudError.INVALID_KEY, GoogleCloud.failure(CloudService.TRANSLATION, 401, "").error)
        assertEquals(CloudError.UNKNOWN, GoogleCloud.failure(CloudService.TRANSLATION, 418, "").error)
    }

    @Test
    fun errorsReachTheCaller_withTheService() {
        enqueue(fixture("translate_invalid_key.json"), code = 400)
        val failure = failureOf { engine.translate("Hello", "en", "fr") }

        assertEquals(CloudError.INVALID_KEY, failure.error)
        assertEquals(CloudService.TRANSLATION, failure.service)
        assertEquals(400, failure.httpCode)
    }

    // ───────────────────────────── Testing a key ─────────────────────────────

    @Test
    fun check_translationAndVoice_listWithoutSpendingQuota() = runBlocking {
        enqueue("""{"data":{"languages":[{"language":"en","name":"English"}]}}""")
        enqueue("""{"voices":[]}""")

        assertNull(cloud.check(CloudService.TRANSLATION))
        assertNull(cloud.check(CloudService.VOICE))
        assertEquals("/language/translate/v2/languages", server.takeRequest().url.encodedPath)
        assertEquals("/v1/voices", server.takeRequest().url.encodedPath)
    }

    @Test
    fun check_speech_emptyAudioRefused_meansTheDoorIsOpen() = runBlocking {
        enqueue("""{"error":{"code":400,"message":"RecognitionAudio not set.","status":"INVALID_ARGUMENT"}}""", code = 400)
        assertNull(cloud.check(CloudService.SPEECH))
        assertEquals("/v1/speech:recognize", server.takeRequest().url.encodedPath)

        enqueue("""{"error":{"code":403,"message":"Cloud Speech-to-Text API has not been used in project 123 before or it is disabled.","status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}""", code = 403)
        assertEquals(CloudError.API_DISABLED, cloud.check(CloudService.SPEECH))
    }
}
