package com.ddc.wear.translate.ui.util

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.speech.VoiceCapture
import com.ddc.wear.translate.speech.VoiceState

/**
 * Connects a [VoiceCapture] to what only a screen can do: ask for the microphone permission and
 * open the system's voice window. Returns the function that starts listening in a language.
 *
 * @param onRefused called when the microphone is refused; `atOnce` is true when the answer came
 * without a question on screen: refused twice, Android no longer asks, and only the settings help
 */
@Composable
fun rememberVoiceStarter(
    capture: VoiceCapture,
    onRefused: (atOnce: Boolean) -> Unit = {},
): (language: String, onResult: (String) -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var askedAt by remember { mutableLongStateOf(0L) }
    val currentOnRefused by rememberUpdatedState(onRefused)

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pending
        pending = null
        if (request != null) {
            if (granted) {
                capture.start(request.first, request.second)
            } else {
                capture.onPermissionDenied(request.first)
                currentOnRefused(SystemClock.elapsedRealtime() - askedAt < AT_ONCE_MILLIS)
            }
        }
    }

    val window = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        capture.onDialogResult(text.takeIf { result.resultCode == Activity.RESULT_OK })
    }

    val state by capture.state.collectAsStateWithLifecycle()
    val windowLanguage = (state as? VoiceState.Dialog)?.language
    LaunchedEffect(windowLanguage) {
        if (windowLanguage != null) {
            val tag = Languages.speechTag(windowLanguage)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try {
                window.launch(intent)
            } catch (e: ActivityNotFoundException) {
                capture.onDialogUnavailable()
            }
        }
    }

    return remember(capture, permission) {
        { language: String, onResult: (String) -> Unit ->
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (capture.needsMicrophonePermission() && !granted) {
                // The question is already on screen (button tapped twice): a second request would
                // be refused at once by Android, as if the user had said no for good.
                if (pending == null) {
                    pending = language to onResult
                    askedAt = SystemClock.elapsedRealtime()
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else {
                capture.start(language, onResult)
            }
        }
    }
}

/** Nobody answers a question this fast: the system refused by itself, without showing it. */
private const val AT_ONCE_MILLIS = 600L
