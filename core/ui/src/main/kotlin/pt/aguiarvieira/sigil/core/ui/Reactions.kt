package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.emptyFlow
import pt.aguiarvieira.sigil.core.data.CustomEmoji
import pt.aguiarvieira.sigil.core.data.Reaction

/** Emoji offered first in the picker. */
private val QUICK = listOf("❤️", "🤙", "😂", "🔥", "👀", "🫂", "🎉", "😢", "🙏", "💯", "🤔", "⚡")

/** A reaction as drawn: a custom emoji's image, or the emoji itself. */
@Composable
internal fun ReactionGlyph(
    reaction: Reaction,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    val url = reaction.emojiUrl
    if (url != null) {
        AsyncImage(model = url, contentDescription = reaction.content, modifier = modifier.size(size))
    } else {
        Text(reaction.content, modifier = modifier, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Picks a reaction: common emoji, the account's custom emoji (NIP-30, loaded with [loadCustom]),
 * or any emoji typed in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReactionSheet(
    onDismiss: () -> Unit,
    onPick: (Reaction) -> Unit,
    loadCustom: suspend () -> List<CustomEmoji>,
    modifier: Modifier = Modifier,
) {
    var custom by remember { mutableStateOf<List<CustomEmoji>?>(null) }
    val load by rememberUpdatedState(loadCustom)
    LaunchedEffect(Unit) { custom = load() }
    val typed = rememberTextFieldState()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.reaction_title), style = MaterialTheme.typography.titleLarge)
            EmojiGrid(QUICK.map(::Reaction), onPick)
            custom?.takeIf { it.isNotEmpty() }?.let { emoji ->
                Text(stringResource(R.string.reaction_custom), style = MaterialTheme.typography.titleSmall)
                EmojiGrid(emoji.map(Reaction::custom), onPick)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val send = {
                    typed.text
                        .toString()
                        .trim()
                        .takeIf { it.isNotEmpty() && it != "+" }
                        ?.let { onPick(Reaction(it)) }
                }
                OutlinedTextField(
                    state = typed,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.reaction_other)) },
                    inputTransformation = InputTransformation.maxLengthReject(MAX_TYPED),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    onKeyboardAction = { send() },
                )
                TextButton(onClick = { send() }, enabled = typed.text.isNotBlank()) {
                    Text(stringResource(R.string.reaction_send))
                }
            }
        }
    }
}

@Composable
private fun EmojiGrid(
    reactions: List<Reaction>,
    onPick: (Reaction) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        reactions.forEach { reaction ->
            FilledTonalIconButton(onClick = { onPick(reaction) }) {
                ReactionGlyph(reaction, size = 24.dp)
            }
        }
    }
}

/** What a note drew, by emoji, as chips (on the note a thread is about). */
@Composable
internal fun ReactionTallies(
    noteId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val tallies by remember(noteId) {
        if (inspection) emptyFlow() else context.reactions().tallies(noteId)
    }.collectAsStateWithLifecycle(emptyList())
    if (tallies.isEmpty()) return
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tallies.forEach { tally ->
            val reaction = if (tally.reaction.isLike) Reaction("❤️") else tally.reaction
            SuggestionChip(
                onClick = {},
                icon = { ReactionGlyph(reaction, size = 18.dp) },
                label = { Text(tally.count.toString()) },
            )
        }
    }
}

private const val MAX_TYPED = 32
