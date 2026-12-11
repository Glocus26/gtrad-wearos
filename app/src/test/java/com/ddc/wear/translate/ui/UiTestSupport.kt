package com.ddc.wear.translate.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.material3.AppScaffold
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.ContainerOverrides
import com.ddc.wear.translate.FakeModels
import com.ddc.wear.translate.FakeSpeaker
import com.ddc.wear.translate.FakeVoiceEngine
import com.ddc.wear.translate.demo.Demo
import com.ddc.wear.translate.demo.FakeEngine
import com.ddc.wear.translate.ui.theme.TranslateTheme
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.Duration
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import org.robolectric.Shadows.shadowOf

/** Pixel Watch 2: 384 x 384 px round display at 320 dpi, i.e. 192 dp. */
const val PIXEL_WATCH = "w192dp-h192dp-small-notlong-round-watch-xhdpi-keyshidden-nonav"

/** Pixel Watch 3/4 45 mm: 456 x 456 px, i.e. 228 dp (above the 225 dp "large" breakpoint). */
const val PIXEL_WATCH_LARGE = "w228dp-h228dp-small-notlong-round-watch-xhdpi-keyshidden-nonav"

/** Shaped like a Google API key; never sent anywhere. */
const val TEST_KEY = "AIzaSyA1234567890abcdefghijklmnopqrstuv"

fun idleMain(millis: Long = 1_000) {
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
}

fun allowMicrophone(allowed: Boolean = true) {
    val shadow = shadowOf(ApplicationProvider.getApplicationContext<Application>())
    if (allowed) shadow.grantPermissions(Manifest.permission.RECORD_AUDIO) else shadow.denyPermissions(Manifest.permission.RECORD_AUDIO)
}

/**
 * A fully wired app on top of the pretend Google Translate: French to English, with a short
 * history, a silent speaker and a scripted microphone.
 */
class TestApp(
    val locale: Locale = Locale.ENGLISH,
    apiKey: String = TEST_KEY,
    seed: Boolean = true,
    /** Stands in for Google Cloud; null for the real client, which is only used with a key. */
    val engine: FakeEngine? = FakeEngine(displayLocale = { locale }),
    /** Stands in for the keyless web translation, used when there is neither [engine] nor key. */
    val web: FakeEngine = FakeEngine(displayLocale = { locale }),
    online: () -> Boolean = { true },
    /** The on-device models; null for an app without offline languages. */
    val models: FakeModels? = null,
) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val speaker = FakeSpeaker()
    val watch = FakeVoiceEngine()
    val cloudVoice = FakeVoiceEngine(available = false)
    var systemVoiceWindow = false

    val container = AppContainer(
        context = context,
        overrides = ContainerOverrides(
            engine = engine,
            webEngine = web,
            speaker = speaker,
            watchVoice = watch,
            cloudVoice = cloudVoice,
            dialogAvailable = { systemVoiceWindow },
            filesDir = File(context.cacheDir, "test-${UUID.randomUUID()}").apply { mkdirs() },
            apiKey = apiKey,
            locale = { locale },
            isOnline = online,
            offlineModels = { models },
        ),
        // Everything on the (Robolectric) main looper: deterministic, no real threads.
        io = Dispatchers.Main,
    )

    init {
        container.settings.update { it.copy(source = "fr", target = "en") }
        if (seed) Demo.seed(container)
        idleMain()
    }

    val settings get() = container.settings.value
    val entries get() = container.history.entries
}

fun ComposeContentTestRule.setScreen(content: @Composable () -> Unit) {
    setContent {
        TranslateTheme(dynamicColor = false) {
            AppScaffold { content() }
        }
    }
    waitForIdle()
}

private val shotOptions = RoborazziOptions(
    recordOptions = RoborazziOptions.RecordOptions(applyDeviceCrop = true),
)

/** Saves what is on screen under `app/build/screens/<name>.png`. */
fun ComposeContentTestRule.shot(name: String) {
    waitForIdle()
    onRoot().captureRoboImage(filePath = "build/screens/$name.png", roborazziOptions = shotOptions)
}
