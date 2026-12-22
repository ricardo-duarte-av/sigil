package pt.aguiarvieira.sigil.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.background.SyncWorker
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalOpenAddress
import pt.aguiarvieira.sigil.core.ui.LocalOpenArticle
import pt.aguiarvieira.sigil.core.ui.LocalOpenHashtag
import pt.aguiarvieira.sigil.core.ui.LocalOpenZap
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.ZapSheet
import pt.aguiarvieira.sigil.core.ui.ZapTarget
import pt.aguiarvieira.sigil.feature.articles.ArticleEditorRoute
import pt.aguiarvieira.sigil.feature.articles.ArticleRoute
import pt.aguiarvieira.sigil.feature.compose.ComposeRoute
import pt.aguiarvieira.sigil.feature.feed.CalendarEventRoute
import pt.aguiarvieira.sigil.feature.feed.CommunitiesRoute
import pt.aguiarvieira.sigil.feature.feed.CommunityRoute
import pt.aguiarvieira.sigil.feature.feed.CustomFeedRoute
import pt.aguiarvieira.sigil.feature.feed.CustomFeedsRoute
import pt.aguiarvieira.sigil.feature.feed.ExploreRoute
import pt.aguiarvieira.sigil.feature.feed.FollowPackRoute
import pt.aguiarvieira.sigil.feature.feed.FollowPacksRoute
import pt.aguiarvieira.sigil.feature.feed.HashtagRoute
import pt.aguiarvieira.sigil.feature.feed.HomeRoute
import pt.aguiarvieira.sigil.feature.feed.LiveStreamRoute
import pt.aguiarvieira.sigil.feature.messages.ChatRoute
import pt.aguiarvieira.sigil.feature.messages.ConversationsRoute
import pt.aguiarvieira.sigil.feature.messages.GroupChatRoute
import pt.aguiarvieira.sigil.feature.messages.GroupsRoute
import pt.aguiarvieira.sigil.feature.messages.InboxRoute
import pt.aguiarvieira.sigil.feature.messages.NewChatRoute
import pt.aguiarvieira.sigil.feature.notifications.NotificationsRoute
import pt.aguiarvieira.sigil.feature.onboarding.OnboardingRoute
import pt.aguiarvieira.sigil.feature.profile.BookmarksRoute
import pt.aguiarvieira.sigil.feature.profile.EditProfileRoute
import pt.aguiarvieira.sigil.feature.profile.FollowsRoute
import pt.aguiarvieira.sigil.feature.profile.KeyRoute
import pt.aguiarvieira.sigil.feature.profile.ListsRoute
import pt.aguiarvieira.sigil.feature.profile.MutedRoute
import pt.aguiarvieira.sigil.feature.profile.ProfileRoute
import pt.aguiarvieira.sigil.feature.profile.SettingsRoute
import pt.aguiarvieira.sigil.feature.profile.WalletRoute
import pt.aguiarvieira.sigil.feature.relays.RelaysRoute
import pt.aguiarvieira.sigil.feature.thread.ThreadRoute

/**
 * The signed-in app: a short navigation bar on phones and a navigation rail on wider windows (the
 * scaffold picks from the window size class), around one Navigation 3 back stack.
 *
 * Choosing a destination makes it the stack's root, so Back from a top-level destination leaves the
 * app, as the platform expects. Notes and profiles open on top of it.
 */
@Composable
fun SigilApp(
    account: PublicKey,
    modifier: Modifier = Modifier,
    launch: LaunchTarget? = null,
    onLaunchHandle: () -> Unit = {},
) {
    val backStack = rememberNavBackStack(HomeKey)
    val onLaunchHandleNow by rememberUpdatedState(onLaunchHandle)
    LaunchedEffect(launch) {
        if (launch != null) {
            backStack.open(launch)
            onLaunchHandleNow()
        }
    }
    val current = TopLevel.entries.firstOrNull { it.key == backStack.firstOrNull() } ?: TopLevel.Home
    val openNote: (String, PublicKey?) -> Unit = { id, author -> backStack.add(NoteKey(id, author?.hex)) }
    val openProfile: (PublicKey) -> Unit = { key ->
        val onOwnProfileTab = key == account && current == TopLevel.Profile && backStack.size == 1
        if (!onOwnProfileTab) backStack.add(UserKey(key.hex))
    }
    val back: () -> Unit = { backStack.pop() }
    val reply: (Note) -> Unit = { backStack.add(ComposeKey(replyTo = it.id)) }
    val quote: (Note) -> Unit = { backStack.add(ComposeKey(quote = it.id, quoteAuthor = it.author.hex)) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }

    val openHashtag: (String) -> Unit = { tag ->
        val key = HashtagKey(tag)
        if (backStack.lastOrNull() != key) backStack.add(key)
    }

    val openArticle: (PublicKey, String) -> Unit = { author, d ->
        val key = ArticleKey(author.hex, d)
        if (backStack.lastOrNull() != key) backStack.add(key)
    }

    val openAddress: (Int, PublicKey, String) -> Unit = { kind, author, d ->
        val key = addressKey(kind, author.hex, d)
        if (key != null && backStack.lastOrNull() != key) backStack.add(key)
    }

    var zapTarget by remember { mutableStateOf<ZapTarget?>(null) }
    val openZap: (ZapTarget) -> Unit = { zapTarget = it }

    CompositionLocalProvider(
        LocalSnackbar provides snackbar,
        LocalOpenHashtag provides openHashtag,
        LocalOpenZap provides openZap,
        LocalOpenArticle provides openArticle,
        LocalOpenAddress provides openAddress,
    ) {
        Box(modifier) {
            Shell(backStack, current, account, Routes(openNote, openProfile, back, reply, quote, notify))
            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = SNACKBAR_LIFT),
            )
        }
        zapTarget?.let { target -> ZapSheet(target, onDismiss = { zapTarget = null }) }
    }
}

/** The empty detail pane beside a list on wide windows, before anything is opened. */
@Composable
private fun DetailPlaceholder(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}

/** Where screens can send the user, shared by every route. */
private class Routes(
    val openNote: (String, PublicKey?) -> Unit,
    val openProfile: (PublicKey) -> Unit,
    val back: () -> Unit,
    val reply: (Note) -> Unit,
    val quote: (Note) -> Unit,
    val notify: (String) -> Unit,
)

@Suppress("LongMethod") // The app's one wiring point: every route meets here.
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun Shell(
    backStack: NavBackStack<NavKey>,
    current: TopLevel,
    account: PublicKey,
    routes: Routes,
    shell: ShellViewModel = hiltViewModel(),
) {
    val unreadNotifications by shell.unreadNotifications.collectAsStateWithLifecycle()
    val unreadMessages by shell.unreadMessages.collectAsStateWithLifecycle()
    val openNote = routes.openNote
    val openProfile = routes.openProfile
    val back = routes.back
    val reply = routes.reply
    val quote = routes.quote
    val notify = routes.notify
    val openFollows: (PublicKey, Boolean) -> Unit = { key, followers -> backStack.add(FollowsKey(key.hex, followers)) }
    NavigationSuiteScaffold(
        modifier = Modifier,
        navigationItems = {
            TopLevel.entries.forEach { destination ->
                val selected = destination == current
                NavigationSuiteItem(
                    selected = selected,
                    onClick = {
                        if (!selected || backStack.size > 1) {
                            backStack.clear()
                            backStack.add(destination.key)
                        }
                    },
                    icon = {
                        BadgedBox(
                            badge = {
                                val unread =
                                    when (destination) {
                                        TopLevel.Notifications -> unreadNotifications
                                        TopLevel.Messages -> unreadMessages
                                        else -> 0
                                    }
                                if (unread > 0) {
                                    Badge { Text(if (unread > MAX_BADGE) "$MAX_BADGE+" else unread.toString()) }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.icon,
                                contentDescription = null,
                            )
                        }
                    },
                    label = { Text(stringResource(destination.label)) },
                )
            }
        },
    ) {
        // Wide windows (tablets, unfolded foldables): lists on the left, the opened note or chat beside.
        val listDetail = rememberListDetailSceneStrategy<NavKey>()
        val pickNote = stringResource(R.string.detail_pick_note)
        val pickChat = stringResource(R.string.detail_pick_chat)
        val notesList = ListDetailSceneStrategy.listPane { DetailPlaceholder(pickNote) }
        val chatsList = ListDetailSceneStrategy.listPane { DetailPlaceholder(pickChat) }
        val detail = ListDetailSceneStrategy.detailPane()
        // Expressive motion: pushes slide in on the spatial spring, tab switches only fade through.
        val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        NavDisplay(
            backStack = backStack,
            onBack = back,
            sceneStrategies = listOf(listDetail),
            transitionSpec = {
                if (targetState.entries.size <= 1 && initialState.entries.size <= 1 && backStack.size <= 1) {
                    fadeIn(fade) togetherWith fadeOut(fade)
                } else {
                    (slideInHorizontally(slide) { it / SLIDE_FRACTION } + fadeIn(fade)) togetherWith fadeOut(fade)
                }
            },
            popTransitionSpec = {
                fadeIn(fade) togetherWith (slideOutHorizontally(slide) { it / SLIDE_FRACTION } + fadeOut(fade))
            },
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            entryProvider =
                entryProvider {
                    entry<HomeKey>(metadata = notesList) {
                        HomeRoute(
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onOpenRelays = { backStack.add(RelaysKey) },
                            onOpenSearch = {
                                backStack.clear()
                                backStack.add(ExploreKey)
                            },
                            onCompose = { backStack.add(ComposeKey()) },
                            onWriteArticle = { backStack.add(ArticleEditorKey()) },
                            onOpenCommunities = { backStack.add(CommunitiesKey) },
                            onOpenFollowPacks = { backStack.add(FollowPacksKey) },
                            onOpenLive = { owner, d -> backStack.add(LiveKey(owner, d)) },
                            onReply = reply,
                            onQuote = quote,
                        )
                    }
                    entry<ExploreKey>(metadata = notesList) {
                        ExploreRoute(
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                            onOpenFollowPacks = { backStack.add(FollowPacksKey) },
                            onOpenFeeds = { backStack.add(CustomFeedsKey) },
                        )
                    }
                    entry<HashtagKey>(metadata = notesList) { key ->
                        HashtagRoute(
                            tag = key.tag,
                            onBack = back,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                        )
                    }
                    entry<MessagesKey>(metadata = chatsList) {
                        ConversationsRoute(
                            onOpenChat = { backStack.add(ChatKey(it)) },
                            onNewChat = { backStack.add(NewChatKey) },
                            onEditInbox = { backStack.add(InboxKey) },
                            onOpenGroups = { backStack.add(GroupsKey) },
                        )
                    }
                    entry<InboxKey> { InboxRoute(onBack = back) }
                    entry<ChatKey>(
                        metadata = detail
                    ) { key -> ChatRoute(room = key.room, onBack = back, onOpenProfile = openProfile) }
                    entry<NewChatKey> {
                        NewChatRoute(
                            onBack = back,
                            onPick = { hex ->
                                back()
                                backStack.add(ChatKey(hex))
                            },
                        )
                    }
                    entry<NotificationsKey>(metadata = notesList) {
                        val context = LocalContext.current
                        NotificationsRoute(
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onTestBackground = { SyncWorker.testSoon(context) },
                        )
                    }
                    entry<ProfileKey>(metadata = notesList) {
                        ProfileRoute(
                            key = account,
                            onBack = null,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                            onOpenKey = { backStack.add(KeyBackupKey) },
                            onMessage = { backStack.add(ChatKey(it.hex)) },
                            onEditProfile = { backStack.add(EditProfileKey) },
                            onOpenMuteList = { backStack.add(MutedKey) },
                            onOpenFollows = openFollows,
                            onOpenBookmarks = { backStack.add(BookmarksKey) },
                            onOpenSettings = { backStack.add(SettingsKey()) },
                            onOpenLists = { backStack.add(ListsKey) },
                        )
                    }
                    entry<ArticleKey>(metadata = detail) { key ->
                        ArticleRoute(
                            author = key.author,
                            d = key.d,
                            onBack = back,
                            onOpenNote = openNote,
                            onEdit = { backStack.add(ArticleEditorKey(it)) },
                            onOpenProfile = openProfile,
                        )
                    }
                    entry<LiveKey>(metadata = detail) { key ->
                        LiveStreamRoute(owner = key.owner, d = key.d, onBack = back, onOpenProfile = openProfile)
                    }
                    entry<CalendarEventKey>(metadata = detail) { key ->
                        CalendarEventRoute(
                            kind = key.kind,
                            author = key.author,
                            d = key.d,
                            onBack = back,
                            onOpenProfile = openProfile,
                            onOpenNote = openNote,
                        )
                    }
                    entry<CustomFeedsKey> {
                        CustomFeedsRoute(onBack = back, onOpen = { backStack.add(CustomFeedKey(it.key.hex, it.d)) })
                    }
                    entry<CustomFeedKey>(metadata = notesList) { key ->
                        CustomFeedRoute(
                            providerKey = key.provider,
                            d = key.d,
                            onBack = back,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                        )
                    }
                    entry<FollowPacksKey> {
                        FollowPacksRoute(onBack = back, onOpen = { backStack.add(FollowPackKey(it.author.hex, it.d)) })
                    }
                    entry<FollowPackKey>(metadata = detail) { key ->
                        FollowPackRoute(author = key.author, d = key.d, onBack = back, onOpenProfile = openProfile)
                    }
                    entry<CommunitiesKey> {
                        CommunitiesRoute(onBack = back, onOpen = { backStack.add(CommunityKey(it.owner, it.d)) })
                    }
                    entry<CommunityKey>(metadata = detail) { key ->
                        CommunityRoute(
                            owner = key.owner,
                            d = key.d,
                            onBack = back,
                            onOpenProfile = openProfile,
                            onOpenNote = openNote,
                        )
                    }
                    entry<ArticleEditorKey> { key ->
                        ArticleEditorRoute(
                            d = key.d,
                            onBack = back,
                            onPublish = { d ->
                                backStack.removeAt(backStack.lastIndex)
                                // A new article opens once published; an edited one is already open below.
                                if (key.d == null) backStack.add(ArticleKey(account.hex, d))
                            },
                        )
                    }
                    entry<NoteKey>(metadata = detail) { key ->
                        ThreadRoute(
                            noteId = key.id,
                            author = key.author,
                            onBack = back,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                        )
                    }
                    entry<UserKey>(metadata = notesList) { key ->
                        PublicKey.parse(key.pubkey)?.let {
                            ProfileRoute(
                                key = it,
                                onBack = back,
                                onOpenNote = openNote,
                                onOpenProfile = openProfile,
                                onReply = reply,
                                onQuote = quote,
                                onOpenKey = { backStack.add(KeyBackupKey) },
                                onMessage = { backStack.add(ChatKey(it.hex)) },
                                onEditProfile = { backStack.add(EditProfileKey) },
                                onOpenMuteList = { backStack.add(MutedKey) },
                                onOpenFollows = openFollows,
                                onOpenBookmarks = { backStack.add(BookmarksKey) },
                                onOpenSettings = { backStack.add(SettingsKey()) },
                                onOpenLists = { backStack.add(ListsKey) },
                            )
                        }
                    }
                    entry<RelaysKey> { RelaysRoute(onBack = back) }
                    entry<KeyBackupKey> { KeyRoute(onBack = back) }
                    entry<EditProfileKey> { EditProfileRoute(onBack = back) }
                    entry<MutedKey> { MutedRoute(onBack = back, onOpenProfile = openProfile) }
                    entry<FollowsKey>(metadata = notesList) { key ->
                        PublicKey.parse(key.pubkey)?.let {
                            FollowsRoute(
                                key = it,
                                followers = key.followers,
                                onBack = back,
                                onOpenProfile = openProfile
                            )
                        }
                    }
                    entry<BookmarksKey>(metadata = notesList) {
                        BookmarksRoute(
                            onBack = back,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onReply = reply,
                            onQuote = quote,
                        )
                    }
                    entry<SettingsKey> { key ->
                        SettingsRoute(
                            onBack = back,
                            onChangeSigner = { backStack.add(ChangeSignerKey) },
                            onOpenWallet = { backStack.add(WalletKey) },
                            walletUri = key.walletUri,
                        )
                    }
                    entry<WalletKey> { WalletRoute(onBack = back) }
                    entry<ListsKey> { ListsRoute(onBack = back) }
                    entry<GroupsKey> {
                        GroupsRoute(onBack = back, onOpenGroup = { backStack.add(GroupKey(it.relay.value, it.id)) })
                    }
                    entry<GroupKey>(metadata = detail) { key ->
                        GroupChatRoute(
                            relay = key.relay,
                            id = key.id,
                            onBack = back,
                            onOpenProfile = openProfile,
                            onOpenNote = openNote,
                        )
                    }
                    entry<ChangeSignerKey> { OnboardingRoute(changeSigner = true, onBack = back) }
                    entry<ComposeKey> { key ->
                        ComposeRoute(
                            replyTo = key.replyTo,
                            quote = key.quote,
                            quoteAuthor = key.quoteAuthor,
                            sharedText = key.sharedText,
                            sharedMedia = key.sharedMedia,
                            onDone = { message ->
                                back()
                                message?.let(notify)
                            },
                        )
                    }
                },
        )
    }
}

private val SNACKBAR_LIFT = 88.dp
private const val MAX_BADGE = 99
private const val SLIDE_FRACTION = 4

/** Notification taps land on their tab (and conversation); links open on top of where the user is. */
private fun NavBackStack<NavKey>.open(target: LaunchTarget) {
    when (target) {
        LaunchTarget.Messages, is LaunchTarget.Chat -> {
            clear()
            add(MessagesKey)
            if (target is LaunchTarget.Chat) add(ChatKey(target.room))
        }

        LaunchTarget.Notifications -> {
            clear()
            add(NotificationsKey)
        }

        is LaunchTarget.Note -> {
            add(NoteKey(target.id, target.author))
        }

        is LaunchTarget.Profile -> {
            add(UserKey(target.pubkey))
        }

        is LaunchTarget.WalletConnect -> {
            add(SettingsKey(walletUri = target.uri))
        }

        is LaunchTarget.Article -> {
            add(ArticleKey(target.pubkey, target.d))
        }

        is LaunchTarget.Address -> {
            addressKey(target.kind, target.pubkey, target.d)?.let(::add)
        }

        is LaunchTarget.Share -> {
            add(ComposeKey(sharedText = target.text, sharedMedia = target.media))
        }

        // MainActivity hands these to the browser; they never reach here.
        is LaunchTarget.Browser -> {}
    }
}

private fun NavBackStack<NavKey>.pop() {
    if (size > 1) removeAt(lastIndex)
}
