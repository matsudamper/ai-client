package net.matsudamper.gptclient.viewmodel

import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import net.matsudamper.gptclient.ImageFormat
import net.matsudamper.gptclient.MediaRequest
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.datastore.GeminiBillingKeyOverrideStore
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.entity.ImageAttachmentValidation
import net.matsudamper.gptclient.entity.errorMessage
import net.matsudamper.gptclient.entity.getDisplayNameForChat
import net.matsudamper.gptclient.entity.getName
import net.matsudamper.gptclient.entity.isImageAttachmentAllowed
import net.matsudamper.gptclient.entity.selectableImages
import net.matsudamper.gptclient.entity.validateImageAttachment
import net.matsudamper.gptclient.localmodel.LocalModelDefinition
import net.matsudamper.gptclient.localmodel.LocalModelExecutionPhase
import net.matsudamper.gptclient.localmodel.LocalModelId
import net.matsudamper.gptclient.localmodel.LocalModelRepository
import net.matsudamper.gptclient.localmodel.matchesModelKey
import net.matsudamper.gptclient.localmodel.toChatGptModel
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.Chat
import net.matsudamper.gptclient.room.entity.ChatRoom
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ChatUsage
import net.matsudamper.gptclient.room.entity.ProjectId
import net.matsudamper.gptclient.ui.ChatListUiState
import net.matsudamper.gptclient.ui.chat.ChatErrorMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.ChatErrorMessageRetryComposableInterface
import net.matsudamper.gptclient.ui.chat.JsonUiMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.TextMessageComposableInterface
import net.matsudamper.gptclient.ui.component.ChatFooterImage
import net.matsudamper.gptclient.ui.component.UsageUiState
import net.matsudamper.gptclient.ui.jsonui.UiNode
import net.matsudamper.gptclient.util.EventSender

class ChatViewModel(
    openContext: Navigator.Chat.ChatOpenContext,
    private val appDatabase: AppDatabase,
    private val insertDataAndAddRequestUseCase: AddRequestUseCase,
    private val localModelRepository: LocalModelRepository,
    private val platformRequest: PlatformRequest,
) : ViewModel() {
    private val jsonUiFormat = Json { ignoreUnknownKeys = true }

    private fun tryParseJsonUi(response: String): JsonUiMessageComposableInterface? {
        if (!response.trimStart().startsWith("{")) return null
        return runCatching {
            JsonUiMessageComposableInterface(
                node = jsonUiFormat.decodeFromString<UiNode>(response),
            )
        }.getOrNull()
    }

    private val eventSender = EventSender<Event>()
    val eventHandler = eventSender.asHandler()

    interface Event {
        fun providePlatformRequest(): PlatformRequest
        fun provideMediaRequest(): MediaRequest
    }

    private val viewModelStateFlow = MutableStateFlow(
        ViewModelState(localModelDefs = localModelRepository.cachedModelDefinitions()),
    )
    private val listener = object : ChatListUiState.Listener {
        override fun onClickImage() {
            viewModelScope.launch {
                try {
                    viewModelStateFlow.update {
                        it.copy(isMediaLoading = true)
                    }
                    val model = viewModelStateFlow.value.roomInfo
                        ?.room
                        ?.modelKey
                        ?.let(::findModel)
                    if (model == null) {
                        return@launch
                    }
                    val images = withMediaRequest {
                        getMediaList()
                    }
                    val (acceptedImages, validation) = model.selectableImages(
                        currentCount = 0,
                        newSelections = images,
                    )
                    val message = validation.errorMessage()
                    if (message != null) {
                        withPlatformRequest {
                            showToast(message)
                        }
                    }
                    if (acceptedImages.isEmpty()) {
                        return@launch
                    }
                    viewModelStateFlow.update { viewModelState ->
                        viewModelState.copy(
                            selectedMedia = acceptedImages.map { image ->
                                ChatFooterImage(
                                    imageUri = image,
                                    rect = null,
                                    listener = ChatFooterImageListener(image),
                                )
                            },
                        )
                    }
                } finally {
                    viewModelStateFlow.update {
                        it.copy(isMediaLoading = false)
                    }
                }
            }
        }

        override fun onClickVoice() {
        }

        override fun onClickSend(text: String): Boolean {
            val model = viewModelStateFlow.value.roomInfo
                ?.room
                ?.modelKey
                ?.let(::findModel)
            val selectedMedia = viewModelStateFlow.value.selectedMedia
            if (model != null) {
                val validation = model.validateImageAttachment(selectedMedia.size)
                if (validation !is ImageAttachmentValidation.Valid) {
                    viewModelScope.launch {
                        withPlatformRequest {
                            showToast(validation.errorMessage().orEmpty())
                        }
                    }
                    return false
                }
            }
            viewModelScope.launch {
                val imageFormat = model?.preferredImageFormat ?: ImageFormat.Jpeg
                addRequest(
                    message = text,
                    uris = selectedMedia.mapNotNull map@{
                        withPlatformRequest {
                            prepareImage(
                                uri = it.imageUri,
                                cropRect = it.rect?.let { rect ->
                                    PlatformRequest.CropRect(
                                        left = rect.left,
                                        top = rect.top,
                                        right = rect.right,
                                        bottom = rect.bottom,
                                    )
                                },
                                imageFormat = imageFormat,
                            )
                        }
                    },
                )
                viewModelStateFlow.update {
                    it.copy(selectedMedia = listOf())
                }
            }
            return true
        }
    }
    val uiStateFlow: StateFlow<ChatListUiState> = MutableStateFlow(
        ChatListUiState(
            items = listOf(),
            selectedImage = listOf(),
            visibleMediaLoading = false,
            listener = listener,
            errorDialogMessage = null,
            title = "",
            modelInfo = null,
            enableSend = false,
            imageAttachmentBlocked = false,
            addImageButtonEnabled = false,
            usage = createUsageUiState(viewModelStateFlow.value),
        ),
    ).also { uiState ->
        viewModelScope.launch {
            localModelRepository.observeStatuses()
                .map { statuses -> statuses.mapValues { (_, state) -> state.status } }
                .distinctUntilChanged()
                .collectLatest {
                    val defs = localModelRepository.getResolvedModels()
                    viewModelStateFlow.update { state ->
                        if (state.localModelDefs == defs) {
                            state
                        } else {
                            state.copy(localModelDefs = defs)
                        }
                    }
                }
        }
        viewModelScope.launch {
            localModelRepository.observeEngineLabels().collect { labels ->
                viewModelStateFlow.update { it.copy(engineLabels = labels) }
            }
        }
        viewModelScope.launch {
            localModelRepository.observeExecutionPhases().collect { phases ->
                viewModelStateFlow.update { it.copy(localModelExecutionPhases = phases) }
            }
        }
        viewModelScope.launch {
            chatRoomIdFlow().collectLatest { roomId ->
                appDatabase.chatDao().get(chatRoomId = roomId.value).collectLatest { chats ->
                    val hasUnreadableImage = chats.mapNotNull { it.imageUri }
                        .any { !platformRequest.isImageReadable(it) }
                    viewModelStateFlow.update { viewModelState ->
                        viewModelState.copy(
                            chats = chats,
                            hasUnreadableImage = hasUnreadableImage,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            chatRoomIdFlow().collectLatest { roomId ->
                appDatabase.chatUsageDao().get(chatRoomId = roomId.value).collectLatest { usages ->
                    viewModelStateFlow.update { it.copy(usages = usages) }
                }
            }
        }
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { viewModelState ->
                uiState.update {
                    it.copy(
                        modelInfo = run {
                            val room = viewModelState.roomInfo?.room ?: return@run null
                            val model = findModel(room.modelKey) ?: return@run null
                            val description = when (model) {
                                is ChatGptModel.Local -> {
                                    viewModelState.engineLabels[LocalModelId(model.baseModelKey)]
                                }

                                is ChatGptModel.Remote.Gemini -> {
                                    if (usesGeminiBillingKey(room = room, model = model)) "Billing Key" else null
                                }

                                else -> null
                            }
                            ChatListUiState.ModelInfo(
                                modelName = model.getDisplayNameForChat(),
                                description = description,
                            )
                        },
                        title = when (val roomInfo = viewModelState.roomInfo) {
                            is ViewModelState.RoomInfo.BuiltinProject -> {
                                roomInfo.builtinProjectId.getName()
                            }

                            is ViewModelState.RoomInfo.Project -> {
                                roomInfo.project.name
                            }

                            is ViewModelState.RoomInfo.Normal -> ""
                            null -> ""
                        },
                        selectedImage = viewModelState.selectedMedia,
                        visibleMediaLoading = viewModelState.isMediaLoading,
                        enableSend = !viewModelState.isRequestStarting &&
                            !viewModelState.isWorkInProgress &&
                            !viewModelState.isMediaLoading &&
                            !viewModelState.hasUnreadableImage,
                        imageAttachmentBlocked = !isImageAttachmentAllowed(
                            model = viewModelState.roomInfo?.room?.modelKey?.let(::findModel),
                            imageCount = viewModelState.selectedMedia.size,
                        ),
                        addImageButtonEnabled = viewModelState.roomInfo?.room?.modelKey
                            ?.let(::findModel)
                            ?.supportsFollowUpImage == true,
                        items = CreateChatMessageUiStateUseCase().create(
                            chats = viewModelState.chats,
                            isChatLoading = viewModelState.isRequestStarting || viewModelState.isWorkInProgress,
                            loadingStatusText = createLoadingStatusText(viewModelState),
                            processingStartedAt = viewModelState.processingStartedAt,
                            onClickCancel = { cancelRequest() },
                            agentTransformer = {
                                when (val info = viewModelState.roomInfo) {
                                    is ViewModelState.RoomInfo.BuiltinProject -> {
                                        info.builtinProjectInfo.responseTransformer(it)
                                    }

                                    is ViewModelState.RoomInfo.Project,
                                    is ViewModelState.RoomInfo.Normal,
                                    null,
                                    -> tryParseJsonUi(it)
                                        ?: TextMessageComposableInterface(AnnotatedString(it))
                                }
                            },
                        ).let { items ->
                            val message = viewModelState.latestChatErrorMessage
                            if (viewModelState.hasUnreadableImage) {
                                items.plus(
                                    ChatListUiState.Message.Agent(
                                        ChatErrorMessageComposableInterface(
                                            message = AnnotatedString("画像を読み込めないため、このチャットには送信できません"),
                                        ),
                                    ),
                                )
                            } else if (message != null) {
                                items.plus(
                                    ChatListUiState.Message.Agent(
                                        ChatErrorMessageRetryComposableInterface(
                                            message = AnnotatedString(message),
                                            retry = {
                                                retryRequest()
                                            },
                                        ),
                                    ),
                                )
                            } else {
                                items
                            }
                        },
                        errorDialogMessage = viewModelState.errorDialogMessage,
                        usage = createUsageUiState(viewModelState),
                    )
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            chatRoomIdFlow().collectLatest { roomId ->
                appDatabase.chatRoomDao().observeOrNull(chatRoomId = roomId.value).filterNotNull().collectLatest { room ->
                    viewModelStateFlow.update {
                        it.copy(
                            roomInfo = it.roomInfo?.copyOnlyRoom(room),
                            latestChatErrorMessage = room.latestErrorMessage,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            chatRoomIdFlow().collectLatest { roomId ->
                insertDataAndAddRequestUseCase.observeWorkInProgress(roomId).collect { isWorkInProgress ->
                    viewModelStateFlow.update {
                        it.copy(isWorkInProgress = isWorkInProgress)
                    }
                }
            }
        }
        viewModelScope.launch {
            chatRoomIdFlow().collectLatest { roomId ->
                insertDataAndAddRequestUseCase.observeProcessStartedAt(roomId).collect { processingStartedAt ->
                    viewModelStateFlow.update {
                        it.copy(processingStartedAt = processingStartedAt)
                    }
                }
            }
        }
        viewModelScope.launch {
            when (openContext) {
                is Navigator.Chat.ChatOpenContext.NewMessage -> {
                    val room = createRoom(
                        builtinProjectId = when (val chatType = openContext.chatType) {
                            is Navigator.Chat.ChatType.BuiltinProject -> chatType.builtinProjectId
                            else -> null
                        },
                        projectId = when (val chatType = openContext.chatType) {
                            is Navigator.Chat.ChatType.Project -> chatType.projectId
                            is Navigator.Chat.ChatType.BuiltinProject,
                            is Navigator.Chat.ChatType.Normal,
                            -> null
                        },
                        model = openContext.model,
                    )

                    val roomInfo = when (val chatType = openContext.chatType) {
                        is Navigator.Chat.ChatType.BuiltinProject -> {
                            ViewModelState.RoomInfo.BuiltinProject(
                                room = room,
                                builtinProjectId = chatType.builtinProjectId,
                                builtinProjectInfo = createBuiltinProjectInfo(chatType.builtinProjectId),
                            )
                        }

                        is Navigator.Chat.ChatType.Normal -> {
                            ViewModelState.RoomInfo.Normal(room)
                        }

                        is Navigator.Chat.ChatType.Project -> {
                            val project = appDatabase.projectDao().get(projectId = chatType.projectId.id).first()
                            ViewModelState.RoomInfo.Project(
                                project = project ?: return@launch,
                                room = room,
                                projectId = chatType.projectId,
                            )
                        }
                    }
                    viewModelStateFlow.update {
                        it.copy(roomInfo = roomInfo)
                    }

                    addRequest(
                        message = openContext.initialMessage,
                        uris = openContext.uriList,
                    )
                }

                is Navigator.Chat.ChatOpenContext.OpenChat -> {
                    val room = appDatabase.chatRoomDao()
                        .get(chatRoomId = openContext.chatRoomId.value)
                        .first()
                    val builtInProjectId = room.builtInProjectId
                    val projectId = room.projectId
                    val project = projectId?.let { appDatabase.projectDao().get(projectId = it.id).first() }
                    viewModelStateFlow.update {
                        it.copy(
                            roomInfo = if (builtInProjectId != null) {
                                ViewModelState.RoomInfo.BuiltinProject(
                                    room = room,
                                    builtinProjectId = builtInProjectId,
                                    builtinProjectInfo = createBuiltinProjectInfo(builtInProjectId),
                                )
                            } else if (projectId != null && project != null) {
                                ViewModelState.RoomInfo.Project(
                                    room = room,
                                    projectId = projectId,
                                    project = project,
                                )
                            } else {
                                ViewModelState.RoomInfo.Normal(room = room)
                            },
                        )
                    }
                }
            }
        }
    }

    private fun chatRoomIdFlow(): Flow<ChatRoomId> {
        return viewModelStateFlow
            .mapNotNull { it.roomInfo?.room?.id }
            .distinctUntilChanged()
    }

    private fun createUsageUiState(viewModelState: ViewModelState): UsageUiState {
        val room = viewModelState.roomInfo?.room
        val model = room?.modelKey?.let(::findModel)
        return CreateUsageUiStateUseCase().createForChat(
            usages = viewModelState.usages,
            chats = viewModelState.chats,
            model = model,
            usesGeminiFreeKey = room != null &&
                model is ChatGptModel.Remote.Gemini &&
                !usesGeminiBillingKey(room = room, model = model),
        )
    }

    private fun usesGeminiBillingKey(room: ChatRoom, model: ChatGptModel.Remote.Gemini): Boolean {
        return room.useGeminiBillingKey ?: model.requireBillingKey
    }

    private fun cancelRequest() {
        val roomInfo = viewModelStateFlow.value.roomInfo ?: return
        viewModelScope.launch {
            insertDataAndAddRequestUseCase.cancelRequest(roomInfo.room.id)
        }
    }

    private fun retryRequest() {
        val roomInfo = viewModelStateFlow.value.roomInfo ?: return
        val chatRoomId = roomInfo.room.id

        viewModelScope.launch {
            try {
                viewModelStateFlow.update {
                    it.copy(isRequestStarting = true)
                }
                val result = insertDataAndAddRequestUseCase.retryRequest(chatRoomId)
                when (result) {
                    is AddRequestUseCase.Result.Success,
                    is AddRequestUseCase.Result.WorkInProgress,
                    is AddRequestUseCase.Result.IsLastUserChat,
                    is AddRequestUseCase.Result.AlreadyAnswered,
                    -> Unit

                    is AddRequestUseCase.Result.GptResultError -> {
                        withPlatformRequest {
                            showToast(result.gptError.reason.message)
                        }
                    }

                    is AddRequestUseCase.Result.ModelNotFoundError -> {
                        withPlatformRequest {
                            showToast("モデルが見つかりません")
                        }
                    }
                }
            } catch (_: Throwable) {
                withPlatformRequest {
                    showToast("エラー")
                }
            } finally {
                viewModelStateFlow.update {
                    it.copy(isRequestStarting = false)
                }
            }
        }
    }

    private fun createBuiltinProjectInfo(
        builtinProjectId: BuiltinProjectId,
    ): GetBuiltinProjectInfoUseCase.Info {
        return GetBuiltinProjectInfoUseCase().exec(
            builtinProjectId = builtinProjectId,
            onCopyEmoji = { emoji ->
                launchWithPlatformRequest {
                    copyToClipboard(emoji)
                }
            },
        )
    }

    private suspend fun createRoom(
        builtinProjectId: BuiltinProjectId?,
        projectId: ProjectId?,
        model: ChatGptModel,
    ): ChatRoom = withContext(Dispatchers.IO) {
        val useGeminiBillingKey: Boolean? = if (model is ChatGptModel.Remote.Gemini) {
            model.requireBillingKey ||
                model.selectionKey in GeminiBillingKeyOverrideStore.enabledSelectionKeys.value
        } else {
            null
        }
        val room = ChatRoom(
            modelKey = model.modelKey,
            builtInProjectId = builtinProjectId,
            projectId = projectId,
            summary = null,
            useGeminiBillingKey = useGeminiBillingKey,
        )
        room.copy(
            id = ChatRoomId(appDatabase.chatRoomDao().insert(room)),
        )
    }

    private fun addRequest(message: String, uris: List<String> = listOf()) {
        if (message.isEmpty() && uris.isEmpty()) return
        val roomInfo = viewModelStateFlow.value.roomInfo ?: return
        val chatRoomId = roomInfo.room.id

        viewModelScope.launch {
            try {
                viewModelStateFlow.update {
                    it.copy(isRequestStarting = true)
                }
                val result = insertDataAndAddRequestUseCase.addRequest(
                    chatRoomId = chatRoomId,
                    message = message,
                    uris = uris,
                )
                when (result) {
                    is AddRequestUseCase.Result.Success,
                    is AddRequestUseCase.Result.IsLastUserChat,
                    is AddRequestUseCase.Result.WorkInProgress,
                    is AddRequestUseCase.Result.AlreadyAnswered,
                    -> Unit

                    is AddRequestUseCase.Result.GptResultError,
                    -> {
                        withPlatformRequest {
                            showToast(result.gptError.reason.message)
                        }
                    }

                    AddRequestUseCase.Result.ModelNotFoundError -> {
                        withPlatformRequest {
                            showToast("モデル: ${roomInfo.room.modelKey}がありません")
                        }
                    }
                }
            } finally {
                viewModelStateFlow.update {
                    it.copy(isRequestStarting = false)
                }
            }
        }
    }

    private suspend fun <R> withPlatformRequest(
        block: suspend PlatformRequest.() -> R,
    ): R {
        return eventSender.send { event ->
            event.providePlatformRequest().block()
        }
    }

    private suspend fun <R> withMediaRequest(
        block: suspend MediaRequest.() -> R,
    ): R {
        return eventSender.send { event ->
            event.provideMediaRequest().block()
        }
    }

    /**
     * ローカルモデルは生成が始まるまでの待ち時間が長いため、待機とロードを区別して出す。
     */
    private fun createLoadingStatusText(viewModelState: ViewModelState): String? {
        val modelKey = viewModelState.roomInfo?.room?.modelKey ?: return null
        val model = findModel(modelKey)
        if (model !is ChatGptModel.Local) return null

        val phase = viewModelState.localModelExecutionPhases[LocalModelId(model.baseModelKey)] ?: return null
        return when (phase) {
            LocalModelExecutionPhase.WaitingForOtherModel -> "他のモデルの処理を待機中"
            LocalModelExecutionPhase.LoadingModel -> "モデルを読み込み中"
            LocalModelExecutionPhase.Generating -> "応答を生成中"
        }
    }

    private fun findModel(modelKey: String): ChatGptModel? {
        return ChatGptModel.findByModelKey(modelKey)
            ?: viewModelStateFlow.value.localModelDefs
                .firstOrNull { it.matchesModelKey(modelKey) }
                ?.toChatGptModel(modelKey = modelKey)
    }

    private fun launchWithPlatformRequest(
        block: suspend PlatformRequest.() -> Unit,
    ) {
        viewModelScope.launch {
            withPlatformRequest(block)
        }
    }

    private inner class ChatFooterImageListener(val imageUri: String) : ChatFooterImage.Listener {
        override fun crop(rect: ChatFooterImage.Rect) {
            viewModelStateFlow.update { state ->
                state.copy(
                    selectedMedia = state.selectedMedia.map { viewModelStateImage ->
                        if (imageUri == viewModelStateImage.imageUri) {
                            viewModelStateImage.copy(
                                rect = ChatFooterImage.Rect(
                                    left = rect.left,
                                    top = rect.top,
                                    right = rect.right,
                                    bottom = rect.bottom,
                                ),
                            )
                        } else {
                            viewModelStateImage
                        }
                    },
                )
            }
        }

        override fun delete() {
            viewModelStateFlow.update { state ->
                state.copy(
                    selectedMedia = state.selectedMedia.filter { it.imageUri != imageUri },
                )
            }
        }
    }

    private data class ViewModelState(
        val roomInfo: RoomInfo? = null,
        val chats: List<Chat> = listOf(),
        val usages: List<ChatUsage> = listOf(),
        val hasUnreadableImage: Boolean = false,
        val selectedMedia: List<ChatFooterImage> = listOf(),
        val isMediaLoading: Boolean = false,
        /** Work の登録が完了して監視できるようになるまでの、実行中と同じ扱いにする期間 */
        val isRequestStarting: Boolean = false,
        val isWorkInProgress: Boolean = false,
        val processingStartedAt: Instant? = null,
        val errorDialogMessage: String? = null,
        val latestChatErrorMessage: String? = null,
        val localModelDefs: List<LocalModelDefinition> = listOf(),
        val engineLabels: Map<LocalModelId, String> = mapOf(),
        val localModelExecutionPhases: Map<LocalModelId, LocalModelExecutionPhase> = mapOf(),
    ) {
        sealed interface RoomInfo {
            val room: ChatRoom

            data class Normal(override val room: ChatRoom) : RoomInfo
            data class BuiltinProject(override val room: ChatRoom, val builtinProjectId: BuiltinProjectId, val builtinProjectInfo: GetBuiltinProjectInfoUseCase.Info) : RoomInfo

            data class Project(override val room: ChatRoom, val projectId: ProjectId, val project: net.matsudamper.gptclient.room.entity.Project) : RoomInfo

            fun copyOnlyRoom(room: ChatRoom): RoomInfo = when (this) {
                is BuiltinProject -> copy(room = room)
                is Normal -> copy(room = room)
                is Project -> copy(room = room)
            }
        }
    }
}
