package com.ddc.wear.translate.ui

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.ddc.wear.translate.LaunchRequest
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.data.Entry
import com.ddc.wear.translate.data.KeySource
import com.ddc.wear.translate.data.Language
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.Request
import com.ddc.wear.translate.data.ResultState
import com.ddc.wear.translate.data.VoiceInput
import com.ddc.wear.translate.data.VoiceOutput
import com.ddc.wear.translate.speech.VoiceError
import com.ddc.wear.translate.speech.VoiceEvent
import com.ddc.wear.translate.speech.VoiceState
import com.ddc.wear.translate.FakeModels
import com.ddc.wear.translate.data.ModelState
import kotlinx.coroutines.CompletableDeferred
import com.ddc.wear.translate.ui.screens.ApiKeyContent
import com.ddc.wear.translate.ui.screens.OfflineContent
import com.ddc.wear.translate.ui.screens.PhoneEntry
import com.ddc.wear.translate.ui.screens.OfflineRow
import com.ddc.wear.translate.ui.screens.ConversationContent
import com.ddc.wear.translate.ui.screens.FullScreenTextContent
import com.ddc.wear.translate.ui.screens.KeyTest
import com.ddc.wear.translate.ui.screens.LanguagePickerContent
import com.ddc.wear.translate.ui.screens.ListenContent
import com.ddc.wear.translate.ui.screens.ResultContent
import com.ddc.wear.translate.ui.screens.Turn
import java.util.Locale
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every screen on a Pixel Watch 2 sized display, saves a screenshot of each
 * (`app/build/screens`), and walks through what the app is for, end to end, against the pretend
 * Google Translate, a scripted microphone and a silent speaker.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PIXEL_WATCH, application = android.app.Application::class)
class ScreensTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        allowMicrophone()
    }

    private fun launch(app: TestApp, request: LaunchRequest? = null) {
        compose.setContent { TranslateApp(app.container, dynamicColor = false, launchRequest = request) }
        compose.waitForIdle()
    }

    private fun scrollDown(times: Int = 1, fraction: Float = 0.55f) {
        repeat(times) {
            topWindow().performTouchInput {
                swipeUp(startY = bottom * 0.75f, endY = bottom * (0.75f - fraction), durationMillis = 400)
            }
            compose.waitForIdle()
        }
    }

    /** The dialog when one is open, the screen otherwise. */
    private fun topWindow() = compose.onAllNodes(isRoot()).onLast()

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Scrolls down until the node is on screen, far enough from the edge to be tapped, and taps it. */
    private fun tap(node: () -> SemanticsNodeInteraction) {
        fun onScreen() = try {
            node().assertIsDisplayed()
            true
        } catch (e: AssertionError) {
            false
        }
        repeat(14) { if (!onScreen()) scrollDown(fraction = 0.35f) }
        val screenHeight = compose.activity.resources.displayMetrics.heightPixels
        // Too close to the bottom edge to be tapped for sure: bring it up a little.
        if (node().fetchSemanticsNode().boundsInRoot.center.y > screenHeight * 0.82f) scrollDown(fraction = 0.3f)
        node().performClick()
        compose.waitForIdle()
    }

    private fun tap(text: String) = tap { compose.onNodeWithText(text) }

    private fun tapIcon(description: String) = tap { compose.onNodeWithContentDescription(description) }

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** What the watch's keyboard screen sends back when the user confirms [text]. */
    private fun typeOnKeyboard(text: String) {
        compose.activityRule.scenario.onActivity { activity ->
            val started = shadowOf(activity).nextStartedActivityForResult
            assertNotNull("the keyboard was not opened", started)
            val data = Intent()
            RemoteInput.addResultsToIntent(
                arrayOf(RemoteInput.Builder("text").build()),
                data,
                Bundle().apply { putCharSequence("text", text) },
            )
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, data)
        }
        compose.waitForIdle()
    }

    /** The user's answer to "allow the microphone?". */
    @Suppress("DEPRECATION")
    private fun answerPermission(granted: Boolean) {
        compose.activityRule.scenario.onActivity { activity ->
            val request = shadowOf(activity).lastRequestedPermission
            assertNotNull("the permission was not asked for", request)
            activity.onRequestPermissionsResult(
                request.requestCode,
                request.requestedPermissions,
                intArrayOf(if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED),
            )
            // What the system does when its question closes; without it, Android refuses the
            // next request by itself ("can request only one set of permissions at a time").
            ReflectionHelpers.setField(Activity::class.java, activity, "mHasCurrentPermissionsRequest", false)
        }
        compose.waitForIdle()
    }

    // ───────────────────────────── Home ─────────────────────────────

    @Test
    fun home() {
        val app = TestApp()
        launch(app)
        compose.onNodeWithText("Google Translate").assertIsDisplayed()
        compose.onNodeWithText("French").assertIsDisplayed()
        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithContentDescription("Speak").assertIsDisplayed()
        compose.shot("home_1")
        scrollDown()
        compose.shot("home_2")
        scrollDown()
        compose.shot("home_3")
        scrollDown(2)
        compose.shot("home_4")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun home_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app)
        compose.onNodeWithText("Google Traduction").assertIsDisplayed()
        compose.onNodeWithText("Français").assertIsDisplayed()
        compose.onNodeWithText("Anglais").assertIsDisplayed()
        compose.shot("home_fr_1")
        scrollDown()
        compose.shot("home_fr_2")
        scrollDown(3)
        compose.shot("home_fr_3")
    }

    @Test
    @Config(qualifiers = PIXEL_WATCH_LARGE)
    fun home_large_screen() {
        launch(TestApp())
        compose.shot("home_large")
    }

    @Test
    fun home_first_launch() {
        val app = TestApp(seed = false)
        launch(app)
        compose.onNodeWithText("Settings").assertIsDisplayed()
        assertFalse(shown("Recent"))
        compose.shot("home_first_launch")
    }

    @Test
    fun without_an_api_key_translating_leads_to_the_key_screen() {
        val app = TestApp(apiKey = "", engine = null, seed = false)
        launch(app)
        compose.shot("home_no_key")

        tapIcon("Type")
        typeOnKeyboard("Merci beaucoup")

        compose.onNodeWithText("API key needed").assertIsDisplayed()
        tap("API key")
        compose.onNodeWithText("No API key").assertIsDisplayed()
        compose.shot("api_key_none_app")
    }

    @Test
    fun without_an_api_key_the_settings_say_so() {
        val app = TestApp(apiKey = "", engine = null, seed = false)
        launch(app)
        tap("Settings")
        tap("None: offline only")

        compose.onNodeWithText("No API key").assertIsDisplayed()
    }

    @Test
    fun swapping_languages() {
        val app = TestApp()
        launch(app)

        tapIcon("Swap languages")

        assertEquals("en" to "fr", app.settings.source to app.settings.target)
    }

    // ───────────────────────────── Languages ─────────────────────────────

    @Test
    fun choosing_languages() {
        val app = TestApp()
        launch(app)

        tap("French")
        compose.onNodeWithText("Translate from").assertIsDisplayed()
        compose.shot("languages_from_1")
        scrollDown()
        compose.shot("languages_from_2")
        tap("Detect language")

        assertEquals(Languages.AUTO, app.settings.source)
        compose.onNodeWithText("Detect").assertIsDisplayed()
        compose.shot("home_detect")

        tap("English")
        compose.onNodeWithText("Translate to").assertIsDisplayed()
        assertFalse(shown("Detect language"))
        tap("Albanian")

        assertEquals("sq", app.settings.target)
        assertEquals(listOf("sq"), app.settings.recent)
        compose.onNodeWithText("Albanian").assertIsDisplayed()

        // Recently used languages come first next time.
        tap("Albanian")
        compose.onNodeWithText("Recent").assertIsDisplayed()
        compose.shot("languages_to_recent")
    }

    @Test
    fun searching_a_language() {
        val app = TestApp()
        launch(app)
        tap("English")

        tap("Search")
        typeOnKeyboard("japa")

        compose.onNodeWithText("« japa »").assertIsDisplayed()
        compose.shot("languages_search")
        tap("Japanese")
        assertEquals("ja", app.settings.target)
    }

    @Test
    fun language_search_results() {
        val languages = Languages.sorted(Languages.bundled.map { Language(it, Languages.displayName(it, Locale.ENGLISH)) }, Locale.ENGLISH)
        var query by mutableStateOf("chin")
        compose.setScreen {
            LanguagePickerContent(forSource = false, selected = "zh-CN", recent = emptyList(), languages = languages, query = query, {}, {}, {})
        }
        compose.shot("languages_search_chinese")
        assertTrue(shown("Chinese (Simplified)") || shown("Simplified Chinese"))

        query = "zzzz"
        compose.waitForIdle()
        compose.onNodeWithText("No language by that name.").assertIsDisplayed()
        compose.shot("languages_search_none")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun languages_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app)
        tap("Français")
        compose.onNodeWithText("Traduire depuis").assertIsDisplayed()
        compose.shot("languages_fr_1")
        scrollDown(2)
        compose.shot("languages_fr_2")
    }

    // ───────────────────────────── Voice ─────────────────────────────

    @Test
    fun speaking_a_sentence_translates_it_and_reads_it_aloud() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Partial("Pouvez-vous"), VoiceEvent.Final("Pouvez-vous m'aider ?"))
        launch(app)

        tapIcon("Speak")

        compose.onNodeWithText("Can you help me?").assertIsDisplayed()
        compose.onNodeWithText("Pouvez-vous m'aider ?").assertIsDisplayed()
        assertEquals(listOf("fr"), app.watch.languages)
        assertEquals(listOf("Can you help me?" to "en"), app.speaker.spoken)
        assertEquals("Pouvez-vous m'aider ?", app.entries.first().sourceText)
        assertEquals(5, app.entries.size)
        compose.shot("result_speaking")
    }

    @Test
    fun tapping_the_microphone_ends_the_sentence() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Level(0.7f), VoiceEvent.Partial("Merci"))
        app.watch.waitForStop = true
        app.watch.afterStop = listOf(VoiceEvent.Processing, VoiceEvent.Final("Merci beaucoup"))
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("Merci").assertIsDisplayed()
        compose.onNodeWithText("French").assertIsDisplayed()
        compose.shot("listen_app")
        tapIcon("Done speaking")

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    @Test
    fun leaving_the_listening_screen_closes_the_microphone() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready)
        app.watch.hang = true
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("Speak now").assertIsDisplayed()
        back()

        assertEquals(1, app.watch.cancelled)
        compose.onNodeWithContentDescription("Speak").assertIsDisplayed()
    }

    @Test
    fun nothing_heard_offers_to_try_again_or_type() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Failed(VoiceError.NO_SPEECH))
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("Didn't catch that").assertIsDisplayed()

        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Merci beaucoup"))
        tapIcon("Retry")

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    @Test
    fun microphone_refused_is_explained() {
        allowMicrophone(false)
        val app = TestApp()
        launch(app)

        tapIcon("Speak")
        answerPermission(granted = false)

        compose.onNodeWithText("Microphone not allowed").assertIsDisplayed()
        compose.onNodeWithText("Allow the microphone").assertIsDisplayed()
        assertTrue(app.watch.languages.isEmpty())
        compose.shot("listen_no_permission_app")
    }

    @Test
    fun microphone_refused_can_be_asked_again() {
        allowMicrophone(false)
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Merci beaucoup"))
        launch(app)
        tapIcon("Speak")
        answerPermission(granted = false)

        // The question was closed by mistake: the button asks it again.
        compose.onNodeWithText("Allow the microphone").performClick()
        compose.waitForIdle()
        answerPermission(granted = true)

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    @Test
    fun microphone_refused_for_good_leads_to_the_settings() {
        allowMicrophone(false)
        val app = TestApp()
        launch(app)
        tapIcon("Speak")
        // A person takes a moment to refuse.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        answerPermission(granted = false)
        assertEquals(null, startedSettings())

        // Asked again and read before refusing: still no detour.
        compose.onNodeWithText("Allow the microphone").performClick()
        compose.waitForIdle()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        answerPermission(granted = false)
        assertEquals(null, startedSettings())

        // Android now answers by itself, at once: only the settings can change it.
        compose.onNodeWithText("Allow the microphone").performClick()
        answerPermission(granted = false)
        assertEquals("package:com.ddc.wear.translate", startedSettings())
    }

    /** The app whose system settings page was opened, if any. */
    private fun startedSettings(): String? {
        var data: String? = null
        compose.activityRule.scenario.onActivity { activity ->
            var intent = shadowOf(activity).nextStartedActivity
            while (intent != null) {
                if (intent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) data = intent.dataString
                intent = shadowOf(activity).nextStartedActivity
            }
        }
        return data
    }

    @Test
    fun microphone_allowed_when_asked_starts_listening() {
        allowMicrophone(false)
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Merci beaucoup"))
        launch(app)

        tapIcon("Speak")
        assertTrue(app.watch.languages.isEmpty())
        answerPermission(granted = true)

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    @Test
    fun a_language_the_watch_cannot_hear_says_what_to_do() {
        val app = TestApp()
        app.container.choice.setSource("zu")
        app.watch.events = listOf(VoiceEvent.Failed(VoiceError.LANGUAGE))
        launch(app)

        tapIcon("Speak")

        compose.onNodeWithText("Dictation not available").assertIsDisplayed()
        compose.shot("listen_language_app")
        tap("Voice input")
        compose.onNodeWithText("The best way available").assertIsDisplayed()
    }

    @Test
    fun with_detect_the_watch_listens_in_its_own_language() {
        val app = TestApp()
        app.container.settings.update { it.copy(source = Languages.AUTO, target = "fr") }
        app.watch.events = listOf(VoiceEvent.Final("Thank you very much"))
        launch(app)

        tapIcon("Speak")

        assertEquals(listOf("en"), app.watch.languages)
        compose.onNodeWithText("Merci beaucoup").assertIsDisplayed()
        compose.onNodeWithText("English · detected").assertIsDisplayed()
        compose.shot("result_detected")
    }

    @Test
    fun listening_states() {
        var state by mutableStateOf<VoiceState>(VoiceState.Listening("fr"))
        compose.setScreen { ListenContent(state, "French", {}, {}, {}, {}, {}) }
        compose.onNodeWithText("One moment…").assertIsDisplayed()
        compose.shot("listen_starting")

        state = VoiceState.Listening("fr", ready = true, level = 0.8f)
        compose.onNodeWithText("Speak now").assertIsDisplayed()
        compose.shot("listen_ready")

        state = VoiceState.Listening("fr", ready = true, partial = "Où se trouve la gare", level = 0.5f)
        compose.shot("listen_partial")

        state = VoiceState.Listening("fr", ready = true, partial = "Bonjour, je voudrais un café s'il vous plaît, et aussi un croissant", level = 0.3f)
        compose.shot("listen_partial_long")

        state = VoiceState.Listening(
            "fr",
            ready = true,
            partial = "Bonjour, je voudrais un café s'il vous plaît, et aussi un croissant, deux pains au chocolat " +
                "et une baguette pas trop cuite si vous en avez encore à cette heure-ci",
        )
        compose.shot("listen_partial_very_long")

        state = VoiceState.Listening("fr", ready = true, partial = "Où se trouve la gare", processing = true)
        compose.shot("listen_processing")

        state = VoiceState.Listening("fr", ready = true, processing = true)
        compose.onNodeWithText("Got it…").assertIsDisplayed()
        compose.shot("listen_processing_empty")
    }

    @Test
    fun listening_failures() {
        var state by mutableStateOf<VoiceState>(VoiceState.Failed("fr", VoiceError.NO_SPEECH))
        var language by mutableStateOf("French")
        compose.setScreen { ListenContent(state, language, {}, {}, {}, {}, {}) }
        compose.shot("listen_no_speech")

        state = VoiceState.Failed("fr", VoiceError.NETWORK)
        compose.shot("listen_network")

        state = VoiceState.Failed("fr", VoiceError.NO_PERMISSION)
        compose.shot("listen_no_permission")
        scrollDown()
        compose.shot("listen_no_permission_2")

        language = "Zulu"
        state = VoiceState.Failed("zu", VoiceError.LANGUAGE)
        compose.shot("listen_language")
        scrollDown()
        compose.shot("listen_language_2")

        state = VoiceState.Failed("fr", VoiceError.UNAVAILABLE)
        compose.shot("listen_unavailable")

        state = VoiceState.Failed("fr", VoiceError.CLOUD, CloudException(CloudError.API_DISABLED, CloudService.SPEECH))
        compose.shot("listen_cloud_disabled")

        state = VoiceState.Failed("fr", VoiceError.OTHER)
        compose.shot("listen_failed")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun listening_french() {
        var state by mutableStateOf<VoiceState>(VoiceState.Listening("fr", ready = true, level = 0.8f))
        compose.setScreen { ListenContent(state, "Français", {}, {}, {}, {}, {}) }
        compose.shot("listen_fr_ready")
        state = VoiceState.Listening("fr", ready = true, partial = "Où se trouve la gare", level = 0.5f)
        compose.shot("listen_fr_partial")
        state = VoiceState.Failed("fr", VoiceError.NO_SPEECH)
        compose.shot("listen_fr_no_speech")
        state = VoiceState.Failed("zu", VoiceError.LANGUAGE)
        compose.shot("listen_fr_language")
    }

    // ───────────────────────────── Keyboard ─────────────────────────────

    @Test
    fun typing_a_sentence_translates_it() {
        val app = TestApp()
        launch(app)

        tapIcon("Type")
        typeOnKeyboard("  Pouvez-vous m'aider ?  ")

        compose.onNodeWithText("Can you help me?").assertIsDisplayed()
        assertEquals(listOf("Can you help me?" to "en"), app.speaker.spoken)

        // Tapping the original corrects it.
        tap("Pouvez-vous m'aider ?")
        typeOnKeyboard("Merci beaucoup")

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
        assertEquals("Merci beaucoup", app.entries.first().sourceText)
    }

    @Test
    fun backing_out_of_the_keyboard_changes_nothing() {
        val app = TestApp()
        launch(app)

        tapIcon("Type")
        compose.activityRule.scenario.onActivity { activity ->
            val started = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_CANCELED, null)
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Speak").assertIsDisplayed()
        assertEquals(4, app.entries.size)
    }

    // ───────────────────────────── Result ─────────────────────────────

    private fun entry(
        source: String,
        translated: String,
        sourceLang: String = "fr",
        targetLang: String = "en",
        detected: Boolean = false,
        starred: Boolean = false,
        offline: Boolean = false,
    ) = Entry(1, sourceLang, targetLang, source, translated, detected, offline, 0, starred)

    @Test
    fun result_states() {
        val request = Request("Où se trouve la gare ?", "fr", "en")
        var state by mutableStateOf<ResultState>(ResultState.Loading(request))
        var speaking by mutableStateOf<String?>(null)
        var problem by mutableStateOf<String?>(null)
        compose.setScreen {
            ResultContent(state, "French", "English", speaking, problem, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        compose.onNodeWithText("Translating to English…").assertIsDisplayed()
        compose.shot("result_loading")

        state = ResultState.Done(request, entry(request.text, "Where is the train station?"))
        compose.onNodeWithText("Where is the train station?").assertIsDisplayed()
        compose.shot("result_1")
        scrollDown()
        compose.shot("result_2")
        scrollDown(2)
        compose.shot("result_3")

        state = ResultState.Done(request, entry(request.text, "Where is the train station?", starred = true, offline = true))
        speaking = "Where is the train station?"
        problem = "The watch's volume is at zero."
        compose.shot("result_starred_speaking_problem_end")
    }

    @Test
    fun result_short_and_long() {
        var state by mutableStateOf<ResultState>(ResultState.Done(Request("Merci", "fr", "ja"), entry("Merci", "ありがとう", targetLang = "ja")))
        var target by mutableStateOf("Japanese")
        compose.setScreen { ResultContent(state, "French", target, null, null, {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        compose.shot("result_short")

        val long = "Bonjour, je voudrais réserver une table pour quatre personnes ce soir vers vingt heures, " +
            "de préférence en terrasse si le temps le permet, et savoir si vous avez des plats végétariens."
        val translated = "Hello, I would like to book a table for four people this evening around eight o'clock, " +
            "preferably on the terrace if the weather permits, and to know if you have vegetarian dishes."
        target = "English"
        state = ResultState.Done(Request(long, "fr", "en"), entry(long, translated))
        compose.shot("result_long_1")
        scrollDown()
        compose.shot("result_long_2")
        scrollDown()
        compose.shot("result_long_3")
    }

    @Test
    fun result_in_another_script_shows_it_in_latin_letters_too() {
        var state by mutableStateOf<ResultState>(
            ResultState.Done(
                Request("Où se trouve la gare de Tokyo ?", "fr", "ja"),
                entry("Où se trouve la gare de Tokyo ?", "東京駅はどこですか？", targetLang = "ja"),
            ),
        )
        var target by mutableStateOf("Japanese")
        var romanized by mutableStateOf<String?>("Tōkyō eki wa doko desu ka?")
        compose.setScreen {
            ResultContent(state, "French", target, null, null, {}, {}, {}, {}, {}, {}, {}, {}, {}, romanized = romanized)
        }
        compose.onNodeWithText("Tōkyō eki wa doko desu ka?").assertIsDisplayed()
        compose.shot("result_romanized_japanese")

        state = ResultState.Done(
            Request("Merci beaucoup", "fr", "ru"),
            entry("Merci beaucoup", "Большое спасибо", targetLang = "ru"),
        )
        target = "Russian"
        romanized = "Bol'shoye spasibo"
        compose.shot("result_romanized_russian")
    }

    @Test
    fun the_romanization_follows_a_translation_into_japanese() {
        val app = TestApp()
        app.container.choice.setTarget("ja")
        launch(app)
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Combien ça coûte ?"))
        tapIcon("Speak")
        compose.waitUntil(10_000) { shown("Ikura desu ka?") }
        compose.onNodeWithText("いくらですか？").assertIsDisplayed()
        compose.shot("result_romanized_app")
    }

    @Test
    fun result_failures() {
        val request = Request("Où se trouve la gare ?", "fr", "en")
        var state by mutableStateOf<ResultState>(ResultState.Failed(request, CloudError.NETWORK, CloudService.TRANSLATION))
        compose.setScreen { ResultContent(state, "French", "English", null, null, {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        compose.onNodeWithText("No connection").assertIsDisplayed()
        compose.shot("result_error_network")
        scrollDown()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.shot("result_error_network_2")

        for (error in listOf(
            CloudError.NO_KEY,
            CloudError.INVALID_KEY,
            CloudError.API_DISABLED,
            CloudError.BILLING,
            CloudError.KEY_RESTRICTED,
            CloudError.QUOTA,
            CloudError.BAD_REQUEST,
            CloudError.SERVER,
            CloudError.UNKNOWN,
        )) {
            state = ResultState.Failed(request, error, CloudService.TRANSLATION)
            compose.shot("result_error_${error.name.lowercase()}")
        }
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun result_french() {
        val request = Request("Where is the train station?", "en", "fr")
        var state by mutableStateOf<ResultState>(ResultState.Loading(request))
        compose.setScreen { ResultContent(state, "Anglais", "Français", null, null, {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        compose.shot("result_fr_loading")
        state = ResultState.Done(request, entry(request.text, "Où se trouve la gare ?", "en", "fr"))
        compose.shot("result_fr_1")
        scrollDown()
        compose.shot("result_fr_2")
        scrollDown(2)
        compose.shot("result_fr_3")
        state = ResultState.Failed(request, CloudError.API_DISABLED, CloudService.TRANSLATION)
        compose.shot("result_fr_error_api")
        state = ResultState.Failed(request, CloudError.NETWORK, CloudService.TRANSLATION)
        compose.shot("result_fr_error_network")
    }

    @Test
    @Config(qualifiers = PIXEL_WATCH_LARGE)
    fun result_large_screen() {
        val request = Request("Où se trouve la gare ?", "fr", "en")
        compose.setScreen {
            ResultContent(
                ResultState.Done(request, entry(request.text, "Where is the train station?")),
                "French", "English", null, null, {}, {}, {}, {}, {}, {}, {}, {}, {},
            )
        }
        compose.shot("result_large")
    }

    @Test
    fun a_failed_translation_can_be_retried() {
        val app = TestApp()
        app.engine!!.failure = CloudError.NETWORK
        app.watch.events = listOf(VoiceEvent.Final("Merci beaucoup"))
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("No connection").assertIsDisplayed()
        assertTrue(app.speaker.spoken.isEmpty())

        app.engine.failure = null
        tap("Retry")

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    @Test
    fun a_refused_key_leads_to_the_key_screen() {
        val app = TestApp()
        app.engine!!.failure = CloudError.INVALID_KEY
        app.watch.events = listOf(VoiceEvent.Final("Merci beaucoup"))
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("Key refused").assertIsDisplayed()
        tap("API key")

        compose.onNodeWithText("Built-in key").assertIsDisplayed()
    }

    @Test
    fun result_actions_star_listen_and_show() {
        val app = TestApp()
        launch(app)

        tap("Muchas gracias")
        compose.onNodeWithText("Spanish").assertIsDisplayed()
        // Looking at an old translation does not read it aloud by itself.
        assertTrue(app.speaker.spoken.isEmpty())

        tapIcon("Add to favourites")
        assertTrue(app.entries.first { it.translatedText == "Muchas gracias" }.starred)
        compose.onNodeWithContentDescription("Remove from favourites").assertIsDisplayed()

        tapIcon("Listen")
        assertEquals(listOf("Muchas gracias" to "es"), app.speaker.spoken)
        tapIcon("Stop")
        assertEquals(null, app.speaker.speaking.value)

        tapIcon("Show full screen")
        compose.onNodeWithText("Muchas gracias").assertIsDisplayed()
        assertFalse(shown("Merci beaucoup"))
        compose.shot("full_screen_app")
        back()
        compose.onNodeWithText("Merci beaucoup").assertIsDisplayed()
    }

    @Test
    fun replying_goes_the_other_way() {
        val app = TestApp()
        launch(app)
        tap("Muchas gracias")

        app.watch.events = listOf(VoiceEvent.Final("¿Cuánto cuesta?"))
        tap("Reply")

        assertEquals(listOf("es"), app.watch.languages)
        compose.onNodeWithText("Combien ça coûte ?").assertIsDisplayed()
        assertEquals("Combien ça coûte ?" to "fr", app.speaker.spoken.last())
        // The languages chosen on the home screen have not moved.
        assertEquals("fr" to "en", app.settings.source to app.settings.target)

        // "Listen to original" reads the other person's words again.
        tap("Listen to original")
        assertEquals("¿Cuánto cuesta?" to "es", app.speaker.spoken.last())
    }

    @Test
    fun the_microphone_on_the_result_screen_starts_a_new_translation() {
        val app = TestApp()
        launch(app)
        tap("Muchas gracias")

        app.watch.events = listOf(VoiceEvent.Final("Pouvez-vous m'aider ?"))
        tapIcon("New translation")

        // Same direction as the translation that was on screen: French to Spanish.
        assertEquals(listOf("fr"), app.watch.languages)
        compose.onNodeWithText("¿Puede ayudarme?").assertIsDisplayed()
        back()
        compose.onNodeWithContentDescription("Speak").assertIsDisplayed()
    }

    // ───────────────────────────── Full screen ─────────────────────────────

    @Test
    fun full_screen_text() {
        var text by mutableStateOf("Merci")
        compose.setScreen { FullScreenTextContent(text) }
        compose.shot("full_screen_word")

        text = "Where is the train station?"
        compose.shot("full_screen_sentence")

        text = "Hello, I would like a coffee please, and a glass of water if that is possible."
        compose.shot("full_screen_two_sentences")

        text = "駅はどこですか？"
        compose.shot("full_screen_japanese")

        text = "Hello, I would like to book a table for four people this evening around eight o'clock, " +
            "preferably on the terrace if the weather permits, and to know if you have vegetarian dishes."
        compose.shot("full_screen_long_1")
        scrollDown()
        compose.shot("full_screen_long_2")
    }

    @Test
    @Config(qualifiers = PIXEL_WATCH_LARGE)
    fun full_screen_text_large_screen() {
        compose.setScreen { FullScreenTextContent("Where is the train station?") }
        compose.shot("full_screen_large")
    }

    // ───────────────────────────── Conversation ─────────────────────────────

    @Test
    fun conversation_translates_both_ways_and_speaks() {
        val app = TestApp()
        launch(app)

        tapIcon("Conversation")
        compose.onNodeWithText("Tap a language, then speak.").assertIsDisplayed()
        compose.shot("conversation_empty")

        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Où se trouve la gare ?"))
        tapIcon("Speak in French")
        compose.onNodeWithText("Where is the train station?").assertIsDisplayed()
        assertEquals("Where is the train station?" to "en", app.speaker.spoken.last())

        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("It's about ten minutes on foot"))
        tapIcon("Speak in English")
        compose.onNodeWithText("C'est à environ dix minutes à pied").assertIsDisplayed()
        assertEquals("C'est à environ dix minutes à pied" to "fr", app.speaker.spoken.last())
        assertEquals(listOf("fr", "en"), app.watch.languages)
        compose.shot("conversation_app")

        // Tapping a bubble says it again.
        app.speaker.stop()
        val said = app.speaker.spoken.size
        tap("C'est à environ dix minutes à pied")
        assertEquals(said + 1, app.speaker.spoken.size)
        assertEquals("C'est à environ dix minutes à pied" to "fr", app.speaker.spoken.last())
    }

    @Test
    fun conversation_second_tap_ends_the_sentence_and_leaving_closes_the_microphone() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Partial("Merci"))
        app.watch.waitForStop = true
        app.watch.afterStop = listOf(VoiceEvent.Final("Merci beaucoup"))
        launch(app, LaunchRequest.CONVERSATION)

        tapIcon("Speak in French")
        compose.onNodeWithText("Merci").assertIsDisplayed()
        compose.shot("conversation_listening_app")
        tapIcon("Speak in French")
        compose.onNodeWithText("Thank you very much").assertIsDisplayed()

        app.watch.waitForStop = false
        app.watch.events = listOf(VoiceEvent.Ready)
        app.watch.hang = true
        tapIcon("Speak in English")
        back()

        assertEquals(1, app.watch.cancelled)
        compose.onNodeWithContentDescription("Speak").assertIsDisplayed()
    }

    @Test
    fun conversation_states() {
        val turns = listOf(
            Turn(1, first = true, original = "Où se trouve la gare ?", translation = "Where is the train station?"),
            Turn(2, first = false, original = "It's about ten minutes on foot", translation = "C'est à environ dix minutes à pied"),
            Turn(3, first = true, original = "Merci beaucoup", translation = "Thank you very much"),
        )
        var shownTurns by mutableStateOf(turns.take(2))
        var voice by mutableStateOf<VoiceState>(VoiceState.Idle)
        var side by mutableStateOf<Boolean?>(null)
        var speaking by mutableStateOf<String?>(null)
        compose.setScreen {
            ConversationContent("FR", "EN", "French", "English", shownTurns, voice, side, speaking, {}, {}, {})
        }
        compose.shot("conversation_two_turns")

        side = true
        voice = VoiceState.Listening("fr", ready = true, partial = "Merci beau", level = 0.6f)
        compose.shot("conversation_listening")

        voice = VoiceState.Idle
        shownTurns = turns.take(2) + Turn(3, first = true, original = "Merci beaucoup")
        compose.shot("conversation_translating")

        shownTurns = turns
        speaking = "Thank you very much"
        compose.shot("conversation_three_turns")

        shownTurns = turns.take(2) + Turn(3, true, "Merci beaucoup", failure = CloudException(CloudError.NETWORK, CloudService.TRANSLATION))
        speaking = null
        compose.shot("conversation_turn_failed")

        side = false
        voice = VoiceState.Failed("en", VoiceError.NO_SPEECH)
        compose.shot("conversation_no_speech")
    }

    @Test
    fun conversation_in_another_script() {
        val turns = listOf(
            Turn(1, first = true, original = "Où se trouve la gare ?", translation = "駅はどこですか？", romanized = "Eki wa doko desu ka?"),
            Turn(2, first = false, original = "徒歩で約10分です", translation = "C'est à environ dix minutes à pied"),
        )
        compose.setScreen {
            ConversationContent("FR", "JA", "French", "Japanese", turns, VoiceState.Idle, null, null, {}, {}, {})
        }
        compose.onNodeWithText("Eki wa doko desu ka?").assertIsDisplayed()
        compose.shot("conversation_romanized")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun conversation_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app, LaunchRequest.CONVERSATION)
        compose.onNodeWithText("Touchez une langue, puis parlez.").assertIsDisplayed()
        compose.shot("conversation_fr_empty")

        app.watch.events = listOf(VoiceEvent.Final("Où se trouve la gare ?"))
        tapIcon("Parler : Français")
        app.watch.events = listOf(VoiceEvent.Final("It's about ten minutes on foot"))
        tapIcon("Parler : Anglais")
        compose.onNodeWithText("C'est à environ dix minutes à pied").assertIsDisplayed()
        compose.shot("conversation_fr")
    }

    @Test
    @Config(qualifiers = PIXEL_WATCH_LARGE)
    fun conversation_large_screen() {
        val app = TestApp()
        launch(app, LaunchRequest.CONVERSATION)
        app.watch.events = listOf(VoiceEvent.Final("Où se trouve la gare ?"))
        tapIcon("Speak in French")
        compose.shot("conversation_large")
    }

    // ───────────────────────────── History and favourites ─────────────────────────────

    @Test
    fun history_and_favourites() {
        val app = TestApp()
        launch(app)

        tap("History")
        compose.onNodeWithText("Muchas gracias").assertIsDisplayed()
        compose.shot("history_1")

        compose.onNodeWithText("Muchas gracias").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from history?").assertIsDisplayed()
        compose.shot("history_remove_dialog")
        tapIcon("Confirm")
        assertEquals(3, app.entries.size)
        assertFalse(shown("Muchas gracias"))

        scrollDown()
        compose.shot("history_2")
        tap("Clear history")
        compose.onNodeWithText("Clear history?").assertIsDisplayed()
        compose.shot("history_clear_dialog")
        tapIcon("Confirm")

        // Only the two favourites are left, and no longer in the history.
        assertEquals(2, app.entries.size)
        assertTrue(app.entries.all { it.starred && !it.inHistory })
        compose.onNodeWithText("No translations yet").assertIsDisplayed()
        compose.shot("history_empty")

        back()
        assertFalse(shown("Recent"))
        tap("Favourites")
        compose.onNodeWithText("How much does it cost?").assertIsDisplayed()
        compose.shot("favourites")

        compose.onNodeWithText("How much does it cost?").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from favourites?").assertIsDisplayed()
        tapIcon("Confirm")
        assertEquals(1, app.entries.size)

        tap("Where is the train station?")
        compose.onNodeWithContentDescription("Remove from favourites").assertIsDisplayed()
    }

    @Test
    fun cancelling_a_removal_keeps_the_entry() {
        val app = TestApp()
        launch(app)
        tap("History")

        compose.onNodeWithText("Muchas gracias").performTouchInput { longClick() }
        compose.waitForIdle()
        tapIcon("Dismiss")

        assertEquals(4, app.entries.size)
        compose.onNodeWithText("Muchas gracias").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun history_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app)
        tap("Historique")
        compose.shot("history_fr_1")
        scrollDown(3)
        compose.shot("history_fr_2")
        back()
        tap("Favoris")
        compose.shot("favourites_fr")
    }

    @Test
    fun with_history_off_nothing_is_kept() {
        val app = TestApp(seed = false)
        app.container.settings.update { it.copy(keepHistory = false) }
        app.watch.events = listOf(VoiceEvent.Final("Merci beaucoup"))
        launch(app)

        tapIcon("Speak")
        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
        assertTrue(app.entries.isEmpty())

        // ... unless it is starred.
        tapIcon("Add to favourites")
        assertEquals(1, app.entries.size)
        back()
        assertFalse(shown("Recent"))
        compose.onNodeWithText("Favourites").assertIsDisplayed()
    }

    // ───────────────────────────── Settings ─────────────────────────────

    @Test
    fun settings() {
        val app = TestApp()
        launch(app)

        tap("Settings")
        compose.onNodeWithText("Read aloud").assertIsDisplayed()
        compose.shot("settings_1")
        tap("Read aloud")
        assertFalse(app.settings.autoSpeak)
        scrollDown()
        compose.shot("settings_2")
        scrollDown()
        compose.shot("settings_3")
        scrollDown()
        compose.shot("settings_4")
        scrollDown(2)
        compose.shot("settings_5")
    }

    @Test
    fun settings_voice_choices() {
        val app = TestApp()
        launch(app)
        tap("Settings")

        tap("Reading voice")
        compose.shot("voice_output_1")
        tap("Google Cloud")
        assertEquals(VoiceOutput.CLOUD, app.settings.voiceOutput)
        scrollDown(2)
        compose.shot("voice_output_2")
        back()

        tap("Voice input")
        compose.shot("voice_input_1")
        tap("System window")
        assertEquals(VoiceInput.DIALOG, app.settings.voiceInput)
        scrollDown(3)
        compose.shot("voice_input_2")
        back()

        tap("Speak slowly")
        assertTrue(app.settings.slowSpeech)
        tap("Vibrations")
        assertFalse(app.settings.haptics)
        tap("Keep history")
        assertFalse(app.settings.keepHistory)

        tap("Clear history")
        tapIcon("Confirm")
        assertEquals(2, app.entries.size)

        tap("API key")
        compose.onNodeWithText("Built-in key").assertIsDisplayed()
        compose.onNodeWithText("AIzaSy…stuv").assertIsDisplayed()
        compose.shot("api_key_built_in_app")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun settings_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app)
        tap("Paramètres")
        compose.shot("settings_fr_1")
        scrollDown()
        compose.shot("settings_fr_2")
        scrollDown()
        compose.shot("settings_fr_3")
        scrollDown(3)
        compose.shot("settings_fr_4")
        tap("Clé API")
        compose.shot("api_key_fr_1")
        scrollDown(3)
        compose.shot("api_key_fr_2")
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun settings_voice_choices_french() {
        val app = TestApp(locale = Locale.FRENCH)
        launch(app)
        tap("Paramètres")
        tap("Saisie vocale")
        compose.shot("voice_input_fr_1")
        scrollDown()
        compose.shot("voice_input_fr_2")
        scrollDown(2)
        compose.shot("voice_input_fr_3")
    }

    // ───────────────────────────── API key ─────────────────────────────

    @Test
    fun api_key_states() {
        var source by mutableStateOf(KeySource.NONE)
        var masked by mutableStateOf("")
        var wellFormed by mutableStateOf(true)
        var test by mutableStateOf(KeyTest())
        compose.setScreen { ApiKeyContent(source, masked, wellFormed, test, {}, {}, {}) }
        compose.onNodeWithText("No API key").assertIsDisplayed()
        compose.shot("api_key_none_1")
        scrollDown()
        compose.shot("api_key_none_2")
        scrollDown(2)
        compose.shot("api_key_none_3")
    }

    @Test
    fun api_key_test_results() {
        var source by mutableStateOf(KeySource.TYPED)
        var wellFormed by mutableStateOf(true)
        var test by mutableStateOf(KeyTest(running = true, results = mapOf(CloudService.TRANSLATION to null)))
        compose.setScreen { ApiKeyContent(source, "AIzaSy…stuv", wellFormed, test, {}, {}, {}) }
        compose.onNodeWithText("Your key").assertIsDisplayed()
        compose.shot("api_key_testing")

        test = KeyTest(results = mapOf(CloudService.TRANSLATION to null, CloudService.SPEECH to null, CloudService.VOICE to null))
        compose.shot("api_key_all_good_1")
        scrollDown()
        compose.shot("api_key_all_good_2")
        scrollDown(3)
        compose.shot("api_key_all_good_3")
    }

    @Test
    fun api_key_problems() {
        var wellFormed by mutableStateOf(true)
        var test by mutableStateOf(
            KeyTest(
                results = mapOf(
                    CloudService.TRANSLATION to null,
                    CloudService.SPEECH to CloudError.API_DISABLED,
                    CloudService.VOICE to CloudError.API_DISABLED,
                ),
            ),
        )
        compose.setScreen { ApiKeyContent(KeySource.BUILT_IN, "AIzaSy…stuv", wellFormed, test, {}, {}, {}) }
        compose.shot("api_key_partial_1")
        scrollDown()
        compose.shot("api_key_partial_2")

        test = KeyTest(results = CloudService.entries.associateWith { CloudError.INVALID_KEY })
        wellFormed = false
        compose.shot("api_key_refused_2")
    }

    @Test
    fun api_key_on_the_phone() {
        var phone by mutableStateOf(PhoneEntry.IDLE)
        var asked = 0
        compose.setScreen {
            ApiKeyContent(KeySource.NONE, "", true, KeyTest(), {}, {}, {}, phone = phone, onPhone = { asked++ })
        }
        scrollDown()
        compose.shot("api_key_phone_1")
        compose.onNodeWithText("Enter on the phone").performClick()
        assertEquals(1, asked)

        // While the page is open on the phone, the screen says what to do there. The button
        // stays live: a page closed without sending must not leave the user stuck.
        phone = PhoneEntry.WAITING
        compose.onNodeWithText("Enter on the phone").assertIsEnabled()
        compose.onNodeWithText("Paste the key in the page opened on your phone.").assertExists()
        compose.shot("api_key_phone_waiting")

        phone = PhoneEntry.NOT_A_KEY
        compose.onNodeWithText("This does not look like a Google key (AIza… and 39 characters).").assertExists()

        phone = PhoneEntry.FAILED
        compose.onNodeWithText("The phone sent nothing back. Check that it is in range and try again.").assertExists()
        compose.shot("api_key_phone_failed")
    }

    // ───────────────────────────── Shortcuts (tile, complication) ─────────────────────────────

    @Test
    fun shortcut_voice_listens_straight_away() {
        val app = TestApp()
        app.watch.events = listOf(VoiceEvent.Ready)
        app.watch.hang = true
        launch(app, LaunchRequest.VOICE)

        compose.onNodeWithText("Speak now").assertIsDisplayed()
        assertEquals(listOf("fr"), app.watch.languages)
    }

    @Test
    fun shortcut_keyboard_opens_the_keyboard() {
        val app = TestApp()
        launch(app, LaunchRequest.KEYBOARD)

        typeOnKeyboard("Merci beaucoup")

        compose.onNodeWithText("Thank you very much").assertIsDisplayed()
    }

    // ───────────────────────────── Offline languages (v2) ─────────────────────────────

    @Test
    fun offline_languages_states() {
        val rows = listOf(
            OfflineRow("fr", "French", ModelState.READY),
            OfflineRow("en", "English", ModelState.READY, builtIn = true),
            OfflineRow("es", "Spanish", ModelState.DOWNLOADING),
            OfflineRow("de", "German", ModelState.FAILED),
            OfflineRow("zh-CN", "Chinese (Simplified)", ModelState.ABSENT),
            OfflineRow("it", "Italian", ModelState.ABSENT),
        )
        compose.setScreen { OfflineContent(rows) {} }
        compose.shot("offline_1")
        scrollDown()
        compose.shot("offline_2")
        scrollDown()
        compose.shot("offline_3")
        scrollDown()
        compose.shot("offline_4")
    }

    @Test
    fun a_language_is_downloaded_then_removed() {
        val models = FakeModels()
        val app = TestApp(models = models)
        launch(app)
        tap("Settings")
        tap("Offline languages")
        compose.onNodeWithText("Offline languages").assertIsDisplayed()
        compose.shot("offline_app_1")

        // The languages in use come first: French is one tap away.
        val gate = CompletableDeferred<Unit>()
        models.gate = gate
        tap("French")
        assertEquals(ModelState.DOWNLOADING, app.container.offline!!.state("fr"))
        compose.onNodeWithText("Downloading…").assertIsDisplayed()
        compose.shot("offline_app_downloading")

        gate.complete(Unit)
        compose.waitForIdle()
        assertTrue("fr" in models.onWatch)
        compose.onNodeWithText("On the watch").assertIsDisplayed()
        compose.shot("offline_app_ready")

        // Tapping it again offers to remove it.
        tap("French")
        compose.onNodeWithText("Remove French?").assertIsDisplayed()
        compose.shot("offline_remove")
        tapIcon("Dismiss")
        assertTrue("fr" in models.onWatch)

        tap("French")
        tapIcon("Confirm")
        assertFalse("fr" in models.onWatch)
        assertEquals(ModelState.ABSENT, app.container.offline!!.state("fr"))
    }

    @Test
    fun a_failed_download_can_be_retried() {
        val models = FakeModels().apply { failDownloads = true }
        val app = TestApp(models = models)
        launch(app)
        tap("Settings")
        tap("Offline languages")

        tap("French")
        compose.onNodeWithText("Failed. Tap to retry").assertIsDisplayed()
        compose.shot("offline_app_failed")

        models.failDownloads = false
        tap("French")
        assertEquals(ModelState.READY, app.container.offline?.state("fr"))
    }

    @Test
    fun english_is_included_and_stays() {
        val models = FakeModels()
        val app = TestApp(models = models)
        launch(app)
        tap("Settings")
        tap("Offline languages")

        tap("English")

        compose.onNodeWithText("Included").assertIsDisplayed()
        assertFalse(shown("Remove English?"))
        assertTrue("en" in models.onWatch)
    }

    @Test
    fun without_a_connection_the_watch_translates_by_itself() {
        var online = false
        val models = FakeModels(onWatch = setOf("en", "fr"))
        val app = TestApp(online = { online }, models = models)
        app.engine!!.failure = CloudError.NETWORK
        launch(app)

        tapIcon("Type")
        typeOnKeyboard("Bonjour")

        compose.onNodeWithText("[fr>en] Bonjour").assertIsDisplayed()
        assertTrue(app.entries.first().offline)
        assertEquals("[fr>en] Bonjour" to "en", app.speaker.spoken.last())
        compose.shot("result_offline_app")

        // A language that is not on the watch: the usual "no connection".
        app.container.choice.setTarget("es")
        back()
        tapIcon("Type")
        typeOnKeyboard("Bonjour")
        compose.onNodeWithText("No connection").assertIsDisplayed()
    }

    @Test
    fun settings_without_offline_languages_do_not_offer_them() {
        launch(TestApp())
        tap("Settings")
        scrollDown(6)
        assertFalse(shown("Offline languages"))
    }

    @Test
    @Config(qualifiers = "fr-$PIXEL_WATCH")
    fun offline_languages_french() {
        val app = TestApp(locale = Locale.FRENCH, models = FakeModels(onWatch = setOf("en", "fr")))
        launch(app)
        tap("Paramètres")
        tap("Langues hors connexion")
        compose.shot("offline_fr_1")
        scrollDown()
        compose.shot("offline_fr_2")
        scrollDown()
        compose.shot("offline_fr_3")
    }

    // ───────────────────────────── Removing the typed key ─────────────────────────────

    @Test
    fun removing_the_typed_key_asks_first() {
        val app = TestApp(apiKey = "")
        app.container.apiKeys.setTyped(TEST_KEY)
        launch(app)
        tap("Settings")
        tap("API key")
        compose.onNodeWithText("Your key").assertIsDisplayed()

        tap("Remove this key")
        compose.onNodeWithText("Remove the key?").assertIsDisplayed()
        compose.shot("api_key_remove")
        tapIcon("Dismiss")
        assertEquals(TEST_KEY, app.container.apiKeys.key.value)

        tap("Remove this key")
        tapIcon("Confirm")
        assertEquals("", app.container.apiKeys.key.value)
    }
}
