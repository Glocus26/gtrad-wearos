package com.ddc.wear.translate.speech

import com.ddc.wear.translate.FakeVoiceEngine
import com.ddc.wear.translate.Immediate
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudException
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.data.VoiceInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCaptureTest {
    private val watch = FakeVoiceEngine()
    private val cloud = FakeVoiceEngine()
    private var dialog = true
    private var mode = VoiceInput.AUTO
    private val capture = VoiceCapture(watch, cloud, { dialog }, { mode }, Immediate)

    private val heard = mutableListOf<String>()
    private fun start(language: String = "fr") = capture.start(language) { heard += it }
    private val state get() = capture.state.value

    @Test
    fun theWatchHears_andTheTextIsDelivered() {
        watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Partial("Bonjour"), VoiceEvent.Final("Bonjour à tous"))

        start()

        assertEquals(listOf("Bonjour à tous"), heard)
        assertEquals(VoiceState.Idle, state)
        assertEquals(listOf("fr"), watch.languages)
        assertTrue(cloud.languages.isEmpty())
    }

    @Test
    fun whileListening_theScreenFollows() {
        watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Level(0.6f), VoiceEvent.Partial("Bon"))
        watch.hang = true

        start()

        assertEquals(VoiceState.Listening("fr", ready = true, partial = "Bon", level = 0.6f), state)
    }

    @Test
    fun doneSpeaking_deliversWithoutWaitingForASilence() {
        watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Partial("Bonjour"))
        watch.waitForStop = true
        watch.afterStop = listOf(VoiceEvent.Processing, VoiceEvent.Final("Bonjour"))

        start()
        assertTrue(heard.isEmpty())
        capture.stop()

        assertEquals(listOf("Bonjour"), heard)
    }

    @Test
    fun aLanguageTheWatchLacks_goesToGoogleCloud_notToTheSystemWindow() {
        watch.events = listOf(VoiceEvent.Failed(VoiceError.LANGUAGE))
        cloud.events = listOf(VoiceEvent.Ready, VoiceEvent.Final("Sawubona"))

        start("zu")

        assertEquals(listOf("Sawubona"), heard)
        assertEquals(listOf("zu"), cloud.languages)
    }

    @Test
    fun aLanguageNobodyHandles_saysSo() {
        watch.events = listOf(VoiceEvent.Failed(VoiceError.LANGUAGE))
        cloud.available = false

        start("zu")

        assertEquals(VoiceState.Failed("zu", VoiceError.LANGUAGE), state)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun noRecogniserOnTheWatch_opensTheSystemWindow() {
        watch.available = false

        start()
        assertEquals(VoiceState.Dialog("fr"), state)
        capture.onDialogResult("  Bonjour  ")

        assertEquals(listOf("Bonjour"), heard)
        assertEquals(VoiceState.Idle, state)
    }

    @Test
    fun systemWindowDismissed_isNotAnError() {
        watch.available = false

        start()
        capture.onDialogResult(null)

        assertEquals(VoiceState.Idle, state)
        assertTrue(heard.isEmpty())
        assertTrue(cloud.languages.isEmpty())
    }

    @Test
    fun systemWindowThatWillNotOpen_handsOverToGoogleCloud() {
        watch.available = false
        cloud.events = listOf(VoiceEvent.Final("Bonjour"))

        start()
        capture.onDialogUnavailable()

        assertEquals(listOf("Bonjour"), heard)
    }

    @Test
    fun aRecogniserThatBreaksDown_handsOverToTheNextRoute() {
        watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Failed(VoiceError.OTHER))

        start()

        assertEquals(VoiceState.Dialog("fr"), state)
    }

    @Test
    fun silence_isNotWorthAnotherRoute() {
        watch.events = listOf(VoiceEvent.Ready, VoiceEvent.Failed(VoiceError.NO_SPEECH))

        start()

        assertEquals(VoiceState.Failed("fr", VoiceError.NO_SPEECH), state)
        assertTrue(cloud.languages.isEmpty())
    }

    @Test
    fun nothingToListenWith() {
        watch.available = false
        cloud.available = false
        dialog = false

        start()

        assertEquals(VoiceState.Failed("fr", VoiceError.UNAVAILABLE), state)
        assertFalse(capture.needsMicrophonePermission())
    }

    @Test
    fun chosenRoute_isTheOnlyOne() {
        mode = VoiceInput.WATCH
        watch.events = listOf(VoiceEvent.Failed(VoiceError.LANGUAGE))
        cloud.events = listOf(VoiceEvent.Final("never"))
        start()
        assertEquals(VoiceState.Failed("fr", VoiceError.LANGUAGE), state)

        mode = VoiceInput.CLOUD
        cloud.events = listOf(VoiceEvent.Final("Bonjour"))
        start()
        assertEquals(listOf("Bonjour"), heard)

        mode = VoiceInput.DIALOG
        start()
        assertEquals(VoiceState.Dialog("fr"), state)
    }

    @Test
    fun googleCloudErrors_comeWithTheirReason() {
        mode = VoiceInput.CLOUD
        val refused = CloudException(CloudError.API_DISABLED, CloudService.SPEECH)
        cloud.events = listOf(VoiceEvent.Ready, VoiceEvent.Processing, VoiceEvent.Failed(VoiceError.CLOUD, refused))

        start()

        assertEquals(VoiceState.Failed("fr", VoiceError.CLOUD, refused), state)
    }

    @Test
    fun cancelling_closesTheMicrophone() {
        watch.events = listOf(VoiceEvent.Ready)
        watch.hang = true

        start()
        capture.cancel()

        assertEquals(1, watch.cancelled)
        assertEquals(VoiceState.Idle, state)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun startingAgain_endsThePreviousSession() {
        watch.events = listOf(VoiceEvent.Ready)
        watch.hang = true
        start("fr")

        watch.hang = false
        watch.events = listOf(VoiceEvent.Final("Hello"))
        start("en")

        assertEquals(1, watch.cancelled)
        assertEquals(listOf("Hello"), heard)
        assertEquals(listOf("fr", "en"), watch.languages)
    }

    @Test
    fun microphonePermission_isOnlyNeededWhenTheAppRecordsItself() {
        assertTrue(capture.needsMicrophonePermission())
        assertEquals(listOf(VoiceRoute.WATCH, VoiceRoute.DIALOG, VoiceRoute.CLOUD), capture.routes())

        watch.available = false
        assertFalse(capture.needsMicrophonePermission())

        mode = VoiceInput.CLOUD
        assertTrue(capture.needsMicrophonePermission())
    }

    @Test
    fun permissionRefused_isExplained() {
        capture.onPermissionDenied("fr")

        assertEquals(VoiceState.Failed("fr", VoiceError.NO_PERMISSION), state)
        assertNull((state as VoiceState.Failed).cloud)
    }
}
