package pt.aguiarvieira.sigil.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.background.BackgroundRun
import pt.aguiarvieira.sigil.core.data.background.BackgroundSchedule
import pt.aguiarvieira.sigil.core.data.background.BackgroundStatus
import pt.aguiarvieira.sigil.core.data.notifications.Notification
import pt.aguiarvieira.sigil.core.data.notifications.NotificationKind
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import javax.inject.Inject

/**
 * One row: a reply on its own, or every reaction (or repost) to one note gathered together,
 * shown where the newest of them falls.
 */
data class NotificationGroup(
    val key: String,
    val kind: NotificationKind,
    /** Newest first. */
    val items: List<Notification>,
    /** Newer than the user's previous visit. */
    val new: Boolean,
) {
    val latest: Notification get() = items.first()
}

data class NotificationsState(
    val groups: List<NotificationGroup> = emptyList(),
    val refreshing: Boolean = false,
    val loading: Boolean = true,
    /** The last background check, to show the job is alive (null until it first runs). */
    val background: BackgroundRun? = null,
    val schedule: BackgroundSchedule? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotificationsViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        private val notifications: Notifications,
        background: BackgroundStatus,
    ) : ViewModel() {
        private val account = accounts.account.map { it?.key }.distinctUntilChanged()
        private val status = MutableStateFlow(NotificationsState())

        /** When the user last looked, captured on arrival so this visit can still highlight what's new. */
        private val seenBefore = MutableStateFlow<Long?>(null)

        private val groups =
            account.flatMapLatest { key ->
                if (key == null) flowOf(emptyList()) else notifications.feed(key, LIMIT)
            }

        val state: StateFlow<NotificationsState> =
            combine(groups, status, seenBefore, background.last, background.schedule) { list, status, seen, run, plan ->
                status.copy(groups = group(list, seen ?: Long.MAX_VALUE), background = run, schedule = plan)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NotificationsState())

        init {
            viewModelScope.launch {
                val key = account.filterNotNull().first()
                seenBefore.value = notifications.seenAt(key)
                // Whatever arrives while the screen is open counts as seen.
                groups.collect { notifications.markSeen(key) }
            }
            refresh()
        }

        fun refresh() {
            if (status.value.refreshing) return
            status.update { it.copy(refreshing = true) }
            viewModelScope.launch {
                try {
                    account.first()?.let { notifications.sync(it) }
                } finally {
                    status.update { it.copy(refreshing = false, loading = false) }
                }
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
            const val LIMIT = 300

            fun group(
                list: List<Notification>,
                seen: Long,
            ): List<NotificationGroup> {
                val groups = LinkedHashMap<String, MutableList<Notification>>()
                for (item in list) {
                    val key = if (item.kind == NotificationKind.Reply) item.id else "${item.kind}:${item.noteId}"
                    groups.getOrPut(key) { mutableListOf() } += item
                }
                return groups.map { (key, items) ->
                    NotificationGroup(key, items.first().kind, items, new = items.first().createdAt > seen)
                }
            }
        }
    }
