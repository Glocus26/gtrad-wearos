package com.ddc.wear.translate.offline

import com.ddc.wear.translate.data.OfflineModels
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Translation on the watch itself with ML Kit, Google's on-device translation: the same family
 * of models as the offline mode of the Google Translate app. Each language is a download of
 * about 30 MB; English is the pivot of every model and needs none.
 */
class MlKitModels : OfflineModels {

    override val supported: Set<String> = TranslateLanguage.getAllLanguages().toSet()

    // Looked up at each use: ML Kit must not be touched before the app is fully started.
    private val manager: RemoteModelManager get() = RemoteModelManager.getInstance()

    /** The translator of the last pair, kept loaded: the next sentence comes much faster. */
    private var loaded: Pair<Pair<String, String>, Translator>? = null
    private val lock = Mutex()

    override suspend fun downloaded(): Set<String> =
        manager.getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet()

    override suspend fun download(code: String) {
        // No "Wi-Fi only": a watch on LTE far from home is exactly who needs this, and the
        // download was asked for by hand.
        manager.download(model(code), DownloadConditions.Builder().build()).await()
    }

    override suspend fun delete(code: String) {
        lock.withLock { release() }
        manager.deleteDownloadedModel(model(code)).await()
    }

    override suspend fun translate(text: String, source: String, target: String): String = lock.withLock {
        val pair = source to target
        val translator = loaded?.takeIf { it.first == pair }?.second ?: run {
            release()
            val options = TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
            Translation.getClient(options).also { loaded = pair to it }
        }
        translator.translate(text).await()
    }

    override suspend fun identify(text: String): String? {
        val identifier = LanguageIdentification.getClient()
        return try {
            identifier.identifyLanguage(text).await().takeUnless { it == UNDETERMINED }
        } finally {
            identifier.close()
        }
    }

    private fun release() {
        loaded?.second?.close()
        loaded = null
    }

    private fun model(code: String) = TranslateRemoteModel.Builder(code).build()

    private companion object {
        const val UNDETERMINED = "und"
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
