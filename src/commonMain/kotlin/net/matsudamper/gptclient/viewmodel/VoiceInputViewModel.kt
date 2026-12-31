package net.matsudamper.gptclient.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.matsudamper.gptclient.MicrophonePermissionRequest
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiBatchTranscriber
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiLiveTranscriber
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiTranscriptCorrector
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiVoiceException
import net.matsudamper.gptclient.datastore.ProjectModelPreference
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.datastore.VoiceAudioCompression
import net.matsudamper.gptclient.datastore.VoiceRecognitionMethod
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.entity.VoiceInput
import net.matsudamper.gptclient.entity.projectUsageKey
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.dao.VoiceInputUsageDao
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.room.entity.VoiceInputId
import net.matsudamper.gptclient.room.entity.VoiceInputUsage
import net.matsudamper.gptclient.ui.VoiceInputUiState
import net.matsudamper.gptclient.usecase.DeleteVoiceInputUseCase
import net.matsudamper.gptclient.usecase.ProcessingVoiceInputStore
import net.matsudamper.gptclient.usecase.TranscriptJoiner
import net.matsudamper.gptclient.util.EventSender
import net.matsudamper.gptclient.util.Log
import net.matsudamper.gptclient.util.toDetailMessage
import net.matsudamper.gptclient.voice.FlacEncoder
import net.matsudamper.gptclient.voice.OggOpusEncoder
import net.matsudamper.gptclient.voice.VoiceAudioEncoder
import net.matsudamper.gptclient.voice.VoiceAudioFormat
import net.matsudamper.gptclient.voice.VoiceAudioRecorder
import net.matsudamper.gptclient.voice.VoiceAudioStorage
import net.matsudamper.gptclient.voice.WavFileWriter

class VoiceInputViewModel(
    private val voiceInputDao: VoiceInputDao,
    private val voiceInputUsageDao: VoiceInputUsageDao,
    private val deleteVoiceInputUseCase: DeleteVoiceInputUseCase,
    private val settingDataStore: SettingDataStore,
    private val audioStorage: VoiceAudioStorage,
    private val audioRecorder: VoiceAudioRecorder,
    shareTextSupported: Boolean,
) : ViewModel() {
    private val eventSender = EventSender<Event>()
    val eventHandler = eventSender.asHandler()

    interface Event {
        fun providePlatformRequest(): PlatformRequest
        fun provideMicrophonePermissionRequest(): MicrophonePermissionRequest
    }

    private val textFieldState = TextFieldState()
    private val pendingSaves = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val viewModelStateFlow = MutableStateFlow(ViewModelState())
    private var captureJob: Job? = null
    private var openRecordJob: Job? = null
    private var processingCancelRequest: CompletableDeferred<Unit>? = null
    private val recordCreationMutex = Mutex()
    private var leaveCount = 0
    private var lastOpenRequestId: Long? = null

    private val listener = object : VoiceInputUiState.Listener {
        override fun onClickRecord() {
            when (viewModelStateFlow.value.phase) {
                Phase.Idle -> startRecording()
                Phase.Recording -> stopRecording()
                Phase.Starting,
                Phase.Finalizing,
                Phase.Recognizing,
                Phase.Correcting,
                Phase.Deleting,
                -> Unit
            }
        }

        override fun onErrorMessageShown() {
            viewModelStateFlow.update { it.copy(errorMessage = null) }
        }

        override fun onClickNew() {
            if (viewModelStateFlow.value.phase != Phase.Idle) return
            leaveCurrentRecord()
        }

        override fun onClickCorrect() {
            correct()
        }

        override fun onClickLock() {
            lock()
        }

        override fun onClickUndoLock() {
            undoLock()
        }

        override fun onClickCancelProcessing() {
            cancelProcessing()
        }

        override fun onClickUndo() {
            undo()
        }

        override fun onClickDeleteLastInput() {
            deleteLastInput()
        }

        override fun onClickShare() {
            val text = getDisplayedText()
            viewModelScope.launch {
                eventSender.send { event -> event.providePlatformRequest().shareText(text) }
            }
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
    }

    private val uiStateFactory = VoiceInputUiStateFactory(
        textFieldState = textFieldState,
        listener = listener,
        shareTextSupported = shareTextSupported,
        onSelectMethod = { method -> selectMethod(method) },
        onSelectAudioCompression = { compression ->
            viewModelScope.launch { settingDataStore.setVoiceAudioCompression(compression) }
        },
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
        onOpenRecord = { record -> openRecord(record.id) },
        onDeleteRecord = { record -> deleteRecord(record) },
    )

    private val _uiStateFlow = MutableStateFlow(uiStateFactory.create(viewModelStateFlow.value))
    val uiStateFlow: StateFlow<VoiceInputUiState> = _uiStateFlow

    init {
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { state ->
                ProcessingVoiceInputStore.set(state.current?.id?.takeIf { state.phase != Phase.Idle })
                _uiStateFlow.value = uiStateFactory.create(state)
            }
        }
        viewModelScope.launch {
            voiceInputDao.getAll().collectLatest { records ->
                viewModelStateFlow.update { it.copy(records = records) }
                closeCurrentRecordIfDeleted(records)
            }
        }
        viewModelScope.launch {
            viewModelStateFlow.map { it.current?.id }.distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                voiceInputUsageDao.get(id.value).collect { usages ->
                    viewModelStateFlow.update { it.copy(usages = usages) }
                }
            }
        }
        viewModelScope.launch {
            for (save in pendingSaves) save()
        }
        viewModelScope.launch {
            snapshotFlow { textFieldState.text.toString() }.collect { text ->
                viewModelStateFlow.update { state ->
                    val editing = state.phase == Phase.Idle && state.current?.textBeforeCorrection == null
                    state.copy(
                        editableTextBlank = text.isBlank(),
                        current = state.current?.let { it.copy(lock = it.lock.follow(text)) },
                        lastInput = if (editing) state.lastInput?.follow(text) else state.lastInput,
                    )
                }
                if (text.isNotBlank()) getOrCreateCurrentRecord()
                saveCurrentText()
            }
        }
        viewModelScope.launch {
            settingDataStore.getVoiceAudioCompressionFlow().collectLatest { compression ->
                viewModelStateFlow.update { it.copy(audioCompression = compression) }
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

    fun open(navigator: Navigator.VoiceInput) {
        if (navigator.requestId == lastOpenRequestId) return
        lastOpenRequestId = navigator.requestId
        viewModelScope.launch {
            settingDataStore.recordProjectUsage(
                key = projectUsageKey(BuiltinProjectId.VoiceInput),
                usedAt = System.currentTimeMillis(),
            )
        }

        val state = viewModelStateFlow.value
        val voiceInputId = navigator.voiceInputId
        if (state.phase != Phase.Idle) {
            if (voiceInputId != null && voiceInputId != state.current?.id) {
                viewModelScope.launch {
                    eventSender.send { it.providePlatformRequest().showToast("処理中の音声入力が終わってから開いてください") }
                }
            }
            return
        }
        if (voiceInputId == null) {
            leaveCurrentRecord()
            return
        }
        openRecord(voiceInputId)
    }

    override fun onCleared() {
        ProcessingVoiceInputStore.set(null)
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
        openRecordJob?.cancel()
        saveCurrentText()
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
        val (current, startsNewRecord) = ProcessingVoiceInputStore.deletionMutex.withLock {
            val existing = viewModelStateFlow.value.current
            val deleted = existing != null && voiceInputDao.get(existing.id.value) == null
            if (deleted) closeCurrentRecord()
            val record = checkNotNull(getOrCreateCurrentRecord())
            ProcessingVoiceInputStore.set(record.id)
            record to (existing == null || deleted)
        }
        val textBeforeRecording = textFieldState.text.toString()
        val insertionIndex = textFieldState.selection.max
        val precedingText = textBeforeRecording.take(insertionIndex)
        saveSummaryIfAbsent(textBeforeRecording)
        val startPcmByte = current.audioPcmByteCount
        val lockBeforeRecording = current.lock.follow(textBeforeRecording)
        // 途中に入れると文章と音声の順序が食い違い、文章修正で両者を対応付けられなくなる
        val locksExistingText = insertionIndex != lockBeforeRecording.unlockedText.end
        val lock = if (locksExistingText) {
            VoiceInputLock(
                pcmByteCount = startPcmByte,
                unlockedText = TextSpan(start = insertionIndex, end = insertionIndex, text = textBeforeRecording),
            )
        } else {
            lockBeforeRecording
        }
        viewModelStateFlow.update {
            it.copy(
                current = current.copy(lock = lock),
                confirmedText = precedingText,
                followingText = textBeforeRecording.drop(insertionIndex),
                interimText = "",
                stopRequested = false,
                recordingDurationMillis = 0,
                phase = Phase.Recording,
            )
        }

        val liveAudio = Channel<ByteArray>(Channel.UNLIMITED)
        val liveJob = when (method) {
            VoiceRecognitionMethod.REALTIME -> viewModelScope.async { recognizeRealtime(id = current.id, apiKey = apiKey, audio = liveAudio) }
            VoiceRecognitionMethod.BATCH -> {
                liveAudio.close()
                null
            }
        }
        val capture = viewModelScope.launch {
            capture(audioFileName = current.audioFileName, startPcmByte = startPcmByte, liveAudio = liveAudio)
        }
        captureJob = capture
        capture.join()
        liveAudio.close()

        if (requireCurrent().audioPcmByteCount == startPcmByte) {
            liveJob?.cancelAndJoin()
            if (startsNewRecord && textBeforeRecording.isBlank()) {
                discardCurrentRecord(id = current.id, audioFileName = current.audioFileName)
            } else {
                updateCurrent { it.copy(lock = lockBeforeRecording) }
                finishProcessing()
            }
            return
        }

        if (liveJob != null) {
            viewModelStateFlow.update { it.copy(phase = Phase.Finalizing) }
        }
        val recognizedRealtime = liveJob?.await() == true
        if (!recognizedRealtime) {
            viewModelStateFlow.update { it.copy(phase = Phase.Recognizing) }
            runCancellableProcessing {
                recognizeSegment(
                    id = current.id,
                    apiKey = apiKey,
                    audioFileName = current.audioFileName,
                    startPcmByte = startPcmByte,
                    precedingText = precedingText,
                )
            }
        }
        viewModelStateFlow.update { state ->
            val confirmedText = if (state.confirmedText == precedingText) {
                precedingText
            } else {
                TranscriptJoiner.join(preceding = state.confirmedText, following = state.followingText)
                    .removeSuffix(state.followingText)
            }
            val joinedState = state.withConfirmedText(confirmedText)
            joinedState.copy(
                lastInput = LastVoiceInput(
                    startPcmByte = startPcmByte,
                    addedText = TextSpan(
                        start = precedingText.length,
                        end = confirmedText.length,
                        text = joinedState.processingText,
                    ),
                ),
                lockBeforeLast = lockBeforeRecording.takeIf { locksExistingText },
            )
        }
        // 録音前の状態へ戻すと、追加した内容が失われる
        updateCurrent { it.copy(textBeforeCorrection = null) }
        finishProcessing()
    }

    /**
     * 手入力と録音のどちらから始めても、作られる音声入力が 1 つになるようにする
     * @return 作成している間に別の音声入力へ移った場合は null
     */
    private suspend fun getOrCreateCurrentRecord(): CurrentRecord? {
        val leaveCountAtStart = leaveCount
        return recordCreationMutex.withLock {
            val existing = viewModelStateFlow.value.current
            if (existing != null) return existing
            val created = createRecord(text = "")
            if (leaveCount != leaveCountAtStart) {
                voiceInputDao.delete(created.id.value)
                return null
            }
            val current = created.copy(lock = created.lock.follow(textFieldState.text.toString()))
            viewModelStateFlow.update { it.copy(current = current) }
            current
        }
    }

    private suspend fun createRecord(text: String): CurrentRecord {
        val audioFileName = audioStorage.createFileName()
        val id = voiceInputDao.insert(
            VoiceInput(
                audioFileName = audioFileName,
                text = text,
                summary = null,
                textBeforeCorrection = null,
                lockedTextLength = 0,
                lockedTrailingTextLength = 0,
                lockedPcmByteCount = 0,
                createdAt = Instant.now(),
            ),
        ).let(::VoiceInputId)
        return CurrentRecord(
            id = id,
            audioFileName = audioFileName,
            audioPcmByteCount = 0,
            textBeforeCorrection = null,
            lock = VoiceInputLock.None,
        )
    }

    private suspend fun capture(audioFileName: String, startPcmByte: Long, liveAudio: Channel<ByteArray>) {
        try {
            withContext(Dispatchers.IO) {
                WavFileWriter(audioStorage.resolve(audioFileName)).use { writer ->
                    audioRecorder.record()
                        .transformWhile { pcm ->
                            // 停止した時点までの音声が欠けないよう、最後に届いた分も保存する
                            emit(pcm)
                            !viewModelStateFlow.value.stopRequested
                        }
                        .collect { pcm ->
                            writer.write(pcm)
                            liveAudio.trySend(pcm)
                            val pcmByteCount = writer.pcmByteCount
                            viewModelStateFlow.update { state ->
                                state.copy(
                                    current = state.current?.copy(audioPcmByteCount = pcmByteCount),
                                    recordingDurationMillis = VoiceAudioFormat.bytesToMillis(pcmByteCount - startPcmByte),
                                )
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

    /** @return 最後まで認識できたか */
    private suspend fun recognizeRealtime(id: VoiceInputId, apiKey: String, audio: ReceiveChannel<ByteArray>): Boolean {
        try {
            GeminiLiveTranscriber(
                apiKey = apiKey,
                endpoint = GeminiLiveTranscriber.DEFAULT_ENDPOINT,
            ).transcribe(
                audio = audio,
                onUsage = { usage -> saveUsage(id = id, usage = usage) },
            ).collect { event ->
                when (event) {
                    is GeminiLiveTranscriber.Event.Interim -> {
                        viewModelStateFlow.update { it.copy(interimText = event.text) }
                    }

                    is GeminiLiveTranscriber.Event.Final -> {
                        viewModelStateFlow.update { state ->
                            state.withConfirmedText(TranscriptJoiner.join(preceding = state.confirmedText, following = event.text))
                        }
                        saveCurrentText()
                        saveSummaryIfAbsent(event.text)
                    }
                }
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            viewModelStateFlow.update { state ->
                state.withConfirmedText(TranscriptJoiner.join(preceding = state.confirmedText, following = state.interimText))
            }
            showError(prefix = "リアルタイム認識が止まりました。録音は続いていて、停止後に一括で認識します", throwable = e)
            return false
        } finally {
            audio.cancel()
        }
    }

    private suspend fun recognizeSegment(
        id: VoiceInputId,
        apiKey: String,
        audioFileName: String,
        startPcmByte: Long,
        precedingText: String,
    ) {
        try {
            val text = audioStorage.useSegment(fileName = audioFileName, startPcmByte = startPcmByte) { segmentFile ->
                GeminiBatchTranscriber(
                    apiKey = apiKey,
                    audioEncoder = getAudioEncoder(),
                ).transcribe(
                    wavFile = segmentFile,
                    onUsage = { usage -> saveUsage(id = id, usage = usage) },
                )
            }
            currentCoroutineContext().ensureActive()
            viewModelStateFlow.update {
                it.withConfirmedText(TranscriptJoiner.join(preceding = precedingText, following = text))
                    .copy(errorMessage = null)
            }
            saveSummaryIfAbsent(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            showError(prefix = "音声認識に失敗しました", throwable = e)
        }
    }

    private suspend fun saveUsage(id: VoiceInputId, usage: AiClient.AiResponse.Usage) {
        try {
            voiceInputUsageDao.insertIfVoiceInputExists(
                VoiceInputUsage(
                    voiceInputId = id,
                    modelName = usage.modelName,
                    inputTokens = usage.inputTokens,
                    cachedInputTokens = usage.cachedInputTokens,
                    outputTokens = usage.outputTokens,
                    createDateAt = Instant.now(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("VoiceInputViewModel", e.stackTraceToString())
        }
    }

    private suspend fun saveSummaryIfAbsent(text: String) {
        val current = viewModelStateFlow.value.current ?: return
        if (text.isBlank()) return
        voiceInputDao.setSummaryIfAbsent(id = current.id.value, summary = text.trim())
    }

    private fun correct() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        if (state.phase != Phase.Idle) return
        val originalText = textFieldState.text.toString()
        val model = state.correctionModel
        beginProcessing(Phase.Correcting)
        viewModelScope.launch {
            runCancellableProcessing {
                if (!protectFromDeletion(current.id)) return@runCancellableProcessing
                val useBillingKey = model.requireBillingKey || model.selectionKey in state.billingKeySelectionKeys
                val apiKey = if (useBillingKey) settingDataStore.getGeminiBillingKey() else settingDataStore.getGeminiSecretKey()
                if (apiKey.isBlank()) {
                    val message = if (useBillingKey) "Gemini Billing Key が未設定です" else GEMINI_API_KEY_MISSING_MESSAGE
                    viewModelStateFlow.update { it.copy(errorMessage = message) }
                } else {
                    requestCorrection(apiKey = apiKey, model = model, current = current, originalText = originalText)
                }
            }
            finishProcessing()
        }
    }

    /** @return 既に削除されていて、処理を始められない場合は false */
    private suspend fun protectFromDeletion(id: VoiceInputId): Boolean = ProcessingVoiceInputStore.deletionMutex.withLock {
        val exists = voiceInputDao.get(id.value) != null
        if (exists) {
            ProcessingVoiceInputStore.set(id)
        } else {
            closeCurrentRecord()
            viewModelStateFlow.update { it.copy(confirmedText = "", followingText = "") }
        }
        exists
    }

    private suspend fun requestCorrection(
        apiKey: String,
        model: ChatGptModel.Remote.Gemini,
        current: CurrentRecord,
        originalText: String,
    ) {
        try {
            val lock = current.lock.follow(originalText)
            val targetText = lock.unlockedText.textInside
            val correctedText = audioStorage.useSegment(
                fileName = current.audioFileName,
                startPcmByte = lock.pcmByteCount,
            ) { segmentFile ->
                GeminiTranscriptCorrector(
                    apiKey = apiKey,
                    model = model,
                    audioEncoder = getAudioEncoder(),
                ).correct(
                    wavFile = segmentFile,
                    transcript = targetText.trim(),
                    onUsage = { usage -> saveUsage(id = current.id, usage = usage) },
                )
            }
            currentCoroutineContext().ensureActive()
            val leadingSeparator = targetText.takeWhile { it.isWhitespace() }
            val trailingSeparator = targetText.takeLastWhile { it.isWhitespace() }
            viewModelStateFlow.update {
                it.withConfirmedText(lock.unlockedText.textBefore + leadingSeparator + correctedText + trailingSeparator)
            }
            updateCurrent { it.copy(textBeforeCorrection = originalText) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            showError(prefix = "文章の修正に失敗しました", throwable = e)
        }
    }

    /** キャンセルされたら、通信の後始末が終わるのを待たずに戻る */
    private suspend fun runCancellableProcessing(block: suspend () -> Unit) {
        val job = viewModelScope.launch { block() }
        val cancelRequest = CompletableDeferred<Unit>()
        processingCancelRequest = cancelRequest
        select {
            job.onJoin { }
            cancelRequest.onAwait { job.cancel() }
        }
        processingCancelRequest = null
    }

    private fun cancelProcessing() {
        processingCancelRequest?.complete(Unit)
        viewModelStateFlow.update { it.copy(errorMessage = null) }
    }

    private fun undo() {
        val state = viewModelStateFlow.value
        val textBeforeCorrection = state.current?.textBeforeCorrection ?: return
        if (state.phase != Phase.Idle) return
        val lock = state.current.lock.let { lock ->
            lock.copy(
                unlockedText = lock.unlockedText
                    .follow(textFieldState.text.toString())
                    .followInsideReplacement(textBeforeCorrection),
            )
        }
        updateCurrent { it.copy(textBeforeCorrection = null, lock = lock) }
        setTextAndPlaceCursor(text = textBeforeCorrection, cursorIndex = lock.unlockedText.end)
        saveCurrentText()
    }

    /** ここまでの文章と音声を、これ以降の文章修正の対象から外す */
    private fun lock() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        if (state.phase != Phase.Idle) return
        val text = textFieldState.text.toString()
        viewModelStateFlow.update {
            it.copy(
                current = current.copy(
                    textBeforeCorrection = null,
                    lock = VoiceInputLock(
                        pcmByteCount = current.audioPcmByteCount,
                        unlockedText = TextSpan(start = text.length, end = text.length, text = text),
                    ),
                ),
                lastInput = null,
                lockBeforeLast = current.lock,
            )
        }
        saveCurrentText()
        viewModelScope.launch { saveSummaryIfAbsent(text) }
    }

    private fun undoLock() {
        val state = viewModelStateFlow.value
        val lockBeforeLast = state.lockBeforeLast ?: return
        if (state.phase != Phase.Idle) return
        updateCurrent { it.copy(lock = lockBeforeLast.follow(textFieldState.text.toString())) }
        viewModelStateFlow.update { it.copy(lockBeforeLast = null) }
        saveCurrentText()
    }

    /** 最後の録音で追加した文章と音声だけを消す */
    private fun deleteLastInput() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        val lastInput = state.lastInput?.follow(textFieldState.text.toString()) ?: return
        if (state.phase != Phase.Idle || current.textBeforeCorrection != null) return
        val precedingText = lastInput.addedText.textBefore
        val followingText = lastInput.addedText.textAfter
        if (lastInput.startPcmByte == 0L && precedingText.isBlank() && followingText.isBlank()) {
            state.records.firstOrNull { it.id == current.id }?.let { record -> deleteRecord(record) }
            return
        }
        viewModelStateFlow.update { it.copy(phase = Phase.Deleting, lastInput = null, errorMessage = null) }
        viewModelScope.launch {
            if (!protectFromDeletion(current.id)) {
                finishProcessing()
                return@launch
            }
            try {
                audioStorage.truncate(fileName = current.audioFileName, pcmByteCount = lastInput.startPcmByte)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError(prefix = "直前の入力を取消できませんでした", throwable = e)
                viewModelStateFlow.update { it.copy(phase = Phase.Idle, lastInput = lastInput) }
                return@launch
            }
            updateCurrent { it.copy(audioPcmByteCount = lastInput.startPcmByte) }
            viewModelStateFlow.update { it.copy(followingText = followingText).withConfirmedText(precedingText) }
            finishProcessing()
        }
    }

    private fun openRecord(id: VoiceInputId) {
        val state = viewModelStateFlow.value
        if (state.phase != Phase.Idle || state.current?.id == id) return
        leaveCurrentRecord()
        openRecordJob = viewModelScope.launch {
            // 直前の編集が保存される前の古い文章を読み込むと、その文章で上書きしてしまう
            awaitPendingSaves()
            val record = voiceInputDao.get(id.value) ?: return@launch
            val latestState = viewModelStateFlow.value
            if (latestState.phase == Phase.Idle && latestState.current == null) showRecord(record)
        }
    }

    private fun showRecord(record: VoiceInput) {
        val audioPcmByteCount = audioStorage.getPcmByteCount(record.audioFileName)
        val unlockedTextStart = record.lockedTextLength.coerceIn(0, record.text.length)
        viewModelStateFlow.update {
            it.copy(
                current = CurrentRecord(
                    id = record.id,
                    audioFileName = record.audioFileName,
                    audioPcmByteCount = audioPcmByteCount,
                    textBeforeCorrection = record.textBeforeCorrection,
                    lock = VoiceInputLock(
                        // 音声はバックアップの対象外のため、復元した端末では記録より短いことがある
                        pcmByteCount = record.lockedPcmByteCount.coerceAtMost(audioPcmByteCount),
                        unlockedText = TextSpan(
                            start = unlockedTextStart,
                            end = (record.text.length - record.lockedTrailingTextLength).coerceIn(unlockedTextStart, record.text.length),
                            text = record.text,
                        ),
                    ),
                ),
                lastInput = null,
                lockBeforeLast = null,
                errorMessage = null,
            )
        }
        textFieldState.setTextAndPlaceCursorAtEnd(record.text)
    }

    private fun deleteRecord(record: VoiceInput) {
        val state = viewModelStateFlow.value
        val isCurrent = state.current?.id == record.id
        if (isCurrent && state.phase != Phase.Idle) return
        if (isCurrent) closeCurrentRecord()
        viewModelScope.launch { deleteVoiceInputUseCase.delete(record) }
    }

    private fun closeCurrentRecordIfDeleted(records: List<VoiceInput>) {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        if (state.phase == Phase.Idle && records.none { it.id == current.id }) {
            closeCurrentRecord()
        }
    }

    private suspend fun discardCurrentRecord(id: VoiceInputId, audioFileName: String) {
        val errorMessage = viewModelStateFlow.value.errorMessage
        closeCurrentRecord()
        withContext(Dispatchers.IO) { audioStorage.delete(audioFileName) }
        voiceInputDao.delete(id.value)
        viewModelStateFlow.update { it.copy(phase = Phase.Idle, errorMessage = errorMessage) }
    }

    /** 音声も文章も無いまま離れたものは、履歴に残さない */
    private fun leaveCurrentRecord() {
        openRecordJob?.cancel()
        leaveCount++
        val state = viewModelStateFlow.value
        val unsavedText = textFieldState.text.toString().takeIf { state.current == null && it.isNotBlank() }
        if (unsavedText != null) {
            pendingSaves.trySend { createRecord(text = unsavedText) }
        }
        val isEmpty = state.current?.audioPcmByteCount == 0L && textFieldState.text.isBlank()
        val emptyRecord = state.records.firstOrNull { isEmpty && it.id == state.current?.id }
        if (emptyRecord != null) {
            deleteRecord(emptyRecord)
        } else {
            saveCurrentText()
            closeCurrentRecord()
        }
    }

    private fun closeCurrentRecord() {
        viewModelStateFlow.update { it.copy(current = null, lastInput = null, lockBeforeLast = null, errorMessage = null) }
        textFieldState.setTextAndPlaceCursorAtEnd("")
    }

    private fun beginProcessing(phase: Phase) {
        val text = textFieldState.text.toString()
        viewModelStateFlow.update { state ->
            val followingText = state.current?.lock?.follow(text)?.unlockedText?.textAfter.orEmpty()
            state.copy(phase = phase, followingText = followingText, errorMessage = null)
                .withConfirmedText(text.removeSuffix(followingText))
        }
    }

    private fun finishProcessing() {
        val state = viewModelStateFlow.value
        setTextAndPlaceCursor(text = state.processingText, cursorIndex = state.confirmedText.length)
        viewModelStateFlow.update { it.copy(phase = Phase.Idle) }
        saveCurrentText()
    }

    private fun setTextAndPlaceCursor(text: String, cursorIndex: Int) {
        textFieldState.edit {
            replace(0, length, text)
            selection = TextRange(cursorIndex)
        }
    }

    private fun finishWithError(message: String) {
        viewModelStateFlow.update { it.copy(phase = Phase.Idle, errorMessage = message) }
    }

    private fun showError(prefix: String, throwable: Throwable) {
        Log.e("VoiceInputViewModel", throwable.stackTraceToString())
        val detail = if (throwable is GeminiVoiceException) throwable.message.orEmpty() else throwable.toDetailMessage()
        viewModelStateFlow.update { it.copy(errorMessage = "$prefix\n$detail") }
    }

    private fun saveCurrentText() {
        val state = viewModelStateFlow.value
        val current = state.current ?: return
        val text = getDisplayedText()
        val unlockedText = current.lock.follow(text).unlockedText
        pendingSaves.trySend {
            voiceInputDao.updateText(
                id = current.id.value,
                text = text,
                textBeforeCorrection = current.textBeforeCorrection,
                lockedTextLength = unlockedText.start,
                lockedTrailingTextLength = unlockedText.textAfter.length,
                lockedPcmByteCount = current.lock.pcmByteCount,
            )
        }
    }

    private suspend fun awaitPendingSaves() {
        val saved = CompletableDeferred<Unit>()
        pendingSaves.send { saved.complete(Unit) }
        saved.await()
    }

    private fun getDisplayedText(): String {
        val state = viewModelStateFlow.value
        return when (state.phase) {
            Phase.Idle,
            Phase.Starting,
            Phase.Deleting,
            -> textFieldState.text.toString()

            Phase.Recording,
            Phase.Finalizing,
            Phase.Recognizing,
            Phase.Correcting,
            -> state.processingText
        }
    }

    /** @return 圧縮しない場合は null */
    private fun getAudioEncoder(): VoiceAudioEncoder? = when (viewModelStateFlow.value.audioCompression) {
        VoiceAudioCompression.OPUS -> OggOpusEncoder
        VoiceAudioCompression.FLAC -> FlacEncoder
        VoiceAudioCompression.NONE -> null
    }

    private suspend fun getRecognitionApiKeyOrNull(): String? {
        return settingDataStore.getGeminiSecretKey().takeIf { it.isNotBlank() }
            ?: settingDataStore.getGeminiBillingKey().takeIf { it.isNotBlank() }
    }

    private fun requireCurrent(): CurrentRecord = checkNotNull(viewModelStateFlow.value.current)

    private fun updateCurrent(block: (CurrentRecord) -> CurrentRecord) {
        viewModelStateFlow.update { state -> state.copy(current = state.current?.let(block)) }
    }

    internal data class CurrentRecord(
        val id: VoiceInputId,
        val audioFileName: String,
        val audioPcmByteCount: Long,
        val textBeforeCorrection: String?,
        val lock: VoiceInputLock,
    )

    internal enum class Phase {
        Idle,
        Starting,
        Recording,

        /** リアルタイム認識の録音を止め、最後の発話が確定するのを待っている */
        Finalizing,
        Recognizing,
        Correcting,
        Deleting,
    }

    internal data class ViewModelState(
        val phase: Phase = Phase.Idle,
        val method: VoiceRecognitionMethod = VoiceRecognitionMethod.REALTIME,
        val current: CurrentRecord? = null,
        val confirmedText: String = "",
        /** [confirmedText] の後ろに続く、確定済みの文章 */
        val followingText: String = "",
        val interimText: String = "",
        val lastInput: LastVoiceInput? = null,
        val lockBeforeLast: VoiceInputLock? = null,
        val editableTextBlank: Boolean = true,
        val audioCompression: VoiceAudioCompression = VoiceAudioCompression.OPUS,
        val stopRequested: Boolean = false,
        val recordingDurationMillis: Long = 0,
        val errorMessage: String? = null,
        val correctionModel: ChatGptModel.Remote.Gemini = ChatGptModel.Remote.Gemini.GeminiHelium,
        val billingKeySelectionKeys: Set<String> = setOf(),
        val records: List<VoiceInput> = listOf(),
        val usages: List<VoiceInputUsage> = listOf(),
    ) {
        val processingText: String get() = confirmedText + followingText

        fun withConfirmedText(confirmedText: String): ViewModelState {
            val updated = copy(confirmedText = confirmedText, interimText = "")
            val lock = current?.lock ?: return updated
            return updated.copy(
                current = current.copy(
                    lock = lock.copy(
                        unlockedText = TextSpan(
                            start = lock.unlockedText.start,
                            end = confirmedText.length,
                            text = updated.processingText,
                        ),
                    ),
                ),
            )
        }
    }

    private companion object {
        private const val CORRECTION_MODEL_PREFERENCE_KEY = "voice_input_correction"
        private const val GEMINI_API_KEY_MISSING_MESSAGE = "Gemini API Key が未設定です"
        private const val CAPTURE_STOP_TIMEOUT_MILLIS = 1000L
    }
}
