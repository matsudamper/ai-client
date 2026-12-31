package net.matsudamper.gptclient.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.matsudamper.gptclient.datastore.VoiceAudioCompression
import net.matsudamper.gptclient.datastore.VoiceRecognitionMethod
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.ui.VoiceInputUiState
import net.matsudamper.gptclient.usecase.TranscriptJoiner
import net.matsudamper.gptclient.viewmodel.VoiceInputViewModel.Phase
import net.matsudamper.gptclient.viewmodel.VoiceInputViewModel.ViewModelState

internal class VoiceInputUiStateFactory(
    private val textFieldState: TextFieldState,
    private val listener: VoiceInputUiState.Listener,
    private val shareTextSupported: Boolean,
    private val onSelectMethod: (VoiceRecognitionMethod) -> Unit,
    private val onSelectAudioCompression: (VoiceAudioCompression) -> Unit,
    private val onSelectModel: (ChatGptModel.Remote.Gemini) -> Unit,
    private val onChangeBillingKey: (selectionKey: String, enabled: Boolean) -> Unit,
    private val onOpenRecord: (VoiceInput) -> Unit,
    private val onDeleteRecord: (VoiceInput) -> Unit,
) {
    private val createdAtFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").withZone(ZoneId.systemDefault())

    fun create(state: ViewModelState): VoiceInputUiState {
        val idle = state.phase == Phase.Idle
        val current = state.current
        val hasUnlockedText = current != null && current.lock.unlockedText.textInside.isNotBlank()
        val displayedTextBlank = when (state.phase) {
            Phase.Idle, Phase.Starting, Phase.Deleting -> state.editableTextBlank
            Phase.Recording, Phase.Finalizing, Phase.Recognizing, Phase.Correcting -> state.processingText.isBlank()
        }
        return VoiceInputUiState(
            recognitionMethods = VoiceRecognitionMethod.entries.map { method ->
                VoiceInputUiState.RecognitionMethod(
                    label = method.getLabel(),
                    selected = method == state.method,
                    onClick = { onSelectMethod(method) },
                )
            },
            recognitionMethodMenuEnabled = idle,
            transcript = createTranscript(state),
            status = createStatus(state),
            errorMessage = state.errorMessage,
            recordButton = when (state.phase) {
                Phase.Idle -> VoiceInputUiState.RecordButton.Start(text = state.method.getLabel(), enabled = true)
                Phase.Recording -> VoiceInputUiState.RecordButton.Stop(text = "停止", enabled = !state.stopRequested)
                Phase.Starting, Phase.Finalizing, Phase.Recognizing, Phase.Correcting, Phase.Deleting -> VoiceInputUiState.RecordButton.Start(text = state.method.getLabel(), enabled = false)
            },
            audioCompressions = VoiceAudioCompression.entries.map { compression ->
                VoiceInputUiState.AudioCompression(
                    label = compression.getLabel(),
                    description = compression.getDescription(),
                    selected = compression == state.audioCompression,
                    onClick = { onSelectAudioCompression(compression) },
                )
            },
            audioCompressionLabel = state.audioCompression.getLabel(),
            newButtonEnabled = idle && current != null,
            shareButtonVisible = shareTextSupported,
            shareButtonEnabled = !displayedTextBlank,
            copyButtonEnabled = !displayedTextBlank,
            revertButton = when {
                !idle -> null
                current?.textBeforeCorrection != null -> VoiceInputUiState.RevertButton.UndoCorrection
                state.lastInput != null -> VoiceInputUiState.RevertButton.DeleteLastInput
                state.lockBeforeLast != null -> VoiceInputUiState.RevertButton.UndoLock
                else -> null
            },
            lockButtonEnabled = idle && hasUnlockedText,
            correctButtonEnabled = idle && hasUnlockedText && current.audioPcmByteCount > current.lock.pcmByteCount,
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
                    text = (record.summary ?: record.text).replace("\n", " ").ifBlank { "(空白)" },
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
            usage = CreateUsageUiStateUseCase().create(
                usages = state.usages.filter { it.voiceInputId == current?.id },
            ),
            listener = listener,
        )
    }

    private fun createTranscript(state: ViewModelState): VoiceInputUiState.Transcript {
        return when (state.phase) {
            Phase.Idle, Phase.Starting, Phase.Deleting -> {
                VoiceInputUiState.Transcript.Editable(
                    textFieldState = textFieldState,
                    readOnly = state.phase != Phase.Idle,
                    lockedRanges = state.current?.lock?.unlockedText?.let { unlockedText ->
                        listOf(
                            TextRange(start = 0, end = unlockedText.start),
                            TextRange(start = unlockedText.end, end = unlockedText.text.length),
                        )
                    }.orEmpty(),
                    highlightRange = state.lastInput?.addedText
                        ?.takeIf { state.current?.textBeforeCorrection == null }
                        ?.let { addedText -> TextRange(start = addedText.start, end = addedText.end) },
                )
            }

            Phase.Recording, Phase.Finalizing, Phase.Recognizing, Phase.Correcting -> VoiceInputUiState.Transcript.Recognizing(
                lockedEndIndex = state.current?.lock?.unlockedText?.start ?: 0,
                confirmedText = state.confirmedText,
                unconfirmedText = TranscriptJoiner.join(preceding = state.confirmedText, following = state.interimText)
                    .removePrefix(state.confirmedText),
                lockedFollowingText = state.followingText,
            )
        }
    }

    private fun createStatus(state: ViewModelState): VoiceInputUiState.Status? {
        return when (state.phase) {
            Phase.Idle, Phase.Finalizing -> null
            Phase.Starting -> VoiceInputUiState.Status(text = "録音を準備中...", progressVisible = true, cancelButtonVisible = false)
            Phase.Recording -> VoiceInputUiState.Status(
                text = "録音中 ${formatTime(state.recordingDurationMillis)}",
                progressVisible = false,
                cancelButtonVisible = false,
            )

            Phase.Recognizing -> VoiceInputUiState.Status(text = "音声を認識中...", progressVisible = true, cancelButtonVisible = true)
            Phase.Correcting -> VoiceInputUiState.Status(text = "文章を修正中...", progressVisible = true, cancelButtonVisible = true)
            Phase.Deleting -> VoiceInputUiState.Status(text = "取消中...", progressVisible = true, cancelButtonVisible = false)
        }
    }

    private fun VoiceRecognitionMethod.getLabel(): String = when (this) {
        VoiceRecognitionMethod.REALTIME -> "リアルタイム"
        VoiceRecognitionMethod.BATCH -> "一括"
    }

    private fun VoiceAudioCompression.getLabel(): String = when (this) {
        VoiceAudioCompression.OPUS -> "Opus"
        VoiceAudioCompression.FLAC -> "FLAC"
        VoiceAudioCompression.NONE -> "圧縮しない"
    }

    private fun VoiceAudioCompression.getDescription(): String = when (this) {
        VoiceAudioCompression.OPUS -> "容量は約10分の1。音質は少し下がる"
        VoiceAudioCompression.FLAC -> "容量は約3分の2。音質は変わらない"
        VoiceAudioCompression.NONE -> "録音したままの容量と音質"
    }

    private fun formatTime(millis: Long): String {
        val totalSeconds = millis / 1000
        return "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
    }
}
