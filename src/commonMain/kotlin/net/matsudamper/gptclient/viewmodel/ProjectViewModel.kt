package net.matsudamper.gptclient.viewmodel

import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import net.matsudamper.gptclient.ImageFormat
import net.matsudamper.gptclient.MediaRequest
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.datastore.GeminiBillingKeyOverrideStore
import net.matsudamper.gptclient.datastore.ProjectModelPreference
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.entity.ImageAttachmentValidation
import net.matsudamper.gptclient.entity.errorMessage
import net.matsudamper.gptclient.entity.isImageAttachmentAllowed
import net.matsudamper.gptclient.entity.projectUsageKey
import net.matsudamper.gptclient.entity.selectableImages
import net.matsudamper.gptclient.entity.validateImageAttachment
import net.matsudamper.gptclient.localmodel.LocalModelDefinition
import net.matsudamper.gptclient.localmodel.LocalModelId
import net.matsudamper.gptclient.localmodel.LocalModelRepository
import net.matsudamper.gptclient.localmodel.matchesModelKey
import net.matsudamper.gptclient.localmodel.toChatGptModel
import net.matsudamper.gptclient.navigation.AppNavigator
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ChatRoomWithSummary
import net.matsudamper.gptclient.ui.ProjectUiState
import net.matsudamper.gptclient.ui.chat.ChatMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.JsonUiMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.TextMessageComposableInterface
import net.matsudamper.gptclient.ui.component.ChatFooterImage
import net.matsudamper.gptclient.ui.component.ModelSelectorUiState
import net.matsudamper.gptclient.ui.jsonui.UiNode
import net.matsudamper.gptclient.util.EventSender

class ProjectViewModel(
    private val navigator: Navigator.Project,
    private val appDatabase: AppDatabase,
    private val appNavigator: AppNavigator,
    private val settingDataStore: SettingDataStore,
    private val localModelRepository: LocalModelRepository,
    private val sharedDraftStore: SharedDraftStore,
) : ViewModel() {
    private val eventSender = EventSender<Event>()
    val eventHandler = eventSender.asHandler()

    interface Event {
        fun providePlatformRequest(): PlatformRequest
        fun provideMediaRequest(): MediaRequest
    }

    private val viewModelStateFlow = MutableStateFlow(
        ViewModelState(localModelDefs = localModelRepository.cachedModelDefinitions()),
    )
    private val usageKey = when (val type = navigator.type) {
        is Navigator.Project.ProjectType.Builtin -> projectUsageKey(type.builtinProjectId)
        is Navigator.Project.ProjectType.Project -> projectUsageKey(type.projectId)
    }
    private val systemMessageListener = object : ProjectUiState.SystemMessage.Listener {
        override fun onChange(text: String) {
            when (val info = viewModelStateFlow.value.systemInfo ?: return) {
                is ViewModelState.SystemInfoType.BuiltinInfo -> Unit
                is ViewModelState.SystemInfoType.Project -> {
                    viewModelScope.launch {
                        appDatabase.projectDao().update(
                            info.project.copy(
                                systemMessage = text,
                            ),
                        )
                    }
                }
            }
        }
    }
    private val listener = object : ProjectUiState.Listener {
        override fun recordVoice() {
        }

        override fun changeName(text: String) {
            when (val info = viewModelStateFlow.value.systemInfo) {
                is ViewModelState.SystemInfoType.BuiltinInfo,
                null,
                -> return

                is ViewModelState.SystemInfoType.Project -> {
                    viewModelScope.launch {
                        appDatabase.projectDao().update(
                            info.project.copy(
                                name = text,
                            ),
                        )
                    }
                }
            }
        }

        override fun delete() {
            when (val systemInfo = viewModelStateFlow.value.systemInfo) {
                is ViewModelState.SystemInfoType.BuiltinInfo,
                null,
                -> return

                is ViewModelState.SystemInfoType.Project -> {
                    viewModelScope.launch {
                        withContext(Dispatchers.IO) {
                            appDatabase.projectDao().delete(systemInfo.project)
                        }
                        appNavigator.popBackStack()
                    }
                }
            }
        }

        override fun selectMedia() {
            viewModelScope.launch {
                try {
                    viewModelStateFlow.update {
                        it.copy(mediaLoading = true)
                    }
                    val selectedModel = resolveSelectedModel(viewModelStateFlow.value) ?: return@launch
                    val uriList = withMediaRequest {
                        getMediaList()
                    }
                    val (acceptedUris, validation) = selectedModel.selectableImages(
                        currentCount = 0,
                        newSelections = uriList,
                    )
                    val message = validation.errorMessage()
                    if (message != null) {
                        withPlatformRequest {
                            showToast(message)
                        }
                    }
                    if (acceptedUris.isEmpty()) {
                        return@launch
                    }
                    viewModelStateFlow.update {
                        it.copy(
                            uriList = acceptedUris.map { imageUrl ->
                                ChatFooterImage(
                                    imageUri = imageUrl,
                                    rect = null,
                                    listener = ChatFooterImageListener(imageUrl),
                                )
                            },
                        )
                    }
                } finally {
                    viewModelStateFlow.update {
                        it.copy(mediaLoading = false)
                    }
                }
            }
        }

        override fun onPendingInputTextApplied() {
            viewModelStateFlow.update { it.copy(pendingInputText = null) }
        }

        override fun send(text: String): Boolean {
            val currentState = viewModelStateFlow.value
            if (currentState.systemInfo == null || currentState.isLoading) {
                return false
            }
            val selectedModel = resolveSelectedModel(currentState) ?: return false
            val validation = selectedModel.validateImageAttachment(currentState.uriList.size)
            if (validation !is ImageAttachmentValidation.Valid) {
                viewModelScope.launch {
                    withPlatformRequest {
                        showToast(validation.errorMessage().orEmpty())
                    }
                }
                return false
            }
            val chatType = when (navigator.type) {
                is Navigator.Project.ProjectType.Builtin -> {
                    Navigator.Chat.ChatType.BuiltinProject(
                        builtinProjectId = navigator.type.builtinProjectId,
                    )
                }

                is Navigator.Project.ProjectType.Project -> {
                    Navigator.Chat.ChatType.Project(
                        navigator.type.projectId,
                    )
                }
            }
            viewModelStateFlow.update {
                it.copy(
                    isLoading = true,
                )
            }
            GeminiBillingKeyOverrideStore.setEnabled(
                selectionKey = selectedModel.selectionKey,
                enabled = selectedModel.selectionKey in currentState.geminiBillingKeyOverrideSelectionKeys,
            )
            viewModelScope.launch {
                val imageFormat = selectedModel.preferredImageFormat ?: ImageFormat.Jpeg
                // 変換を画面側で実行すると、画面の再生成で中断されたまま戻らず、送信できない状態が続く
                val platformRequest = withPlatformRequest { this }
                val preparedImageUris = currentState.uriList.mapNotNull { image ->
                    platformRequest.prepareImage(
                        uri = image.imageUri,
                        cropRect = image.rect?.let { rect ->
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
                if (text.isBlank() && currentState.uriList.isNotEmpty() && preparedImageUris.isEmpty()) {
                    viewModelStateFlow.update { it.copy(isLoading = false) }
                    withPlatformRequest { showToast("画像を読み込めませんでした") }
                    return@launch
                }
                appNavigator.navigate(
                    Navigator.Chat(
                        openContext = Navigator.Chat.ChatOpenContext.NewMessage(
                            initialMessage = text,
                            uriList = preparedImageUris,
                            chatType = chatType,
                            model = selectedModel,
                        ),
                    ),
                )

                viewModelStateFlow.update {
                    it.copy(
                        uriList = listOf(),
                        isLoading = false,
                    )
                }
            }
            return true
        }
    }
    val uiStateFlow: StateFlow<ProjectUiState> = MutableStateFlow(
        ProjectUiState(
            projectName = navigator.title,
            menuButtonVisible = when (navigator.type) {
                is Navigator.Project.ProjectType.Builtin -> false
                is Navigator.Project.ProjectType.Project -> true
            },
            chatRoomsState = ProjectUiState.ChatRoomsState.Loading,
            visibleMediaLoading = false,
            selectedMedia = listOf(),
            pendingInputText = null,
            systemMessage = ProjectUiState.SystemMessage(
                text = "",
                editable = false,
                listener = systemMessageListener,
            ),
            modelState = createModelState(
                selectedModel = null,
                requiresImage = false,
            ),
            enableSend = false,
            imageAttachmentBlocked = false,
            listener = listener,
        ),
    ).also { uiStateFlow ->
        viewModelScope.launch {
            settingDataStore.recordProjectUsage(
                key = usageKey,
                usedAt = System.currentTimeMillis(),
            )
        }
        viewModelScope.launch {
            sharedDraftStore.collect(destinationKey = usageKey) { draft ->
                viewModelStateFlow.update { state ->
                    state.copy(
                        pendingInputText = draft.text,
                        uriList = draft.imageUris.map { imageUri ->
                            ChatFooterImage(
                                imageUri = imageUri,
                                rect = null,
                                listener = ChatFooterImageListener(imageUri),
                            )
                        }.ifEmpty { state.uriList },
                    )
                }
            }
        }
        viewModelScope.launch {
            val preference = settingDataStore.getProjectModelPreference(usageKey) ?: return@launch
            val model = ChatGptModel.findByModelKey(preference.modelKey)
            viewModelStateFlow.update { state ->
                val billingKeys = if (model is ChatGptModel.Remote.Gemini && preference.geminiBillingKeyEnabled) {
                    state.geminiBillingKeyOverrideSelectionKeys + model.selectionKey
                } else {
                    state.geminiBillingKeyOverrideSelectionKeys
                }
                state.copy(
                    savedModelKey = preference.modelKey,
                    geminiBillingKeyOverrideSelectionKeys = billingKeys,
                )
            }
        }
        viewModelScope.launch {
            settingDataStore.getActiveLocalModelKeysFlow().collectLatest { activeKeys ->
                viewModelStateFlow.update { it.copy(activeLocalModelKeys = activeKeys) }
            }
        }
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
            when (navigator.type) {
                is Navigator.Project.ProjectType.Builtin -> {
                    appDatabase.chatRoomDao().getFromBuiltInChatRoomId(
                        builtInChatRoomId = navigator.type.builtinProjectId.id,
                        isAsc = false,
                    ).collectLatest { chatRooms ->
                        viewModelStateFlow.update { viewModelState ->
                            viewModelState.copy(
                                chatRooms = chatRooms,
                            )
                        }
                    }
                }

                is Navigator.Project.ProjectType.Project -> {
                    appDatabase.chatRoomDao().getFromProjectInChatRoomId(
                        projectId = navigator.type.projectId.id,
                        isAsc = false,
                    ).collectLatest { chatRooms ->
                        viewModelStateFlow.update { viewModelState ->
                            viewModelState.copy(
                                chatRooms = chatRooms,
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { viewModelState ->
                uiStateFlow.update { uiState ->
                    val selectedModel = resolveSelectedModel(viewModelState)
                    val editable = when (viewModelState.systemInfo) {
                        null,
                        is ViewModelState.SystemInfoType.BuiltinInfo,
                        -> false

                        is ViewModelState.SystemInfoType.Project -> true
                    }
                    uiState.copy(
                        projectName = when (viewModelState.systemInfo) {
                            is ViewModelState.SystemInfoType.Project -> viewModelState.systemInfo.project.name
                            is ViewModelState.SystemInfoType.BuiltinInfo,
                            null,
                            -> navigator.title
                        },
                        systemMessage = ProjectUiState.SystemMessage(
                            text = viewModelState.systemInfo?.getInfo()?.systemMessage.orEmpty(),
                            editable = editable,
                            listener = systemMessageListener,
                        ),
                        selectedMedia = viewModelState.uriList,
                        pendingInputText = viewModelState.pendingInputText,
                        visibleMediaLoading = viewModelState.mediaLoading,
                        enableSend = !viewModelState.mediaLoading &&
                            !viewModelState.isLoading &&
                            selectedModel != null,
                        imageAttachmentBlocked = !isImageAttachmentAllowed(
                            model = selectedModel,
                            imageCount = viewModelState.uriList.size,
                        ),
                        chatRoomsState = run rooms@{
                            val chatRooms = viewModelState.chatRooms
                                ?: return@rooms ProjectUiState.ChatRoomsState.Loading
                            if (viewModelState.isLoading) {
                                return@rooms ProjectUiState.ChatRoomsState.Loading
                            }

                            ProjectUiState.ChatRoomsState.Loaded(
                                histories = chatRooms.map { room ->
                                    ProjectUiState.History(
                                        text = room.chatRoom.summary ?: room.textMessage?.replace("\n", "") ?: "空白",
                                        updatedAt = room.chatRoom.createDateAt,
                                        listener = ChatRoomListener(
                                            chatRoomId = room.chatRoom.id,
                                        ),
                                    )
                                },
                            )
                        },
                        modelState = createModelState(
                            selectedModel = selectedModel,
                            requiresImage = viewModelState.requiresImage(),
                        ),
                    )
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            when (navigator.type) {
                is Navigator.Project.ProjectType.Builtin -> {
                    viewModelStateFlow.update {
                        it.copy(
                            systemInfo = ViewModelState.SystemInfoType.BuiltinInfo(
                                createBuiltinProjectInfo(navigator.type.builtinProjectId),
                            ),
                        )
                    }
                }

                is Navigator.Project.ProjectType.Project -> {
                    appDatabase.projectDao().get(projectId = navigator.type.projectId.id)
                        .filterNotNull()
                        .collectLatest { project ->
                            viewModelStateFlow.update { viewModelState ->
                                viewModelState.copy(
                                    systemInfo = ViewModelState.SystemInfoType.Project(project),
                                )
                            }
                        }
                }
            }
        }
    }

    private fun createBuiltinProjectInfo(
        builtinProjectId: net.matsudamper.gptclient.room.entity.BuiltinProjectId,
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

    private fun launchWithPlatformRequest(
        block: suspend PlatformRequest.() -> Unit,
    ) {
        viewModelScope.launch {
            withPlatformRequest(block)
        }
    }

    inner class ChatRoomListener(private val chatRoomId: ChatRoomId) : ProjectUiState.History.Listener {
        override fun onClick() {
            appNavigator.navigate(
                Navigator.Chat(
                    openContext = Navigator.Chat.ChatOpenContext.OpenChat(
                        chatRoomId = chatRoomId,
                    ),
                ),
            )
        }
    }

    private inner class ChatFooterImageListener(private val imageUrl: String) : ChatFooterImage.Listener {
        override fun crop(rect: ChatFooterImage.Rect) {
            viewModelStateFlow.update {
                it.copy(
                    uriList = it.uriList.map { image ->
                        if (image.imageUri == imageUrl) {
                            image.copy(
                                rect = rect,
                            )
                        } else {
                            image
                        }
                    },
                )
            }
        }

        override fun delete() {
            viewModelStateFlow.update {
                it.copy(
                    uriList = it.uriList.filter { image -> image.imageUri != imageUrl },
                )
            }
        }
    }

    private fun createModelState(
        selectedModel: ChatGptModel?,
        requiresImage: Boolean,
    ): ModelSelectorUiState {
        return ModelSelectorStateFactory.create(
            selectedModel = selectedModel,
            activeLocalModelKeys = viewModelStateFlow.value.activeLocalModelKeys,
            localModelDefs = viewModelStateFlow.value.localModelDefs,
            geminiBillingKeyOverrideSelectionKeys = viewModelStateFlow.value.geminiBillingKeyOverrideSelectionKeys,
            requiresImage = requiresImage,
            requiresAudio = false,
            onChangeGeminiBillingKey = { selectionKey, enabled ->
                viewModelStateFlow.update { state ->
                    val keys = state.geminiBillingKeyOverrideSelectionKeys
                    state.copy(
                        geminiBillingKeyOverrideSelectionKeys = if (enabled) keys + selectionKey else keys - selectionKey,
                    )
                }
                val model = resolveSelectedModel(viewModelStateFlow.value)
                if (model != null && model.selectionKey == selectionKey) {
                    saveModelPreference(model)
                }
            },
            onSelectModel = { model ->
                saveModelPreference(model)
                when (val info = viewModelStateFlow.value.systemInfo) {
                    is ViewModelState.SystemInfoType.BuiltinInfo,
                    null,
                    -> {
                        viewModelStateFlow.update {
                            it.copy(
                                overwriteModel = model,
                            )
                        }
                    }

                    is ViewModelState.SystemInfoType.Project -> {
                        val updatedProject = info.project.copy(
                            modelName = model.modelKey,
                        )
                        viewModelStateFlow.update { viewModelState ->
                            viewModelState.copy(
                                systemInfo = ViewModelState.SystemInfoType.Project(updatedProject),
                            )
                        }
                        viewModelScope.launch {
                            appDatabase.projectDao().update(
                                updatedProject,
                            )
                        }
                    }
                }
            },
        )
    }

    private fun saveModelPreference(model: ChatGptModel) {
        val preference = ProjectModelPreference(
            modelKey = model.modelKey,
            geminiBillingKeyEnabled = model.selectionKey in viewModelStateFlow.value.geminiBillingKeyOverrideSelectionKeys,
        )
        viewModelScope.launch {
            settingDataStore.setProjectModelPreference(usageKey, preference)
        }
    }

    private fun ViewModelState.requiresImage(): Boolean {
        return when (val systemInfo = systemInfo) {
            is ViewModelState.SystemInfoType.BuiltinInfo -> systemInfo.info.requiresImage
            is ViewModelState.SystemInfoType.Project,
            null,
            -> false
        }
    }

    private fun findSavedModel(viewModelState: ViewModelState): ChatGptModel? {
        val savedModelKey = viewModelState.savedModelKey ?: return null
        val localModel = viewModelState.localModelDefs
            .firstOrNull { it.matchesModelKey(savedModelKey) && it.modelId in viewModelState.activeLocalModelKeys }
            ?.toChatGptModel(modelKey = savedModelKey)
        return localModel ?: ChatGptModel.findByModelKey(savedModelKey)
    }

    private fun resolveSelectedModel(viewModelState: ViewModelState): ChatGptModel? {
        val selectedModel = viewModelState.overwriteModel
            ?: when (val systemInfo = viewModelState.systemInfo) {
                is ViewModelState.SystemInfoType.BuiltinInfo -> findSavedModel(viewModelState) ?: systemInfo.info.model
                is ViewModelState.SystemInfoType.Project -> {
                    viewModelState.localModelDefs
                        .firstOrNull { it.matchesModelKey(systemInfo.project.modelName) }
                        ?.toChatGptModel(modelKey = systemInfo.project.modelName)
                        ?: ChatGptModel.findByModelKey(systemInfo.project.modelName)
                }

                null -> null
            }
        if (selectedModel == null || !viewModelState.requiresImage() || selectedModel.enableImage) {
            return selectedModel
        }
        return imageCapableFallback(viewModelState)
    }

    private fun imageCapableFallback(viewModelState: ViewModelState): ChatGptModel? {
        return when (val systemInfo = viewModelState.systemInfo) {
            is ViewModelState.SystemInfoType.BuiltinInfo -> systemInfo.info.model
            is ViewModelState.SystemInfoType.Project -> systemInfo.getInfo().model
            null -> null
        }
    }

    private data class ViewModelState(
        val uriList: List<ChatFooterImage> = listOf(),
        val mediaLoading: Boolean = false,
        val pendingInputText: String? = null,
        val chatRooms: List<ChatRoomWithSummary>? = null,
        val systemInfo: SystemInfoType? = null,
        val overwriteModel: ChatGptModel? = null,
        val savedModelKey: String? = null,
        val activeLocalModelKeys: Set<LocalModelId> = setOf(),
        val localModelDefs: List<LocalModelDefinition> = listOf(),
        val geminiBillingKeyOverrideSelectionKeys: Set<String> = setOf(),
        val isLoading: Boolean = false,
    ) {
        sealed interface SystemInfoType {
            data class BuiltinInfo(val info: GetBuiltinProjectInfoUseCase.Info) : SystemInfoType {
                override fun getInfo(): Info = Info(
                    systemMessage = info.systemMessage,
                    format = info.format,
                    responseTransformer = info.responseTransformer,
                    model = info.model,
                )
            }

            data class Project(val project: net.matsudamper.gptclient.room.entity.Project) : SystemInfoType {
                private val jsonUiFormat = Json { ignoreUnknownKeys = true }

                override fun getInfo(): Info = Info(
                    systemMessage = project.systemMessage,
                    format = AiClient.Format.Text,
                    responseTransformer = { response ->
                        if (response.trimStart().startsWith("{")) {
                            runCatching {
                                JsonUiMessageComposableInterface(
                                    node = jsonUiFormat.decodeFromString<UiNode>(response),
                                )
                            }.getOrNull()
                        } else {
                            null
                        } ?: TextMessageComposableInterface(AnnotatedString(response))
                    },
                    model = ChatGptModel.Remote.Gpt.Gpt5Nano,
                )
            }

            fun getInfo(): Info
        }

        data class Info(val systemMessage: String, val format: AiClient.Format, val responseTransformer: (String) -> ChatMessageComposableInterface, val model: ChatGptModel)
    }
}
