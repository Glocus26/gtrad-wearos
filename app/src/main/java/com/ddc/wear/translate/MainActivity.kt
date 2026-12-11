package com.ddc.wear.translate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ddc.wear.translate.ui.TranslateApp
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** What the tile or the complication asked for, until the UI has acted on it. */
    private val launchRequest = MutableStateFlow<LaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        BuildHooks.onLaunch(this)

        val container = (application as TranslateApplication).container
        if (savedInstanceState == null) launchRequest.value = Launch.parse(intent)

        setContent {
            val request by launchRequest.collectAsStateWithLifecycle()
            TranslateApp(
                container = container,
                launchRequest = request,
                onLaunchRequestHandled = { launchRequest.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        BuildHooks.onLaunch(this)
        Launch.parse(intent)?.let { launchRequest.value = it }
    }
}
