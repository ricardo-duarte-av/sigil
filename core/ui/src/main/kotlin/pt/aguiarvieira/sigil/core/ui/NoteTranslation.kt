package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.Locale
import pt.aguiarvieira.sigil.core.data.translate.NoteTranslator
import pt.aguiarvieira.sigil.core.data.translate.Translated
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator

/** A note's translation, asked for from its menu and shown under it. */
@Stable
class NoteTranslation internal constructor(
    private val text: String,
    /** Null in previews and screenshot tests, where there's nothing to translate with. */
    private val translator: NoteTranslator?,
) {
    var result by mutableStateOf<Translated?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    suspend fun run() {
        val engine = translator ?: return
        if (busy || result is Translated.Text) return
        busy = true
        result = engine.translate(text)
        busy = false
    }
}

@Composable
internal fun rememberNoteTranslation(text: String): NoteTranslation {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    return remember(text) { NoteTranslation(text, if (inspection) null else context.translator()) }
}

/** The translation, a spinner while it's made, or why there's none. */
@Composable
internal fun TranslationView(
    translation: NoteTranslation,
    modifier: Modifier = Modifier,
) {
    val result = translation.result
    if (!translation.busy && result == null) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            when (result) {
                null -> {
                    SigilLoadingIndicator(Modifier.size(32.dp))
                }

                is Translated.Text -> {
                    Text(
                        stringResource(R.string.translated_from, Locale.forLanguageTag(result.from).displayLanguage),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(result.text, style = MaterialTheme.typography.bodyLarge)
                }

                Translated.NotNeeded -> {
                    Text(stringResource(R.string.translate_not_needed), style = MaterialTheme.typography.bodyMedium)
                }

                is Translated.Failed -> {
                    Text(
                        stringResource(R.string.translate_failed, result.reason),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
