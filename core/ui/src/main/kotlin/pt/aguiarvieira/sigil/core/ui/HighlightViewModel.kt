package pt.aguiarvieira.sigil.core.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.write.HighlightSource
import pt.aguiarvieira.sigil.core.data.write.Highlights
import javax.inject.Inject

/** Publishes a highlight for [HighlightSheet]. */
@HiltViewModel
class HighlightViewModel
    @Inject
    constructor(
        private val highlights: Highlights,
    ) : ViewModel() {
        private val _status = MutableStateFlow<ReportStatus>(ReportStatus.Idle)

        /** Idle, sending, or done (with what went wrong, if anything): the same steps as a report. */
        val status: StateFlow<ReportStatus> = _status.asStateFlow()

        fun publish(
            passage: String,
            comment: String,
            source: HighlightSource,
        ) {
            if (passage.isBlank()) return
            _status.value = ReportStatus.Sending
            viewModelScope.launch {
                _status.value =
                    ReportStatus.Done(
                        NoteInteractionsViewModel.writeAndReport(null) { highlights.publish(passage, comment, source) }
                    )
            }
        }
    }
