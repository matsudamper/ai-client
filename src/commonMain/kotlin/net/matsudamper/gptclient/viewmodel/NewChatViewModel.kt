package net.matsudamper.gptclient.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.matsudamper.gptclient.ImageFormat
import net.matsudamper.gptclient.MediaRequest
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.datastore.GeminiBillingKeyOverrideStore
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.entity.Calendar
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.entity.Emoji
import net.matsudamper.gptclient.entity.ImageAttachmentValidation
import net.matsudamper.gptclient.entity.Money
import net.matsudamper.gptclient.entity.NORMAL_CHAT_KEY
import net.matsudamper.gptclient.entity.VoiceInput
import net.matsudamper.gptclient.entity.errorMessage
import net.matsudamper.gptclient.entity.getProjectTitle
import net.matsudamper.gptclient.entity.isImageAttachmentAllowed
import net.matsudamper.gptclient.entity.selectableImages
import net.matsudamper.gptclient.entity.validateImageAttachment
import net.matsudamper.gptclient.localmodel.LocalModelDefinition
import net.matsudamper.gptclient.localmodel.LocalModelId
import net.matsudamper.gptclient.localmodel.LocalModelRepository
import net.matsudamper.gptclient.navigation.AppNavigator
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.Project
import net.matsudamper.gptclient.room.entity.ProjectId
import net.matsudamper.gptclient.ui.NewChatUiState
import net.matsudamper.gptclient.ui.component.ChatFooterImage
import net.matsudamper.gptclient.ui.component.ModelSelectorUiState
import net.matsudamper.gptclient.util.EventSender

class NewChatViewModel(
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
    private val builtinProjects = listOf(
        NewChatUiState.Project(
            name = BuiltinProjectId.Calendar.getProjectTitle(),
            icon = NewChatUiState.Project.Icon.Calendar,
            listener = object : NewChatUiState.Project.Listener {
                override fun onClick() {
                    appNavigator.navigate(Navigator.Project(title = BuiltinProjectId.Calendar.getProjectTitle(), type = Navigator.Project.ProjectType.Builtin(BuiltinProjectId.Calendar)))
                }
            },
        ),
        NewChatUiState.Project(
            name = BuiltinProjectId.Money.getProjectTitle(),
            icon = NewChatUiState.Project.Icon.Card,
            listener = object : NewChatUiState.Project.Listener {
                override fun onClick() {
                    appNavigator.navigate(Navigator.Project(title = BuiltinProjectId.Money.getProjectTitle(), type = Navigator.Project.ProjectType.Builtin(BuiltinProjectId.Money)))
                }
            },
        ),
        NewChatUiState.Project(
            name = BuiltinProjectId.Emoji.getProjectTitle(),
            icon = NewChatUiState.Project.Icon.Emoji,
            listener = object : NewChatUiState.Project.Listener {
                override fun onClick() {
                    appNavigator.navigate(Navigator.Project(title = BuiltinProjectId.Emoji.getProjectTitle(), type = Navigator.Project.ProjectType.Builtin(BuiltinProjectId.Emoji)))
                }
            },
        ),
        NewChatUiState.Project(
            name = BuiltinProjectId.VoiceInput.getProjectTitle(),
            icon = NewChatUiState.Project.Icon.VoiceInput,
            listener = object : NewChatUiState.Project.Listener {
                override fun onClick() {
                    appNavigator.navigate(Navigator.VoiceInput.create(voiceInputId = null))
                }
            },
        ),
    )
    public val uiState: StateFlow<NewChatUiState> = MutableStateFlow(
        NewChatUiState(
            projects = builtinProjects,
            selectedMedia = listOf(),
            pendingInputText = null,
            visibleMediaLoading = false,
            modelState = createModelState(ChatGptModel.Remote.Gpt.Gpt5Nano), projectNameDialog = null,
            isLoading = false, enableSend = false, imageAttachmentBlocked = false,
            listener = object : NewChatUiState.Listener {
                override fun send(text: String): Boolean {
                    if (viewModelStateFlow.value.isLoading) return false
                    val selectedModel = viewModelStateFlow.value.selectedModel
                    val mediaList = viewModelStateFlow.value.mediaList
                    val validation = selectedModel.validateImageAttachment(mediaList.size)
                    if (validation !is ImageAttachmentValidation.Valid) {
                        viewModelScope.launch { eventSender.send { it.providePlatformRequest().showToast(validation.errorMessage().orEmpty()) } }
                        return false
                    }
                    viewModelStateFlow.update { it.copy(isLoading = true) }
                    viewModelScope.launch {
                        val imageFormat = selectedModel.preferredImageFormat ?: ImageFormat.Jpeg
                        // 変換を画面側で実行すると、画面の再生成で中断されたまま戻らず、送信できない状態が続く
                        val platformRequest = eventSender.send { it.providePlatformRequest() }
                        val preparedImageUris = mediaList.mapNotNull { image ->
                            platformRequest.prepareImage(
                                uri = image.imageUri,
                                cropRect = image.rect?.let { rect ->
                                    PlatformRequest.CropRect(left = rect.left, top = rect.top, right = rect.right, bottom = rect.bottom)
                                },
                                imageFormat = imageFormat,
                            )
                        }
                        if (text.isBlank() && preparedImageUris.isEmpty()) {
                            viewModelStateFlow.update { it.copy(isLoading = false) }
                            eventSender.send { it.providePlatformRequest().showToast("画像を読み込めませんでした") }
                            return@launch
                        }
                        appNavigator.navigate(
                            Navigator.Chat(
                                Navigator.Chat.ChatOpenContext.NewMessage(
                                    initialMessage = text,
                                    uriList = preparedImageUris,
                                    chatType = Navigator.Chat.ChatType.Normal,
                                    model = selectedModel,
                                ),
                            ),
                        )
                        viewModelStateFlow.update { it.copy(mediaList = listOf(), isLoading = false) }
                    }
                    return true
                }
                override fun onPendingInputTextApplied() {
                    viewModelStateFlow.update { it.copy(pendingInputText = null) }
                }
                override fun onClickSelectMedia() {
                    viewModelScope.launch {
                        try {
                            viewModelStateFlow.update { it.copy(mediaLoading = true) }
                            val selectedModel = viewModelStateFlow.value.selectedModel
                            val imageUrlList = eventSender.send { it.provideMediaRequest().getMediaList() }
                            val (acceptedImageUrls, validation) = selectedModel.selectableImages(currentCount = 0, newSelections = imageUrlList)
                            validation.errorMessage()?.let { message -> eventSender.send { it.providePlatformRequest().showToast(message) } }
                            if (acceptedImageUrls.isEmpty()) return@launch
                            viewModelStateFlow.update {
                                it.copy(mediaList = acceptedImageUrls.map { imageUrl -> ChatFooterImage(imageUri = imageUrl, rect = null, listener = ChatFooterImageListener(imageUrl)) })
                            }
                        } finally {
                            viewModelStateFlow.update { it.copy(mediaLoading = false) }
                        }
                    }
                }
                override fun addProject() {
                    viewModelStateFlow.update {
                        it.copy(
                            projectNameDialog = NewChatUiState.ProjectNameDialog(object : NewChatUiState.ProjectNameDialog.Listener {
                                override fun onCancel() {
                                    viewModelStateFlow.update { it.copy(projectNameDialog = null) }
                                }
                                override fun onDone(text: String) {
                                    viewModelScope.launch {
                                        val projectId = appDatabase.projectDao().insert(Project(index = 0, name = text, modelName = "", systemMessage = ""))
                                        viewModelStateFlow.update { it.copy(projectNameDialog = null) }
                                        appNavigator.navigate(Navigator.Project(title = text, type = Navigator.Project.ProjectType.Project(ProjectId(projectId))))
                                    }
                                }
                            }),
                        )
                    }
                }
                override fun onClickVoice() {}
            },
        ),
    ).also { uiState ->
        viewModelScope.launch {
            sharedDraftStore.collect(destinationKey = NORMAL_CHAT_KEY) { draft ->
                viewModelStateFlow.update { state ->
                    state.copy(
                        pendingInputText = draft.text,
                        mediaList = draft.imageUris.map { imageUri ->
                            ChatFooterImage(
                                imageUri = imageUri,
                                rect = null,
                                listener = ChatFooterImageListener(imageUri),
                            )
                        }.ifEmpty { state.mediaList },
                    )
                }
            }
        }
        viewModelScope.launch { appDatabase.projectDao().getAll().collectLatest { projects -> viewModelStateFlow.update { it.copy(projects = projects) } } }
        viewModelScope.launch { settingDataStore.getActiveLocalModelKeysFlow().collectLatest { activeKeys -> viewModelStateFlow.update { it.copy(activeLocalModelKeys = activeKeys) } } }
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
        viewModelScope.launch { GeminiBillingKeyOverrideStore.enabledSelectionKeys.collectLatest { keys -> viewModelStateFlow.update { it.copy(geminiBillingKeyOverrideSelectionKeys = keys) } } }
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { viewModelState ->
                uiState.update {
                    it.copy(
                        selectedMedia = viewModelState.mediaList,
                        pendingInputText = viewModelState.pendingInputText,
                        visibleMediaLoading = viewModelState.mediaLoading,
                        modelState = createModelState(viewModelState.selectedModel),
                        projectNameDialog = viewModelState.projectNameDialog,
                        isLoading = viewModelState.isLoading,
                        enableSend = !viewModelState.mediaLoading && !viewModelState.isLoading,
                        imageAttachmentBlocked = !isImageAttachmentAllowed(viewModelState.selectedModel, viewModelState.mediaList.size),
                        projects = builtinProjects.plus(
                            viewModelState.projects.orEmpty().map { project ->
                                NewChatUiState.Project(
                                    name = project.name,
                                    icon = NewChatUiState.Project.Icon.Favorite,
                                    listener = object : NewChatUiState.Project.Listener {
                                        override fun onClick() {
                                            appNavigator.navigate(Navigator.Project(title = project.name, type = Navigator.Project.ProjectType.Project(project.id)))
                                        }
                                    },
                                )
                            },
                        ),
                    )
                }
            }
        }
    }

    private fun createModelState(selectedModel: ChatGptModel): ModelSelectorUiState {
        return ModelSelectorStateFactory.create(
            selectedModel,
            viewModelStateFlow.value.activeLocalModelKeys,
            viewModelStateFlow.value.localModelDefs,
            viewModelStateFlow.value.geminiBillingKeyOverrideSelectionKeys,
            { model ->
                viewModelStateFlow.update { it.copy(selectedModel = model) }
            },
            { selectionKey, enabled -> GeminiBillingKeyOverrideStore.setEnabled(selectionKey, enabled) },
            requiresImage = false,
            requiresAudio = false,
        )
    }

    private inner class ChatFooterImageListener(private val imageUrl: String) : ChatFooterImage.Listener {
        override fun crop(rect: ChatFooterImage.Rect) {
            viewModelStateFlow.update { state ->
                state.copy(
                    mediaList = state.mediaList.map { image ->
                        if (image.imageUri ==
                            imageUrl
                        ) {
                            image.copy(rect = rect)
                        } else {
                            image
                        }
                    },
                )
            }
        }
        override fun delete() {
            viewModelStateFlow.update { it.copy(mediaList = it.mediaList.filter { image -> image.imageUri != imageUrl }) }
        }
    }
    private data class ViewModelState(
        val mediaList: List<ChatFooterImage> = listOf(),
        val mediaLoading: Boolean = false,
        val pendingInputText: String? = null,
        val selectedModel: ChatGptModel = ChatGptModel.Remote.Gpt.Gpt5Nano,
        val projectNameDialog: NewChatUiState.ProjectNameDialog? = null,
        val projects: List<Project>? = null,
        val isLoading: Boolean = false,
        val activeLocalModelKeys: Set<LocalModelId> = setOf(),
        val localModelDefs: List<LocalModelDefinition> = listOf(),
        val geminiBillingKeyOverrideSelectionKeys: Set<String> = setOf(),
    )
}
