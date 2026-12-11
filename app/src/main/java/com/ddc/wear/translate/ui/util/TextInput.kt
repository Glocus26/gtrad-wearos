package com.ddc.wear.translate.ui.util

import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender

private const val KEY_TEXT = "text"

/**
 * Returns a function that opens the watch's own text entry (keyboard, handwriting or the phone's
 * keyboard, whichever the user prefers) with the given prompt. [onText] receives what was
 * entered; it is not called when the user backs out or enters nothing.
 */
@Composable
fun rememberTextInput(onText: (String) -> Unit): (prompt: String) -> Unit {
    val currentOnText by rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data
            ?.let { RemoteInput.getResultsFromIntent(it) }
            ?.getCharSequence(KEY_TEXT)
            ?.toString()
            ?.trim()
        if (!text.isNullOrEmpty()) currentOnText(text)
    }
    return remember(launcher) {
        { prompt: String ->
            val remoteInput = RemoteInput.Builder(KEY_TEXT)
                .setLabel(prompt)
                .wearableExtender {
                    setEmojisAllowed(false)
                    setInputActionType(EditorInfo.IME_ACTION_DONE)
                }
                .build()
            val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
            RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(remoteInput))
            try {
                launcher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                // No text entry on this device (should not happen on Wear OS): nothing to do.
            }
        }
    }
}
