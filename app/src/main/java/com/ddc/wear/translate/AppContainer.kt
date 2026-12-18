package com.ddc.wear.translate

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.speech.RecognizerIntent
import com.ddc.wear.translate.cloud.AppIdentity
import com.ddc.wear.translate.cloud.CloudEndpoints
import com.ddc.wear.translate.cloud.CloudTranslationEngine
import com.ddc.wear.translate.cloud.GoogleCloud
import com.ddc.wear.translate.cloud.TranslationEngine
import com.ddc.wear.translate.data.ApiKeys
import com.ddc.wear.translate.data.History
import com.ddc.wear.translate.data.HistoryStore
import com.ddc.wear.translate.data.JsonStore
import com.ddc.wear.translate.data.LanguageCache
import com.ddc.wear.translate.data.LanguageCatalog
import com.ddc.wear.translate.data.LanguageChoice
import com.ddc.wear.translate.data.Languages
import com.ddc.wear.translate.data.OfflineLanguages
import com.ddc.wear.translate.data.OfflineModels
import com.ddc.wear.translate.data.Settings
import com.ddc.wear.translate.data.Translator
import com.ddc.wear.translate.offline.MlKitModels
import com.ddc.wear.translate.romanize.Romanizer
import com.ddc.wear.translate.romanize.ScriptRomanizer
import com.ddc.wear.translate.speech.CloudVoiceEngine
import com.ddc.wear.translate.speech.Speaker
import com.ddc.wear.translate.speech.VoiceCapture
import com.ddc.wear.translate.speech.VoiceEngine
import com.ddc.wear.translate.speech.WatchSpeaker
import com.ddc.wear.translate.speech.WatchVoiceEngine
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Replacements for the real services, for tests and the demo mode. */
class ContainerOverrides(
    val engine: TranslationEngine? = null,
    val speaker: Speaker? = null,
    val watchVoice: VoiceEngine? = null,
    val cloudVoice: VoiceEngine? = null,
    val dialogAvailable: (() -> Boolean)? = null,
    val filesDir: File? = null,
    val apiKey: String? = null,
    val locale: (() -> Locale)? = null,
    val isOnline: (() -> Boolean)? = null,
    /** Stands in for ML Kit; returning null switches the offline languages off altogether. */
    val offlineModels: (() -> OfflineModels?)? = null,
    val romanizer: Romanizer? = null,
)

/** Everything the app is made of, created once per process. */
class AppContainer(
    val context: Context,
    overrides: ContainerOverrides = ContainerOverrides(),
    val io: CoroutineDispatcher = Dispatchers.IO,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val filesDir: File = overrides.filesDir ?: context.filesDir
    val locale: () -> Locale = overrides.locale ?: { Locale.getDefault() }

    val settings = JsonStore(File(filesDir, "settings.json"), Settings.serializer(), Settings(), scope, io)
    val history = HistoryStore(JsonStore(File(filesDir, "history.json"), History.serializer(), History(), scope, io))
    val apiKeys = ApiKeys(settings, overrides.apiKey ?: BuildConfig.CLOUD_API_KEY)
    val choice = LanguageChoice(settings) { Languages.deviceLanguage(locale()) }

    /** Where Google Cloud is; pointed at a local server by debug builds under test. */
    @Volatile
    var endpoints = CloudEndpoints()

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    val cloud = GoogleCloud(http, { apiKeys.key.value }, identity(context), { endpoints })

    private val cloudEngine: TranslationEngine = overrides.engine ?: CloudTranslationEngine(cloud)

    /** A stand-in translator, set by the demo mode of debug builds. */
    val demoEngine = MutableStateFlow<TranslationEngine?>(null)
    val engine: TranslationEngine get() = demoEngine.value ?: cloudEngine

    /** Translation on the watch itself, for when there is no connection; null when switched off. */
    val offline: OfflineLanguages? =
        (if (overrides.offlineModels != null) overrides.offlineModels.invoke() else MlKitModels())
            ?.let { OfflineLanguages(it, scope) }

    val catalog = LanguageCatalog(
        cache = JsonStore(File(filesDir, "languages.json"), LanguageCache.serializer(), LanguageCache(), scope, io),
        engine = { engine },
        scope = scope,
        locale = locale,
    )

    val speaker: Speaker = overrides.speaker ?: WatchSpeaker(context, cloud, { settings.value }, scope, io)

    private val isOnline: () -> Boolean = overrides.isOnline ?: { online(context) }

    val translator = Translator(
        engine = { engine },
        history = history,
        settings = settings,
        speaker = { speaker },
        scope = scope,
        offline = { offline },
        isOnline = isOnline,
    )

    /** Translations into other scripts, also shown in Latin letters. */
    val romanizer: Romanizer = overrides.romanizer ?: ScriptRomanizer(scope)

    private val watchVoice: VoiceEngine = overrides.watchVoice ?: WatchVoiceEngine(context)
    private val cloudVoice: VoiceEngine = overrides.cloudVoice ?: CloudVoiceEngine(cloud, io)
    private val dialogAvailable: () -> Boolean = overrides.dialogAvailable ?: {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null
    }

    /** A microphone session for one screen; the screen cancels it when it goes away. */
    fun newVoiceCapture(): VoiceCapture =
        VoiceCapture(watchVoice, cloudVoice, dialogAvailable, { settings.value.voiceInput }, scope)

    /** The language to dictate in when the source is "detect": the watch's own. */
    fun dictationLanguage(source: String): String =
        if (source == Languages.AUTO || source.isBlank()) Languages.deviceLanguage(locale()) else source

    init {
        choice.ensureDefaults()
        // Japanese needs its dictionary: load it as soon as Japanese is one of the two languages.
        scope.launch {
            settings.state.map { setOf(it.source, it.target) }.distinctUntilChanged().collect { codes ->
                codes.forEach(romanizer::prepare)
            }
        }
    }

    private companion object {
        fun online(context: Context): Boolean {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        /** Package name and SHA-1 of the signing certificate, as the Cloud console wants them. */
        fun identity(context: Context): AppIdentity? = try {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signature = info.signingInfo?.apkContentsSigners?.firstOrNull()
            signature?.let {
                val sha1 = MessageDigest.getInstance("SHA-1").digest(it.toByteArray())
                AppIdentity(context.packageName, sha1.joinToString("") { byte -> "%02X".format(byte) })
            }
        } catch (e: Exception) {
            null
        }
    }
}
