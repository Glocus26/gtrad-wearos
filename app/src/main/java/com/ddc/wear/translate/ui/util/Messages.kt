package com.ddc.wear.translate.ui.util

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ddc.wear.translate.R
import com.ddc.wear.translate.cloud.CloudError
import com.ddc.wear.translate.cloud.CloudService
import com.ddc.wear.translate.speech.VoiceError

/** A problem put in words: a short title, what to do about it, and an icon. */
data class Message(val title: String, val body: String, @DrawableRes val icon: Int = R.drawable.ic_error)

/** The name of a Google Cloud API as the Cloud console shows it (not translated there either). */
fun CloudService.apiName(): String = when (this) {
    CloudService.TRANSLATION -> "Cloud Translation API"
    CloudService.SPEECH -> "Cloud Speech-to-Text API"
    CloudService.VOICE -> "Cloud Text-to-Speech API"
}

@Composable
fun cloudMessage(error: CloudError, service: CloudService): Message = when (error) {
    CloudError.NO_KEY -> Message(
        stringResource(R.string.error_no_key_title),
        stringResource(R.string.error_no_key_body),
        R.drawable.ic_key,
    )
    CloudError.INVALID_KEY -> Message(
        stringResource(R.string.error_invalid_key_title),
        stringResource(R.string.error_invalid_key_body),
        R.drawable.ic_key,
    )
    CloudError.API_DISABLED -> Message(
        stringResource(R.string.error_api_disabled_title),
        stringResource(R.string.error_api_disabled_body, service.apiName()),
    )
    CloudError.BILLING -> Message(
        stringResource(R.string.error_billing_title),
        stringResource(R.string.error_billing_body),
    )
    CloudError.KEY_RESTRICTED -> Message(
        stringResource(R.string.error_restricted_title),
        stringResource(R.string.error_restricted_body, service.apiName()),
        R.drawable.ic_key,
    )
    CloudError.QUOTA -> Message(
        stringResource(R.string.error_quota_title),
        stringResource(R.string.error_quota_body),
    )
    CloudError.BAD_REQUEST -> Message(
        stringResource(R.string.error_bad_request_title),
        stringResource(R.string.error_bad_request_body),
    )
    CloudError.NETWORK -> Message(
        stringResource(R.string.error_network_title),
        stringResource(R.string.error_network_body),
        R.drawable.ic_cloud_off,
    )
    CloudError.SERVER -> Message(
        stringResource(R.string.error_server_title),
        stringResource(R.string.error_server_body),
        R.drawable.ic_cloud_off,
    )
    CloudError.FREE_REFUSED -> Message(
        stringResource(R.string.error_free_refused_title),
        stringResource(R.string.error_free_refused_body),
        R.drawable.ic_cloud_off,
    )
    CloudError.UNKNOWN -> Message(
        stringResource(R.string.error_unknown_title),
        stringResource(R.string.error_unknown_body),
    )
}

@Composable
fun voiceMessage(error: VoiceError, languageName: String): Message = when (error) {
    VoiceError.NO_SPEECH -> Message(
        stringResource(R.string.voice_no_speech_title),
        stringResource(R.string.voice_no_speech_body),
        R.drawable.ic_mic_off,
    )
    VoiceError.NO_PERMISSION -> Message(
        stringResource(R.string.voice_no_permission_title),
        stringResource(R.string.voice_no_permission_body),
        R.drawable.ic_mic_off,
    )
    VoiceError.NETWORK -> Message(
        stringResource(R.string.error_network_title),
        stringResource(R.string.voice_network_body),
        R.drawable.ic_cloud_off,
    )
    VoiceError.LANGUAGE -> Message(
        stringResource(R.string.voice_language_title),
        stringResource(R.string.voice_language_body, languageName),
        R.drawable.ic_mic_off,
    )
    VoiceError.UNAVAILABLE -> Message(
        stringResource(R.string.voice_unavailable_title),
        stringResource(R.string.voice_unavailable_body),
        R.drawable.ic_mic_off,
    )
    VoiceError.CLOUD, VoiceError.OTHER -> Message(
        stringResource(R.string.voice_failed_title),
        stringResource(R.string.voice_failed_body),
        R.drawable.ic_mic_off,
    )
}
