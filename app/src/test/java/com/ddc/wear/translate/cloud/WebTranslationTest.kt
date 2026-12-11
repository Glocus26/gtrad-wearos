package com.ddc.wear.translate.cloud

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The keyless web translation against a local server that answers like Google's does. */
class WebTranslationTest {
    private val server = MockWebServer()
    private lateinit var engine: WebTranslationEngine

    @Before
    fun setUp() {
        server.start()
        engine = WebTranslationEngine(OkHttpClient()) { server.url("/").toString() }
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    private fun failureOf(block: suspend () -> Unit): CloudException = try {
        runBlocking { block() }
        fail("expected a CloudException")
        throw AssertionError()
    } catch (e: CloudException) {
        e
    }

    @Test
    fun aSentence_isAskedLikeTheWebsiteDoes() = runBlocking {
        enqueue("""[[["Where is the train station?","Où se trouve la gare ?",null,null,10]],null,"fr",null,null,null,1,[],[["fr"],null,[1],["fr"]]]""")

        val translated = engine.translate("Où se trouve la gare ?", "fr", "en")

        assertEquals("Where is the train station?", translated.text)
        assertNull(translated.detectedSource)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/translate_a/single", request.url.encodedPath)
        assertEquals("gtx", request.url.queryParameter("client"))
        assertEquals("fr", request.url.queryParameter("sl"))
        assertEquals("en", request.url.queryParameter("tl"))
        assertEquals("t", request.url.queryParameter("dt"))
        assertEquals("Où se trouve la gare ?", request.url.queryParameter("q"))
        assertNull(request.headers["X-Goog-Api-Key"])
    }

    @Test
    fun severalSentences_arePutBackTogether_andTheLanguageIsDetected() = runBlocking {
        enqueue("""[[["Hello. ","Bonjour. ",null,null,10],["Thank you very much!","Merci beaucoup !",null,null,3]],null,"fr"]""")

        val translated = engine.translate("Bonjour. Merci beaucoup !", null, "en")

        assertEquals("Hello. Thank you very much!", translated.text)
        assertEquals("fr", translated.detectedSource)
        assertEquals("auto", server.takeRequest().url.queryParameter("sl"))
    }

    @Test
    fun oldLanguageCodes_areBroughtUpToDate() = runBlocking {
        enqueue("""[[["Hello","שלום",null,null,10]],null,"iw"]""")

        assertEquals("he", engine.translate("שלום", null, "en").detectedSource)
    }

    @Test
    fun aLongText_goesInTheBodyOfTheRequest() = runBlocking {
        val long = "Une phrase assez longue pour la montre. ".repeat(60)
        enqueue("""[[["A long text.","x",null,null,10]],null,"fr"]""")

        engine.translate(long, "fr", "en")

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertNull(request.url.queryParameter("q"))
        assertTrue(request.body!!.utf8().startsWith("q=Une"))
    }

    @Test
    fun theSameLanguageOnBothSides_needsNoRequest() = runBlocking {
        assertEquals("Bonjour", engine.translate("Bonjour", "fr", "fr").text)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun googleTurningUsAway_isToldApart() {
        enqueue("<html><head><title>Sorry...</title></head><body>unusual traffic</body></html>", code = 429)
        assertEquals(CloudError.FREE_REFUSED, failureOf { engine.translate("Bonjour", "fr", "en") }.error)

        // The same page sometimes comes with a plain 200.
        enqueue("<html><head><title>Sorry...</title></head></html>")
        assertEquals(CloudError.FREE_REFUSED, failureOf { engine.translate("Bonjour", "fr", "en") }.error)

        enqueue("", code = 403)
        assertEquals(CloudError.FREE_REFUSED, failureOf { engine.translate("Bonjour", "fr", "en") }.error)
    }

    @Test
    fun otherFailures_keepTheirMeaning() {
        enqueue("", code = 400)
        assertEquals(CloudError.BAD_REQUEST, failureOf { engine.translate("Bonjour", "fr", "qqq") }.error)

        enqueue("", code = 503)
        assertEquals(CloudError.SERVER, failureOf { engine.translate("Bonjour", "fr", "en") }.error)

        enqueue("[[],null,\"fr\"]")
        assertEquals(CloudError.SERVER, failureOf { engine.translate("Bonjour", "fr", "en") }.error)

        server.close()
        assertEquals(CloudError.NETWORK, failureOf { engine.translate("Bonjour", "fr", "en") }.error)
    }

    @Test
    fun thereIsNoListOfLanguagesToFetch() = runBlocking {
        assertTrue(engine.languages("fr").isEmpty())
        assertEquals(0, server.requestCount)
    }
}
