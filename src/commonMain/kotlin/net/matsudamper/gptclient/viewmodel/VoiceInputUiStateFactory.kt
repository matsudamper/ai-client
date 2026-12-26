package net.matsudamper.gptclient.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.matsudamper.gptclient.datastore.VoiceRecognitionMethod
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.ui.VoiceInputUiState
import net.matsudamper.gptclient.viewmodel.VoiceInputViewModel.Phase
import net.matsudamper.gptclient.viewmodel.VoiceInputViewModel.ViewModelState

internal class VoiceInputUiStateFactory(
    private val textFieldState: TextFieldState,
    private val listener: VoiceInputUiState.Listener,
    private val onSelectMethod: (VoiceRecognitionMethod) -> Unit,
    private val onSelectModel: (ChatGptModel.Remote.Gemini) -> Unit,
    private val onChangeBillingKey: (selectionKey: String, enabled: Boolean) -> Unit,
    private val onOpenRecord: (VoiceInput) -> Unit,
    private val onDeleteRecord: (VoiceInput) -> Unit,
) {
    private val createdAtFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").withZone(ZoneId.systemDefault())

    fun create(state: ViewModelState): VoiceInputUiState {
        val idle = state.phase == Phase.Idle
        val current = state.current
        val displayedTextBlank = when (state.phase) {
            Phase.Idle, Phase.Starting -> state.editableTextBlank
            Phase.Recording, Phase.Recognizing, Phase.Correcting -> state.confirmedText.isBlank()
        }
        return VoiceInputUiState(
            recognitionMethods = VoiceRecognitionMethod.entries.map { method ->
                VoiceInputUiState.RecognitionMethod(
                    label = method.getLabel(),
                    selected = method == state.method,
                    enabled = idle,
                    onClick = { onSelectMethod(method) },
                )
            },
            transcript = createTranscript(state),
            status = createStatus(state),
            errorMessage = state.errorMessage,
            recordButton = when (state.phase) {
                Phase.Idle -> VoiceInputUiState.RecordButton.Start(enabled = true)
                Phase.Recording -> VoiceInputUiState.RecordButton.Stop(enabled = !state.stopRequested)
                Phase.Starting, Phase.Recognizing, Phase.Correcting -> VoiceInputUiState.RecordButton.Start(enabled = false)
            },
            audioPlayer = createAudioPlayer(state),
            recognizeAgainButtonVisible = idle &&
                current != null &&
                current.audioDurationMillis > 0 &&
                (!current.recognitionCompleted || state.editableTextBlank),
            copyButtonEnabled = !displayedTextBlank,
            undoButtonEnabled = idle && current?.textBeforeCorrection != null,
            correctButtonEnabled = idle && current != null && current.audioDurationMillis > 0 && !state.editableTextBlank,
            correctionModelSelector = ModelSelectorStateFactory.create(
                selectedModel = state.correctionModel,
                activeLocalModelKeys = setOf(),
                localModelDefs = listOf(),
                geminiBillingKeyOverrideSelectionKeys = state.billingKeySelectionKeys,
                onSelectModel = { model -> if (model is ChatGptModel.Remote.Gemini) onSelectModel(model) },
                onChangeGeminiBillingKey = onChangeBillingKey,
                requiresImage = false,
                requiresAudio = true,
            ),
            history = state.records.map { record ->
                VoiceInputUiState.HistoryItem(
                    text = record.text.replace("\n", " ").ifBlank { "(認識結果なし)" },
                    createdAtText = createdAtFormatter.format(record.createdAt),
                    selected = record.id == current?.id,
                    openEnabled = idle,
                    deleteButtonEnabled = idle || record.id != current?.id,
                    listener = object : VoiceInputUiState.HistoryItem.Listener {
                        override fun onClick() = onOpenRecord(record)
                        override fun onClickDelete() = onDeleteRecord(record)
                    },
                )
            },
            listener = listener,
        )
    }

    private fun createTranscript(state: ViewModelState): VoiceInputUiState.Transcript {
        return when (state.phase) {
            Phase.Idle, Phase.Starting -> {
                if (state.current == null) {
                    VoiceInputUiState.Transcript.Empty
                } else {
                    VoiceInputUiState.Transcript.Editable(textFieldState)
                }
            }

            Phase.Recording, Phase.Recognizing, Phase.Correcting -> VoiceInputUiState.Transcript.Recognizing(
                confirmedText = state.confirmedText,
                unconfirmedText = state.interimText,
            )
        }
    }

    private fun createStatus(state: ViewModelState): VoiceInputUiState.Status? {
        return when (state.phase) {
            Phase.Idle -> null
            Phase.Starting -> VoiceInputUiState.Status(text = "録音を準備中...", progressVisible = true)
            Phase.Recording -> VoiceInputUiState.Status(
                text = "録音中 ${formatTime(state.current?.audioDurationMillis ?: 0)}",
                progressVisible = false,
            )

            Phase.Recognizing -> VoiceInputUiState.Status(text = "音声を認識中...", progressVisible = true)
            Phase.Correcting -> VoiceInputUiState.Status(text = "文章を修正中...", progressVisible = true)
        }
    }

    private fun createAudioPlayer(state: ViewModelState): VoiceInputUiState.AudioPlayer {
        val durationMillis = state.current?.audioDurationMillis ?: 0
        return VoiceInputUiState.AudioPlayer(
            enabled = durationMillis > 0 && state.phase != Phase.Recording && state.phase != Phase.Starting,
            playing = state.playing,
            progress = if (durationMillis > 0) state.playbackPositionMillis.toFloat() / durationMillis else 0f,
            timeText = "${formatTime(state.playbackPositionMillis)} / ${formatTime(durationMillis)}",
        )
    }

    private fun VoiceRecognitionMethod.getLabel(): String = when (this) {
        VoiceRecognitionMethod.REALTIME -> "リアルタイム認識"
        VoiceRecognitionMethod.BATCH -> "一括認識"
    }

    private fun formatTime(millis: Long): String {
        val totalSeconds = millis / 1000
        return "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
    }
}
