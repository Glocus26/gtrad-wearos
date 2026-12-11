package com.ddc.wear.translate.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.ddc.wear.translate.AppContainer
import com.ddc.wear.translate.LaunchRequest
import com.ddc.wear.translate.data.Request
import com.ddc.wear.translate.ui.screens.ApiKeyScreen
import com.ddc.wear.translate.ui.screens.ConversationScreen
import com.ddc.wear.translate.ui.screens.FullScreenText
import com.ddc.wear.translate.ui.screens.HistoryScreen
import com.ddc.wear.translate.ui.screens.HomeScreen
import com.ddc.wear.translate.ui.screens.LanguagePickerScreen
import com.ddc.wear.translate.ui.screens.OfflineScreen
import com.ddc.wear.translate.ui.screens.ListenScreen
import com.ddc.wear.translate.ui.screens.ResultScreen
import com.ddc.wear.translate.ui.screens.SettingsScreen
import com.ddc.wear.translate.ui.screens.VoiceInputScreen
import com.ddc.wear.translate.ui.screens.VoiceOutputScreen
import com.ddc.wear.translate.ui.theme.TranslateTheme

object Routes {
    const val HOME = "home"
    const val LANGUAGES = "languages/{side}"
    const val LISTEN = "listen/{hear}/{source}/{target}"
    const val RESULT = "result"
    const val FULL_SCREEN = "fullScreen"
    const val CONVERSATION = "conversation"
    const val HISTORY = "history"
    const val FAVOURITES = "favourites"
    const val SETTINGS = "settings"
    const val VOICE_INPUT = "settings/voiceInput"
    const val VOICE_OUTPUT = "settings/voiceOutput"
    const val API_KEY = "apiKey"
    const val OFFLINE = "settings/offline"

    const val SOURCE = "source"
    const val TARGET = "target"

    fun languages(side: String) = "languages/$side"

    /**
     * @param hear the language to dictate in
     * @param source the language to translate from (may be "auto")
     */
    fun listen(hear: String, source: String, target: String) =
        "listen/${Uri.encode(hear)}/${Uri.encode(source)}/${Uri.encode(target)}"
}

private fun NavBackStackEntry.arg(name: String): String = arguments?.getString(name).orEmpty()

/** Goes back one screen, but never past the home screen. */
private fun NavHostController.back() {
    if (previousBackStackEntry != null) popBackStack()
}

/** Opens [route] directly above the home screen, replacing whatever was in between. */
private fun NavHostController.fromHome(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { inclusive = false }
        launchSingleTop = true
    }
}

/** Root of the UI: theme, time and navigation. */
@Composable
fun TranslateApp(
    container: AppContainer,
    dynamicColor: Boolean = true,
    launchRequest: LaunchRequest? = null,
    onLaunchRequestHandled: () -> Unit = {},
) {
    TranslateTheme(dynamicColor = dynamicColor) {
        AppScaffold {
            val navController = rememberSwipeDismissableNavController()

            fun listenNow() {
                val settings = container.settings.value
                navController.fromHome(
                    Routes.listen(container.dictationLanguage(settings.source), settings.source, settings.target),
                )
            }

            fun translate(text: String) {
                val settings = container.settings.value
                container.translator.submit(Request(text, settings.source, settings.target))
                navController.fromHome(Routes.RESULT)
            }

            // Requests coming from the tile or the complication.
            var keyboardRequested by remember { mutableStateOf(false) }
            LaunchedEffect(launchRequest) {
                when (launchRequest) {
                    null -> return@LaunchedEffect
                    LaunchRequest.VOICE -> listenNow()
                    LaunchRequest.CONVERSATION -> navController.fromHome(Routes.CONVERSATION)
                    LaunchRequest.KEYBOARD -> {
                        navController.popBackStack(Routes.HOME, inclusive = false)
                        keyboardRequested = true
                    }
                }
                onLaunchRequestHandled()
            }

            // Coming back to the app: get Google's list of languages if ours is missing or old.
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                container.catalog.publish()
                // Without a key there is no list to ask Google for.
                if (container.cloud.hasKey || container.demoEngine.value != null) container.catalog.refreshIfStale()
                container.speaker.warmUp()
            }

            SwipeDismissableNavHost(navController = navController, startDestination = Routes.HOME) {
                composable(Routes.HOME) {
                    HomeScreen(
                        container = container,
                        onVoice = { listenNow() },
                        onTranslateText = { translate(it) },
                        onConversation = { navController.navigate(Routes.CONVERSATION) },
                        onPickSource = { navController.navigate(Routes.languages(Routes.SOURCE)) },
                        onPickTarget = { navController.navigate(Routes.languages(Routes.TARGET)) },
                        onOpenEntry = { entry ->
                            container.translator.show(entry)
                            navController.navigate(Routes.RESULT)
                        },
                        onHistory = { navController.navigate(Routes.HISTORY) },
                        onFavourites = { navController.navigate(Routes.FAVOURITES) },
                        onSettings = { navController.navigate(Routes.SETTINGS) },
                        keyboardRequested = keyboardRequested,
                        onKeyboardRequestHandled = { keyboardRequested = false },
                    )
                }
                composable(Routes.LANGUAGES) { entry ->
                    LanguagePickerScreen(
                        container = container,
                        forSource = entry.arg("side") == Routes.SOURCE,
                        onDone = { navController.back() },
                    )
                }
                composable(Routes.LISTEN) { entry ->
                    val source = entry.arg("source")
                    val target = entry.arg("target")
                    ListenScreen(
                        container = container,
                        language = entry.arg("hear"),
                        onText = { text ->
                            container.translator.submit(Request(text, source, target))
                            navController.fromHome(Routes.RESULT)
                        },
                        onOpenSettings = { navController.navigate(Routes.VOICE_INPUT) },
                    )
                }
                composable(Routes.RESULT) {
                    ResultScreen(
                        container = container,
                        onNewVoice = {
                            // Same direction as the translation on screen, whatever was set since.
                            val request = container.translator.result.value?.request
                            if (request == null) {
                                listenNow()
                            } else {
                                navController.fromHome(
                                    Routes.listen(container.dictationLanguage(request.source), request.source, request.target),
                                )
                            }
                        },
                        onReply = { hear, into -> navController.fromHome(Routes.listen(hear, hear, into)) },
                        onFullScreen = { navController.navigate(Routes.FULL_SCREEN) },
                        onApiKey = { navController.navigate(Routes.API_KEY) },
                        onBack = { navController.back() },
                    )
                }
                composable(Routes.FULL_SCREEN) {
                    FullScreenText(container = container, onBack = { navController.back() })
                }
                composable(Routes.CONVERSATION) {
                    ConversationScreen(container = container)
                }
                composable(Routes.HISTORY) {
                    HistoryScreen(
                        container = container,
                        favourites = false,
                        onOpen = { entry ->
                            container.translator.show(entry)
                            navController.navigate(Routes.RESULT)
                        },
                    )
                }
                composable(Routes.FAVOURITES) {
                    HistoryScreen(
                        container = container,
                        favourites = true,
                        onOpen = { entry ->
                            container.translator.show(entry)
                            navController.navigate(Routes.RESULT)
                        },
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        container = container,
                        onVoiceInput = { navController.navigate(Routes.VOICE_INPUT) },
                        onVoiceOutput = { navController.navigate(Routes.VOICE_OUTPUT) },
                        onApiKey = { navController.navigate(Routes.API_KEY) },
                        onOffline = if (container.offline != null) {
                            { navController.navigate(Routes.OFFLINE) }
                        } else {
                            null
                        },
                    )
                }
                composable(Routes.OFFLINE) { OfflineScreen(container) }
                composable(Routes.VOICE_INPUT) { VoiceInputScreen(container) }
                composable(Routes.VOICE_OUTPUT) { VoiceOutputScreen(container) }
                composable(Routes.API_KEY) { ApiKeyScreen(container) }
            }
        }
    }
}
