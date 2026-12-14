package com.ddc.wear.translate.ui.util

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.wear.phone.interactions.authentication.CodeChallenge
import androidx.wear.phone.interactions.authentication.CodeVerifier
import androidx.wear.phone.interactions.authentication.OAuthRequest
import androidx.wear.phone.interactions.authentication.OAuthResponse
import androidx.wear.phone.interactions.authentication.RemoteAuthClient
import com.ddc.wear.translate.BuildConfig

private const val TAG = "PhoneInput"

/** The name under which the page hands back what was entered. */
private const val PARAM_TEXT = "code"

/**
 * Returns a function that opens [pageUrl] on the paired phone, where pasting is easy, and waits
 * for what is entered there. The page is opened by Wear OS's "sign in on the phone" service, so
 * nothing of ours has to be installed on the phone; it answers by going to the `redirect_uri`
 * it was given, with the text in the `code` parameter and the `state` it received, as a sign-in
 * page would.
 *
 * [onText] receives the text; [onFailure] is called when the phone could not be reached or the
 * user backed out.
 */
@Composable
fun rememberPhoneInput(pageUrl: String, onText: (String) -> Unit, onFailure: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnText by rememberUpdatedState(onText)
    val currentOnFailure by rememberUpdatedState(onFailure)
    // Connected on the first use only: most visits to the screen never ask the phone.
    val link = remember(context) { arrayOfNulls<RemoteAuthClient>(1) }
    DisposableEffect(link) { onDispose { link[0]?.close() } }

    return remember(link, pageUrl) {
        {
            try {
                val client = link[0] ?: RemoteAuthClient.create(context).also { link[0] = it }
                // The service was made for OAuth and insists on a client id and a code challenge;
                // the page ignores both.
                val request = OAuthRequest.Builder(context)
                    .setAuthProviderUrl(Uri.parse(pageUrl))
                    .setClientId(context.packageName)
                    .setCodeChallenge(CodeChallenge(CodeVerifier()))
                    .build()
                if (BuildConfig.DEBUG) Log.d(TAG, "asking the phone: ${request.requestUrl}")
                client.sendAuthorizationRequest(
                    request,
                    ContextCompat.getMainExecutor(context),
                    object : RemoteAuthClient.Callback() {
                        override fun onAuthorizationResponse(request: OAuthRequest, response: OAuthResponse) {
                            val text = response.responseUrl?.getQueryParameter(PARAM_TEXT)?.trim()
                            // Never the answer itself: it is the key.
                            if (BuildConfig.DEBUG) Log.d(TAG, "the phone answered: error=${response.errorCode} length=${text?.length}")
                            if (text.isNullOrEmpty()) currentOnFailure() else currentOnText(text)
                        }

                        override fun onAuthorizationError(request: OAuthRequest, errorCode: Int) {
                            if (BuildConfig.DEBUG) Log.d(TAG, "the phone did not answer: error=$errorCode")
                            currentOnFailure()
                        }
                    },
                )
            } catch (e: RuntimeException) {
                // A request the service will not take.
                if (BuildConfig.DEBUG) Log.d(TAG, "could not ask the phone", e)
                currentOnFailure()
            } catch (e: LinkageError) {
                // No such service on this device.
                if (BuildConfig.DEBUG) Log.d(TAG, "could not ask the phone", e)
                currentOnFailure()
            }
        }
    }
}
