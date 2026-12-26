package net.matsudamper.gptclient.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.matsudamper.gptclient.MicrophonePermissionRequest
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiBatchTranscriber
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiLiveTranscriber
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiTranscriptCorrector
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiVoiceException
import net.matsudamper.gptclient.datastore.ProjectModelPreference
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.datastore.VoiceRecognitionMethod
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.room.entity.VoiceInputId
import net.matsudamper.gptclient.ui.VoiceInputUiState
import net.matsudamper.gptclient.usecase.TranscriptJoiner
import net.matsudamper.gptclient.util.EventSender
import net.matsudamper.gptclient.util.Log
import net.matsudamper.gptclient.util.toDetailMessage
import net.matsudamper.gptclient.voice.VoiceAudioFormat
import net.matsudamper.gptclient.voice.VoiceAudioPlayer
import net.matsudamper.gptclient.voice.VoiceAudioRecorder
import net.matsudamper.gptclient.voice.VoiceAudioStorage
import net.matsudamper.gptclient.voice.WavFileWriter

class VoiceInputViewModel(
    private val voiceInputDao: VoiceInputDao,
    private val settingDataStore: SettingDataStore,
    private val audioStorage: VoiceAudioStorage,
    private val audioRecorder: VoiceAudioRecorder,
    private val audioPlayer: VoiceAudioPlayer,
) : ViewModel() {
    private val eventSender = EventSender<Event>()
    val eventHandler = eventSender.asHandler()

    interface Event {
        fun providePlatformRequest(): PlatformRequest
        fun provideMicrophonePermissionRequest(): MicrophonePermissionRequest
    }

    private val textFieldState = TextFieldState()
    private val pendingSaves = Channel<TextSnapshot>(Channel.UNLIMITED)
    private val viewModelStateFlow = MutableStateFlow(ViewModelState())
    private var captureJob: Job? = null
    private var playbackJob: Job? = null

    private val listener = object : VoiceInputUiState.Listener {
        override fun onClickRecord() {
            when (viewModelStateFlow.value.phase) {
                Phase.Idle -> startRecording()
                Phase.Recording -> stopRecording()
                Phase.Starting,
                Phase.Recognizing,
                Phase.Correcting,
                -> Unit
            }
        }

        override fun onClickRecognizeAgain() {
            recognizeAgain()
        }

        override fun onClickCorrect() {
            correct()
        }

        override fun onClickUndo() {
            undoCorrection()
        }

        override fun onClickCopy() {
            val text = getDisplayedText()
            viewModelScope.launch {
                eventSender.send { event ->
                    event.providePlatformRequest().apply {
                        copyToClipboard(text)
                        showToast("コピーしました")
                    }
                }
            }
        }

        override fun onClickPlay() {
            if (viewModelStateFlow.value.playing) {
                pausePlayback()
            } else {
                startPlayback()
            }
        }

        override fun onSeek(fraction: Float) {
            seekPlayback(fraction)
        }
    }

    private val uiStateFactory = VoiceInputUiStateFactory(
        textFieldState = textFieldState,
        listener = listener,
        onSelectMethod = { method -> selectMethod(method) },
        onSelectModel = { model ->
            viewModelStateFlow.update { it.copy(correctionModel = model) }
            saveCorrectionModelPreference()
        },
        onChangeBillingKey = { selectionKey, enabled ->
            viewModelStateFlow.update { state ->
                val keys = state.billingKeySelectionKeys
                state.copy(billingKeySelectionKeys = if (enabled) keys + selectionKey else keys - selectionKey)
            }
            saveCorrectionModelPreference()
        },
        onOpenRecord = { record -> openRecord(record) },
        onDeleteRecord = { record -> deleteRecord(record) },
    )

    private val _uiStateFlow = MutableStateFlow(uiStateFactory.create(viewModelStateFlow.value))
    val uiStateFlow: StateFlow<VoiceInputUiState> = _uiStateFlow

    init {
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { state -> _uiStateFlow.value = uiStateFactory.create(state) }
        }
        viewModelScope.launch {
            voiceInputDao.getAll().collectLatest { records ->
                viewModelStateFlow.update { it.copy(records = records) }
            }
        }
        viewModelScope.launch {
            for (snapshot in pendingSaves) {
                voiceInputDao.updateText(
                    id = snapshot.id.value,
                    text = snapshot.text,
                    textBeforeCorrection = snapshot.textBeforeCorrection,
                    recognitionCompleted = snapshot.recognitionCompleted,
                )
            }
        }
        viewModelScope.launch {
            snapshotFlow { textFieldState.text.toString() }.collect { text ->
                viewModelStateFlow.update { it.copy(editableTextBlank = text.isBlank()) }
                saveCurrentText()
            }
        }
        viewModelScope.launch {
            val method = settingDataStore.getVoiceRecognitionMethod()
            viewModelStateFlow.update { it.copy(method = method) }
        }
        viewModelScope.launch {
            val preference = settingDataStore.getProjectModelPreference(CORRECTION_MODEL_PREFERENCE_KEY) ?: return@launch
            val model = ChatGptModel.findByModelKey(preference.modelKey) as? ChatGptModel.Remote.Gemini ?: return@launch
            viewModelStateFlow.update { state ->
                state.copy(
                    correctionModel = model,
                    billingKeySelectionKeys = if (preference.geminiBillingKeyEnabled) setOf(model.selectionKey) else setOf(),
                )
            }
        }
    }

    private fun selectMethod(method: VoiceRecognitionMethod) {
        viewModelStateFlow.update { it.copy(method = method) }
        viewModelScope.launch { settingDataStore.setVoiceRecognitionMethod(method) }
    }

    private fun saveCorrectionModelPreference() {
        val state = viewModelStateFlow.value
        val preference = ProjectModelPreference(
            modelKey = state.correctionModel.modelKey,
            geminiBillingKeyEnabled = state.correctionModel.selectionKey in state.billingKeySelectionKeys,
        )
        viewModelScope.launch {
            settingDataStore.setProjectModelPreference(CORRECTION_MODEL_PREFERENCE_KEY, preference)
        }
    }

    private fun startRecording() {
        saveCurrentText()
        pausePlayback()
        viewModelStateFlow.update { it.copy(phase = Phase.Starting, errorMessage = null) }
        viewModelScope.launch {
            val apiKey = getRecognitionApiKeyOrNull()
            if (apiKey == null) {
                finishWithError(GEMINI_API_KEY_MISSING_MESSAGE)
                return@launch
            }
            // 許可ダイアログの表示中に画面が再生成されても待ち続けられるよう、結果は画面側のコルーチンの外で待つ
            val permissionRequest = eventSender.send { event -> event.provideMicrophonePermissionRequest() }
            val permissionGranted = permissionRequest.request()
            if (!permissionGranted) {
                finishWithError("マイクの使用が許可されていません。端末の設定から許可してください")
                return@launch
            }
            record(apiKey = apiKey, method = viewModelStateFlow.value.method)
        }
    }

    private suspend fun record(apiKey: String, method: VoiceRecognitionMethod) {
        val audioFileName = audioStorage.createFileName()
        val id = voiceInputDao.insert(
            VoiceInput(
                audioFileName = audioFileName,
                text = "",
                textBeforeCorrection = null,
                recognitionCompleted = false,
                createdAt = Instant.now(),
            ),
        ).let(::VoiceInputId)
        viewModelStateFlow.update {
            it.copy(
                current = CurrentRecord(
                    id = id,
                    audioFileName = audioFileName,
                    audioDurationMillis = 0,
                    textBeforeCorrection = null,
                    recognitionCompleted = false,
                ),
                confirmedText = "",
                interimText = "",
                playbackPositionMillis = 0,
                stopRequested = false,
                phase = Phase.Recording,
            )
        }

        val liveAudio = Channel<ByteArray>(Channel.UNLIMITED)
        val liveJob = when (method) {
            VoiceRecognitionMethod.REALTIME -> viewModelScope.launch { recognizeRealtime(apiKey = apiKey, audio = liveAudio) }
            VoiceRecognitionMethod.BATCH -> {
                liveAudio.close()
                null
            }
        }
        val capture = viewModelScope.launch { capture(audioFileName = audioFileName, liveAudio = liveAudio) }
        captureJob = capture
        capture.join()
        liveAudio.close()

        if (requireCurrent().audioDurationMillis == 0L) {
            liveJob?.cancelAndJoin()
            discardCurrentRecord(id = id, audioFileName = audioFileName)
            return
        }

        viewModelStateFlow.update { it.copy(phase = Phase.Recognizing) }
        when (method) {
            VoiceRecognitionMethod.REALTIME -> liveJob?.join()
            VoiceRecognitionMethod.BATCH -> recognizeBatch(apiKey = apiKey)
        }
        finishRecognition()
    }

    private suspend fun capture(audioFileName: String, liveAudio: Channel<ByteArray>) {
        try {
            withContext(Dispatchers.IO) {
                WavFileWriter(audioStorage.resolve(audioFileName)).use { writer ->
                    audioRecorder.record()
                        .takeWhile { !viewModelStateFlow.value.stopRequested }
                        .collect { pcm ->
                            writer.write(pcm)
                            liveAudio.trySend(pcm)
                            val durationMillis = VoiceAudioFormat.bytesToMillis(writer.pcmByteCount)
                            viewModelStateFlow.update { state ->
                                state.copy(current = state.current?.copy(audioDurationMillis = durationMillis))
                            }
                        }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showError(prefix = "録音に失敗しました", throwable = e)
        }
    }

    private fun stopRecording() {
        viewModelStateFlow.update { it.copy(stopRequested = true) }
        val capture = captureJob ?: return
        viewModelScope.launch {
            withTimeoutOrNull(CAPTURE_STOP_TIMEOUT_MILLIS) { capture.join() } ?: capture.cancelAndJoin()
        }
    }

    private suspend fun recognizeRealtime(apiKey: String, audio: ReceiveChannel<ByteArray>) {
        try {
            GeminiLiveTranscriber(
                apiKey = apiKey,
                endpoint = GeminiLiveTranscriber.DEFAULT_ENDPOINT,
            ).transcribe(audio).collect { event ->
                when (event) {
                    is GeminiLiveTranscriber.Event.Interim -> {
                        viewModelStateFlow.update { it.copy(interimText = event.text) }
                    }

                    is GeminiLiveTranscriber.Event.Final -> {
                        viewModelStateFlow.update { state ->
                            state.copy(
                                confirmedText = TranscriptJoiner.join(preceding = state.confirmedText, following = event.text),
                                interimText = "",
                            )
                        }
                        saveCurrentText()
                    }
                }
            }
            updateCurrent { it.copy(recognitionCompleted = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            viewModelStateFlow.update { state ->
                state.copy(
                    confirmedText = TranscriptJoiner.join(preceding = state.confirmedText, following = state.interimText),
                    interimText = "",
                )
            }
            showError(prefix = "リアルタイム認識が止まりました。録音は保存され、停止後に音声から認識し直せます", throwable = e)
        } finally {
            audio.cancel()
        }
    }

    private suspend fun recognizeBatch(apiKey: String) {
        try {
            val text = GeminiBatchTranscriber(apiKey = apiKey)
                .transcribe(audioStorage.resolve(requireCurrent().audioFileName))
            viewModelStateFlow.update { it.copy(confirmedText = text) }
            updateCurrent { it.copy(recognitionCompleted = true, textBeforeCorrection = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showError(prefix = "音声認識に失敗しました。録音は保存されています", throwable = e)
        }
    }

    private fun recognizeAgain() {
        if (viewModelStateFlow.value.phase != Phase.Idle) return
        pausePlayback()
        beginProcessing(Phase.Recognizing)
        viewModelScope.launch {
            val apiKey = getRecognitionApiKeyOrNull()
            if (apiKey == null) {
                finishWithError(GEMINI_API_KEY_MISSING_MESSAGE)
                return@launch
            }
            recognizeBatch(apiKey = apiKey)
            finishRecognition()
        }
    }

    private fun correct() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        if (state.phase != Phase.Idle) return
        val originalText = textFieldState.text.toString()
        val model = state.correctionModel
        beginProcessing(Phase.Correcting)
        viewModelScope.launch {
            val useBillingKey = model.requireBillingKey || model.selectionKey in state.billingKeySelectionKeys
            val apiKey = if (useBillingKey) settingDataStore.getGeminiBillingKey() else settingDataStore.getGeminiSecretKey()
            if (apiKey.isBlank()) {
                finishWithError(if (useBillingKey) "Gemini Billing Key が未設定です" else GEMINI_API_KEY_MISSING_MESSAGE)
                return@launch
            }
            try {
                val correctedText = GeminiTranscriptCorrector(apiKey = apiKey, model = model).correct(
                    audioFile = audioStorage.resolve(current.audioFileName),
                    transcript = originalText,
                )
                viewModelStateFlow.update { it.copy(confirmedText = correctedText) }
                updateCurrent { it.copy(textBeforeCorrection = originalText) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError(prefix = "文章の修正に失敗しました", throwable = e)
            }
            finishRecognition()
        }
    }

    private fun undoCorrection() {
        val state = viewModelStateFlow.value
        val textBeforeCorrection = state.current?.textBeforeCorrection ?: return
        if (state.phase != Phase.Idle) return
        updateCurrent { it.copy(textBeforeCorrection = null) }
        textFieldState.setTextAndPlaceCursorAtEnd(textBeforeCorrection)
        saveCurrentText()
    }

    private fun openRecord(record: VoiceInput) {
        val state = viewModelStateFlow.value
        if (state.phase != Phase.Idle || state.current?.id == record.id) return
        saveCurrentText()
        pausePlayback()
        viewModelStateFlow.update {
            it.copy(
                current = CurrentRecord(
                    id = record.id,
                    audioFileName = record.audioFileName,
                    audioDurationMillis = audioStorage.getDurationMillis(record.audioFileName),
                    textBeforeCorrection = record.textBeforeCorrection,
                    recognitionCompleted = record.recognitionCompleted,
                ),
                playbackPositionMillis = 0,
                errorMessage = null,
            )
        }
        textFieldState.setTextAndPlaceCursorAtEnd(record.text)
    }

    private fun deleteRecord(record: VoiceInput) {
        val state = viewModelStateFlow.value
        val isCurrent = state.current?.id == record.id
        if (isCurrent && state.phase != Phase.Idle) return
        if (isCurrent) {
            pausePlayback()
            closeCurrentRecord()
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { audioStorage.delete(record.audioFileName) }
            voiceInputDao.delete(record.id.value)
        }
    }

    private suspend fun discardCurrentRecord(id: VoiceInputId, audioFileName: String) {
        closeCurrentRecord()
        withContext(Dispatchers.IO) { audioStorage.delete(audioFileName) }
        voiceInputDao.delete(id.value)
        viewModelStateFlow.update { it.copy(phase = Phase.Idle) }
    }

    private fun closeCurrentRecord() {
        viewModelStateFlow.update { it.copy(current = null, playbackPositionMillis = 0) }
        textFieldState.setTextAndPlaceCursorAtEnd("")
    }

    private fun beginProcessing(phase: Phase) {
        viewModelStateFlow.update {
            it.copy(
                phase = phase,
                confirmedText = textFieldState.text.toString(),
                interimText = "",
                errorMessage = null,
            )
        }
    }

    private fun finishRecognition() {
        textFieldState.setTextAndPlaceCursorAtEnd(viewModelStateFlow.value.confirmedText)
        viewModelStateFlow.update { it.copy(phase = Phase.Idle) }
        saveCurrentText()
    }

    private fun finishWithError(message: String) {
        viewModelStateFlow.update { it.copy(phase = Phase.Idle, errorMessage = message) }
    }

    private fun showError(prefix: String, throwable: Throwable) {
        Log.e("VoiceInputViewModel", throwable.stackTraceToString())
        val detail = if (throwable is GeminiVoiceException) throwable.message.orEmpty() else throwable.toDetailMessage()
        viewModelStateFlow.update { it.copy(errorMessage = "$prefix\n$detail") }
    }

    private fun startPlayback() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        if (current.audioDurationMillis == 0L || state.phase == Phase.Recording) return
        playbackJob?.cancel()
        viewModelStateFlow.update { it.copy(playing = true) }
        playbackJob = viewModelScope.launch {
            try {
                audioPlayer.play(
                    file = audioStorage.resolve(current.audioFileName),
                    startPositionMillis = state.playbackPositionMillis,
                ).collect { position ->
                    viewModelStateFlow.update {
                        it.copy(playbackPositionMillis = position.coerceAtMost(current.audioDurationMillis))
                    }
                }
                viewModelStateFlow.update { it.copy(playing = false, playbackPositionMillis = 0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                viewModelStateFlow.update { it.copy(playing = false) }
                showError(prefix = "音声を再生できませんでした", throwable = e)
            }
        }
    }

    private fun pausePlayback() {
        playbackJob?.cancel()
        playbackJob = null
        viewModelStateFlow.update { it.copy(playing = false) }
    }

    private fun seekPlayback(fraction: Float) {
        val current = viewModelStateFlow.value.current ?: return
        val wasPlaying = viewModelStateFlow.value.playing
        pausePlayback()
        viewModelStateFlow.update {
            it.copy(playbackPositionMillis = (current.audioDurationMillis * fraction.coerceIn(0f, 1f)).toLong())
        }
        if (wasPlaying) startPlayback()
    }

    private fun saveCurrentText() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        pendingSaves.trySend(
            TextSnapshot(
                id = current.id,
                text = getDisplayedText(),
                textBeforeCorrection = current.textBeforeCorrection,
                recognitionCompleted = current.recognitionCompleted,
            ),
        )
    }

    private fun getDisplayedText(): String {
        val state = viewModelStateFlow.value
        return when (state.phase) {
            Phase.Idle,
            Phase.Starting,
            -> textFieldState.text.toString()

            Phase.Recording,
            Phase.Recognizing,
            Phase.Correcting,
            -> state.confirmedText
        }
    }

    private suspend fun getRecognitionApiKeyOrNull(): String? {
        return settingDataStore.getGeminiSecretKey().takeIf { it.isNotBlank() }
            ?: settingDataStore.getGeminiBillingKey().takeIf { it.isNotBlank() }
    }

    private fun requireCurrent(): CurrentRecord = checkNotNull(viewModelStateFlow.value.current)

    private fun updateCurrent(block: (CurrentRecord) -> CurrentRecord) {
        viewModelStateFlow.update { state -> state.copy(current = state.current?.let(block)) }
    }

    private data class TextSnapshot(
        val id: VoiceInputId,
        val text: String,
        val textBeforeCorrection: String?,
        val recognitionCompleted: Boolean,
    )

    internal data class CurrentRecord(
        val id: VoiceInputId,
        val audioFileName: String,
        val audioDurationMillis: Long,
        val textBeforeCorrection: String?,
        val recognitionCompleted: Boolean,
    )

    internal enum class Phase {
        Idle,
        Starting,
        Recording,
        Recognizing,
        Correcting,
    }

    internal data class ViewModelState(
        val phase: Phase = Phase.Idle,
        val method: VoiceRecognitionMethod = VoiceRecognitionMethod.REALTIME,
        val current: CurrentRecord? = null,
        val confirmedText: String = "",
        val interimText: String = "",
        val editableTextBlank: Boolean = true,
        val stopRequested: Boolean = false,
        val errorMessage: String? = null,
        val playing: Boolean = false,
        val playbackPositionMillis: Long = 0,
        val correctionModel: ChatGptModel.Remote.Gemini = ChatGptModel.Remote.Gemini.GeminiHelium,
        val billingKeySelectionKeys: Set<String> = setOf(),
        val records: List<VoiceInput> = listOf(),
    )

    private companion object {
        private const val CORRECTION_MODEL_PREFERENCE_KEY = "voice_input_correction"
        private const val GEMINI_API_KEY_MISSING_MESSAGE = "Gemini API Key が未設定です"
        private const val CAPTURE_STOP_TIMEOUT_MILLIS = 1000L
    }
}
