package pt.aguiarvieira.sigil.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.nostr.PublicKey

data class ProfileState(
    val key: PublicKey,
    val profile: Profile? = null,
    val notes: List<Note> = emptyList(),
    val following: Int = 0,
    val isOwn: Boolean = false,
    val readOnly: Boolean = false,
    val loading: Boolean = true,
)

@HiltViewModel(assistedFactory = ProfileViewModel.Factory::class)
class ProfileViewModel
    @AssistedInject
    constructor(
        @Assisted keyHex: String,
        repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val accounts: AccountStore,
    ) : ViewModel() {
        private val key = requireNotNull(PublicKey.parse(keyHex)) { "Not a public key: $keyHex" }
        private val loading = MutableStateFlow(true)

        val state: StateFlow<ProfileState> =
            combine(
                repository.profile(key),
                repository.notesBy(key, NOTES_LIMIT),
                repository.follows(key),
                accounts.account,
                loading,
            ) { profile, notes, follows, account, loading ->
                ProfileState(
                    key = key,
                    profile = profile,
                    notes = notes,
                    following = follows.size,
                    isOwn = account?.key == key,
                    readOnly = account?.key == key && account.signer == Signer.ReadOnly,
                    loading = loading,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ProfileState(key))

        init {
            viewModelScope.launch {
                try {
                    refresh.syncProfile(key)
                } finally {
                    loading.value = false
                }
            }
        }

        fun signOut() {
            viewModelScope.launch { accounts.signOut() }
        }

        @AssistedFactory
        interface Factory {
            fun create(keyHex: String): ProfileViewModel
        }

        private companion object {
            const val NOTES_LIMIT = 100
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
