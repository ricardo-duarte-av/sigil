package pt.aguiarvieira.sigil.core.data.translate

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What a translation came to. */
sealed interface Translated {
    /** [text] in the device's language, from [from] (a BCP-47 tag). */
    data class Text(
        val text: String,
        val from: String,
    ) : Translated

    /** Already in the device's language, or a language Sigil can't tell or translate. */
    data object NotNeeded : Translated

    /** [reason] is what ML Kit said, to show and report. */
    data class Failed(
        val reason: String,
    ) : Translated
}

/**
 * Translates notes into the device's language on the phone (ML Kit): nothing is sent anywhere,
 * though each language's model (~30 MB) is downloaded from Google the first time it's needed.
 */
@Singleton
class NoteTranslator
    @Inject
    constructor() {
        private val identifier by lazy { LanguageIdentification.getClient() }

        @Suppress("TooGenericExceptionCaught") // ML Kit fails with assorted exceptions; all mean "couldn't".
        suspend fun translate(text: String): Translated {
            val target = TranslateLanguage.fromLanguageTag(Locale.getDefault().language) ?: return Translated.NotNeeded
            return try {
                val tag = identifier.identifyLanguage(text).await()
                val source = TranslateLanguage.fromLanguageTag(tag)
                if (tag == UNDETERMINED || source == null || source == target) {
                    Translated.NotNeeded
                } else {
                    val options =
                        TranslatorOptions
                            .Builder()
                            .setSourceLanguage(
                                source
                            ).setTargetLanguage(target)
                            .build()
                    Translation.getClient(options).use { client ->
                        client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                        Translated.Text(client.translate(text).await(), tag)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Translation failed", e)
                Translated.Failed(e.message ?: e.javaClass.simpleName)
            }
        }

        private companion object {
            const val UNDETERMINED = "und"
            const val TAG = "NoteTranslator"
        }
    }

private suspend fun <T> Task<T>.await(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }
