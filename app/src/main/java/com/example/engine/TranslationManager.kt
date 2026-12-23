package com.example.engine

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TranslationManager {
    private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }
    private val translators = mutableMapOf<Pair<String, String>, Translator>()

    suspend fun getDownloadedLanguageCodes(): Set<String> {
        val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).awaitTask()
        return models.mapTo(mutableSetOf()) { it.language }
    }

    suspend fun isPackDownloaded(language: StoryLanguage): Boolean {
        if (!language.requiresTranslation) return true
        val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
        return modelManager.isModelDownloaded(model).awaitTask()
    }

    suspend fun downloadPack(language: StoryLanguage) {
        if (!language.requiresTranslation) return
        val conditions = DownloadConditions.Builder().build()
        // Ensure both pivot directions work offline via English
        val translator = getOrCreateTranslator(language.mlKitCode, TranslateLanguage.ENGLISH)
        translator.downloadModelIfNeeded(conditions).awaitTask()
    }

    suspend fun deletePack(language: StoryLanguage) {
        if (!language.requiresTranslation) return
        closePair(language.mlKitCode, TranslateLanguage.ENGLISH)
        closePair(TranslateLanguage.ENGLISH, language.mlKitCode)
        val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
        modelManager.deleteDownloadedModel(model).awaitTask()
    }

    suspend fun translateToEnglish(text: String, source: StoryLanguage): String {
        if (!source.requiresTranslation || text.isBlank()) return text
        val translator = getOrCreateTranslator(source.mlKitCode, TranslateLanguage.ENGLISH)
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions).awaitTask()
        return translatePreservingParagraphs(translator, text)
    }

    suspend fun translateFromEnglish(text: String, target: StoryLanguage): String {
        if (!target.requiresTranslation || text.isBlank()) return text
        val translator = getOrCreateTranslator(TranslateLanguage.ENGLISH, target.mlKitCode)
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions).awaitTask()
        return translatePreservingParagraphs(translator, text)
    }

    private suspend fun translatePreservingParagraphs(translator: Translator, text: String): String {
        val normalized = text.replace("\r\n", "\n")
        val paragraphs = normalized.split("\n\n")
        if (paragraphs.size <= 1) {
            return translator.translate(normalized).awaitTask()
        }
        val translated = ArrayList<String>(paragraphs.size)
        for (para in paragraphs) {
            if (para.isBlank()) {
                translated.add(para)
            } else {
                translated.add(translator.translate(para).awaitTask())
            }
        }
        return translated.joinToString("\n\n")
    }

    private fun getOrCreateTranslator(sourceCode: String, targetCode: String): Translator =
        synchronized(translators) {
            val key = sourceCode to targetCode
            translators.getOrPut(key) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(sourceCode)
                    .setTargetLanguage(targetCode)
                    .build()
                Translation.getClient(options)
            }
        }

    private fun closePair(sourceCode: String, targetCode: String) {
        synchronized(translators) {
            translators.remove(sourceCode to targetCode)?.close()
        }
    }

    fun close() {
        synchronized(translators) {
            translators.values.forEach { it.close() }
            translators.clear()
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T =
    suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
