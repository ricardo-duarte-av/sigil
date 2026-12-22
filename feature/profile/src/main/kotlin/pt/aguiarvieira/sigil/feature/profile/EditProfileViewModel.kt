package pt.aguiarvieira.sigil.feature.profile

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.canSign
import pt.aguiarvieira.sigil.core.data.media.Blossom
import pt.aguiarvieira.sigil.core.data.write.ProfileDraft
import pt.aguiarvieira.sigil.core.data.write.ProfileEditor
import pt.aguiarvieira.sigil.core.data.write.ProfileFields
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.NoteInteractionsViewModel
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import javax.inject.Inject

data class EditProfileState(
    val key: PublicKey? = null,
    val loading: Boolean = true,
    /** No relay had a profile: saving creates the first one. */
    val fresh: Boolean = false,
    val canSign: Boolean = true,
    val saving: Boolean = false,
    /** Which image is uploading, if one is. */
    val uploading: ProfileImage? = null,
    /** What the relays had, to tell whether anything changed. */
    val original: ProfileFields = ProfileFields(),
)

enum class ProfileImage { Picture, Banner }

/** What saving came to: null means published, then the editor closes. */
sealed interface EditProfileResult {
    data object Saved : EditProfileResult

    data class NotSaved(
        val message: WriteMessage,
    ) : EditProfileResult

    data class UploadFailed(
        val reason: String,
    ) : EditProfileResult
}

/** The account's kind-0 profile, loaded fresh from the relays and edited field by field. */
@HiltViewModel
class EditProfileViewModel
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val editor: ProfileEditor,
        private val blossom: Blossom,
    ) : ViewModel() {
        val displayName = TextFieldState()
        val name = TextFieldState()
        val about = TextFieldState()
        val picture = TextFieldState()
        val banner = TextFieldState()
        val website = TextFieldState()
        val nip05 = TextFieldState()
        val lud16 = TextFieldState()

        private val _state = MutableStateFlow(EditProfileState())
        val state: StateFlow<EditProfileState> = _state.asStateFlow()

        private val _results = MutableSharedFlow<EditProfileResult>(extraBufferCapacity = 1)
        val results: SharedFlow<EditProfileResult> = _results.asSharedFlow()

        private var draft: ProfileDraft? = null

        init {
            viewModelScope.launch {
                val account = accounts.account.first()
                _state.update { it.copy(key = account?.key, canSign = account?.canSign ?: false) }
                val loaded =
                    try {
                        editor.load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") _: Exception,
                    ) {
                        null
                    }
                draft = loaded
                loaded?.fields?.let(::fill)
                _state.update {
                    it.copy(
                        loading = false,
                        fresh = loaded?.found != true,
                        original = loaded?.fields ?: ProfileFields()
                    )
                }
            }
        }

        /** The fields as typed. */
        fun fields(): ProfileFields =
            ProfileFields(
                displayName = displayName.text.toString(),
                name = name.text.toString(),
                about = about.text.toString(),
                picture = picture.text.toString(),
                banner = banner.text.toString(),
                website = website.text.toString(),
                nip05 = nip05.text.toString(),
                lud16 = lud16.text.toString(),
            )

        /** Uploads the picked image to Blossom and puts its URL in the [image] field. */
        fun upload(
            image: ProfileImage,
            uri: Uri,
        ) {
            if (_state.value.uploading != null) return
            _state.update { it.copy(uploading = image) }
            viewModelScope.launch {
                try {
                    val url = blossom.upload(uri).url
                    (if (image == ProfileImage.Picture) picture else banner).setTextAndPlaceCursorAtEnd(url)
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    _results.emit(EditProfileResult.UploadFailed(e.message ?: e::class.simpleName.orEmpty()))
                } finally {
                    _state.update { it.copy(uploading = null) }
                }
            }
        }

        fun save() {
            if (_state.value.saving || _state.value.loading || _state.value.uploading != null) return
            val base = draft
            val fields = fields()
            _state.update { it.copy(saving = true) }
            viewModelScope.launch {
                val problem =
                    NoteInteractionsViewModel.writeAndReport(null) { editor.save(base, fields) }
                _state.update { it.copy(saving = false) }
                // Queued still counts: the publisher retries it, and the edit isn't lost.
                _results.emit(
                    if (problem == null || problem == WriteMessage.Queued) {
                        EditProfileResult.Saved
                    } else {
                        EditProfileResult.NotSaved(problem)
                    },
                )
            }
        }

        private fun fill(fields: ProfileFields) {
            displayName.setTextAndPlaceCursorAtEnd(fields.displayName)
            name.setTextAndPlaceCursorAtEnd(fields.name)
            about.setTextAndPlaceCursorAtEnd(fields.about)
            picture.setTextAndPlaceCursorAtEnd(fields.picture)
            banner.setTextAndPlaceCursorAtEnd(fields.banner)
            website.setTextAndPlaceCursorAtEnd(fields.website)
            nip05.setTextAndPlaceCursorAtEnd(fields.nip05)
            lud16.setTextAndPlaceCursorAtEnd(fields.lud16)
        }
    }
