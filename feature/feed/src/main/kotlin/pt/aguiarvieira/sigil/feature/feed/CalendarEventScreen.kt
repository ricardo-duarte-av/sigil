package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.calendar.CalendarEvent
import pt.aguiarvieira.sigil.core.data.calendar.CalendarTime
import pt.aguiarvieira.sigil.core.data.calendar.RsvpStatus
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalOpenHashtag
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteContent
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A NIP-52 calendar event: when and where, what it's about, who's coming, and the account's answer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarEventRoute(
    kind: Int,
    author: String,
    d: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CalendarEventViewModel =
        hiltViewModel<CalendarEventViewModel, CalendarEventViewModel.Factory>(key = "$kind:$author:$d") {
            it.create(kind, author, d)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val readOnly = stringResource(R.string.calendar_read_only)
    val failed = stringResource(R.string.calendar_failed)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                WriteMessage.ReadOnly -> {
                    snackbar.showSnackbar(readOnly)
                }

                WriteMessage.Failed -> {
                    snackbar.showSnackbar(failed)
                }

                else -> {}
            }
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.event?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
            )
        },
    ) { padding ->
        val event = state.event
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            when {
                state.loading -> {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        SigilLoadingIndicator(Modifier.size(56.dp))
                    }
                }

                event == null -> {
                    Text(stringResource(R.string.calendar_not_found), Modifier.padding(24.dp))
                }

                else -> {
                    EventBody(event, state, onOpenProfile, onOpenNote, viewModel::answer)
                }
            }
        }
    }
}

@Composable
private fun EventBody(
    event: CalendarEvent,
    state: CalendarEventState,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onAnswer: (RsvpStatus) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        event.image?.let {
            AsyncImage(
                it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO),
            )
        }
        EventDetails(event, state, onOpenProfile, onOpenNote, onAnswer)
    }
}

@Composable
private fun EventDetails(
    event: CalendarEvent,
    state: CalendarEventState,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onAnswer: (RsvpStatus) -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(event.title, style = MaterialTheme.typography.headlineSmall)
        IconLine(Icons.Outlined.Event, whenText(event))
        Where(event.locations)
        Person(event.author, state.profiles[event.author.hex], onOpenProfile)
        event.summary?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        if (event.description.isNotEmpty()) NoteContent(event.description, onOpenProfile, onOpenNote)
        Answer(state.mine, state.answering, onAnswer)
        Coming(state, onOpenProfile)
        Hashtags(event.hashtags)
    }
}

@Composable
private fun IconLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Each place; a tap opens it in a maps app. */
@Composable
private fun Where(locations: List<String>) {
    val uri = LocalUriHandler.current
    locations.forEach { place ->
        val link = place.takeIf { it.startsWith("https://") } ?: "geo:0,0?q=" + URLEncoder.encode(place, "UTF-8")
        IconLine(
            Icons.Outlined.Place,
            place,
            Modifier.clip(MaterialTheme.shapes.small).clickable { runCatching { uri.openUri(link) } },
        )
    }
}

@Composable
private fun Person(
    key: PublicKey,
    profile: Profile?,
    onOpenProfile: (PublicKey) -> Unit,
) {
    Row(
        Modifier.clip(MaterialTheme.shapes.medium).clickable { onOpenProfile(key) },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SigilAvatar(key, name = profile?.name, picture = profile?.picture, size = 32.dp)
        Text(profile?.name ?: key.shortNpub, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Answer(
    mine: RsvpStatus?,
    answering: Boolean,
    onAnswer: (RsvpStatus) -> Unit,
) {
    val options = RsvpStatus.entries
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, status ->
            SegmentedButton(
                selected = status == mine,
                onClick = { onAnswer(status) },
                enabled = !answering,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) {
                Text(stringResource(label(status)), maxLines = 1)
            }
        }
    }
}

/** Who said they're going (or maybe), with their pictures. */
@Composable
private fun Coming(
    state: CalendarEventState,
    onOpenProfile: (PublicKey) -> Unit,
) {
    val going =
        state.rsvps
            .filterValues { it == RsvpStatus.Accepted }
            .keys
            .toList()
    val maybe = state.rsvps.count { it.value == RsvpStatus.Tentative }
    if (going.isEmpty() && maybe == 0) return
    ComingLine(going, maybe, state.profiles, onOpenProfile)
}

@Composable
private fun ComingLine(
    going: List<PublicKey>,
    maybe: Int,
    profiles: Map<String, Profile>,
    onOpenProfile: (PublicKey) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            pluralStringResource(R.plurals.calendar_going_count, going.size, going.size) +
                if (maybe > 0) " · " + pluralStringResource(R.plurals.calendar_maybe_count, maybe, maybe) else "",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            going.take(MAX_FACES).forEach { key ->
                val profile = profiles[key.hex]
                SigilAvatar(
                    key,
                    name = profile?.name,
                    picture = profile?.picture,
                    size = 32.dp,
                    modifier = Modifier.clip(CircleShape).clickable { onOpenProfile(key) },
                )
            }
        }
    }
}

@Composable
private fun Hashtags(tags: List<String>) {
    if (tags.isEmpty()) return
    val open = LocalOpenHashtag.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { tag -> AssistChip(onClick = { open(tag) }, label = { Text("#$tag") }) }
    }
}

private fun label(status: RsvpStatus) =
    when (status) {
        RsvpStatus.Accepted -> R.string.calendar_going
        RsvpStatus.Tentative -> R.string.calendar_maybe
        RsvpStatus.Declined -> R.string.calendar_declined
    }

/** Start, and end when given, in the phone's time zone (whole days as dates). */
private fun whenText(event: CalendarEvent): String {
    val start = format(event.start)
    val end = event.end?.let(::format)?.takeIf { it != start }
    return if (end == null) start else "$start – $end"
}

private fun format(time: CalendarTime): String =
    when (time) {
        is CalendarTime.Day -> {
            time.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
        }

        is CalendarTime.Moment -> {
            Instant
                .ofEpochSecond(time.epochSeconds)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
        }
    }

private const val COVER_RATIO = 2f
private const val MAX_FACES = 40
