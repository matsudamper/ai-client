package net.matsudamper.gptclient.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.datastore.ShareSelection
import net.matsudamper.gptclient.entity.Calendar
import net.matsudamper.gptclient.entity.Emoji
import net.matsudamper.gptclient.entity.Money
import net.matsudamper.gptclient.entity.NORMAL_CHAT_KEY
import net.matsudamper.gptclient.entity.getProjectTitle
import net.matsudamper.gptclient.entity.projectUsageKey
import net.matsudamper.gptclient.navigation.AppNavigator
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.dao.ProjectDao
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.ui.ShareUiState

class ShareViewModel(
    private val navigator: Navigator.Share,
    private val appNavigator: AppNavigator,
    private val sharedDraftStore: SharedDraftStore,
    private val projectDao: ProjectDao,
    private val settingDataStore: SettingDataStore,
    private val platformRequest: PlatformRequest,
) : ViewModel() {
    private val viewModelStateFlow = MutableStateFlow<ViewModelState?>(null)

    private val listener = object : ShareUiState.Listener {
        override fun onClickClose() {
            appNavigator.popBackStack()
        }

        override fun onClickProceed() {
            proceed()
        }
    }

    val uiStateFlow: StateFlow<ShareUiState> = MutableStateFlow(
        ShareUiState(
            content = ShareUiState.Content.Loading,
            proceedButtonEnabled = false,
            listener = listener,
        ),
    ).also { uiStateFlow ->
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { viewModelState ->
                if (viewModelState != null) {
                    uiStateFlow.update {
                        it.copy(
                            content = createContent(viewModelState),
                            proceedButtonEnabled = viewModelState.hasSelection && !viewModelState.proceeding,
                        )
                    }
                }
            }
        }
    }

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val destinations = createDestinations()
        val imageUris = navigator.imageUris.mapNotNull { uri -> platformRequest.importSharedImage(uri) }
        if (imageUris.size < navigator.imageUris.size) {
            platformRequest.showToast("読み込めない画像がありました")
        }
        val destination = destinations.firstOrNull { it.key == navigator.destinationKey } ?: destinations.first()
        viewModelStateFlow.value = ViewModelState(
            destinations = destinations,
            savedSelections = settingDataStore.getShareSelections(),
            text = navigator.text,
            imageUris = imageUris,
            destination = destination,
            textSelected = false,
            selectedImageUris = setOf(),
            proceeding = false,
        ).selectDestination(destination)
    }

    private suspend fun createDestinations(): List<Destination> = buildList {
        add(
            Destination(
                key = NORMAL_CHAT_KEY,
                name = "通常のチャット",
                navigator = Navigator.StartChat,
            ),
        )
        listOf(
            BuiltinProjectId.Calendar,
            BuiltinProjectId.Money,
            BuiltinProjectId.Emoji,
        ).forEach { builtinProjectId ->
            add(
                Destination(
                    key = projectUsageKey(builtinProjectId),
                    name = builtinProjectId.getProjectTitle(),
                    navigator = Navigator.Project(
                        title = builtinProjectId.getProjectTitle(),
                        type = Navigator.Project.ProjectType.Builtin(builtinProjectId),
                    ),
                ),
            )
        }
        projectDao.getAll().first().forEach { project ->
            add(
                Destination(
                    key = projectUsageKey(project.id),
                    name = project.name,
                    navigator = Navigator.Project(
                        title = project.name,
                        type = Navigator.Project.ProjectType.Project(project.id),
                    ),
                ),
            )
        }
    }

    private fun createContent(viewModelState: ViewModelState): ShareUiState.Content.Loaded {
        return ShareUiState.Content.Loaded(
            destinationName = viewModelState.destination.name,
            destinations = viewModelState.destinations.map { destination ->
                ShareUiState.Destination(
                    name = destination.name,
                    selected = destination == viewModelState.destination,
                    listener = object : ShareUiState.Destination.Listener {
                        override fun onClick() {
                            updateState { it.selectDestination(destination) }
                        }
                    },
                )
            },
            images = viewModelState.imageUris.map { imageUri ->
                ShareUiState.Image(
                    imageUri = imageUri,
                    checked = imageUri in viewModelState.selectedImageUris,
                    checkboxEnabled = viewModelState.hasMultipleItems,
                    listener = object : ShareUiState.CheckListener {
                        override fun onCheckedChange(checked: Boolean) {
                            updateState {
                                it.copy(
                                    selectedImageUris = if (checked) {
                                        it.selectedImageUris + imageUri
                                    } else {
                                        it.selectedImageUris - imageUri
                                    },
                                )
                            }
                        }
                    },
                )
            },
            text = viewModelState.text?.let { text ->
                ShareUiState.Text(
                    text = text,
                    checked = viewModelState.textSelected,
                    checkboxEnabled = viewModelState.hasMultipleItems,
                    listener = object : ShareUiState.CheckListener {
                        override fun onCheckedChange(checked: Boolean) {
                            updateState { it.copy(textSelected = checked) }
                        }
                    },
                )
            },
        )
    }

    private fun proceed() {
        val state = viewModelStateFlow.value ?: return
        if (!state.hasSelection || state.proceeding) return
        updateState { it.copy(proceeding = true) }
        viewModelScope.launch {
            if (state.hasBothKinds) {
                settingDataStore.setShareSelection(
                    key = state.destination.key,
                    selection = ShareSelection(
                        textSelected = state.textSelected,
                        imageSelected = state.selectedImageUris.isNotEmpty(),
                    ),
                )
            }
            sharedDraftStore.put(
                SharedDraft(
                    destinationKey = state.destination.key,
                    text = state.text.takeIf { state.textSelected },
                    imageUris = state.imageUris.filter { it in state.selectedImageUris },
                ),
            )
            when (val destinationNavigator = state.destination.navigator) {
                Navigator.StartChat -> appNavigator.navigateToStart()
                else -> appNavigator.navigateClearToStart(destinationNavigator)
            }
        }
    }

    private fun updateState(block: (ViewModelState) -> ViewModelState) {
        viewModelStateFlow.update { state -> state?.let(block) }
    }

    private data class Destination(
        val key: String,
        val name: String,
        val navigator: Navigator,
    )

    private data class ViewModelState(
        val destinations: List<Destination>,
        val savedSelections: Map<String, ShareSelection>,
        val text: String?,
        val imageUris: List<String>,
        val destination: Destination,
        val textSelected: Boolean,
        val selectedImageUris: Set<String>,
        val proceeding: Boolean,
    ) {
        /** 片方しか共有されていないときは、画像とテキストのどちらを送るかの選択にならないため、保存した選択を使わず、上書きもしない */
        val hasBothKinds: Boolean = text != null && imageUris.isNotEmpty()

        val hasMultipleItems: Boolean = imageUris.size + listOfNotNull(text).size > 1

        val hasSelection: Boolean = textSelected || selectedImageUris.isNotEmpty()

        fun selectDestination(destination: Destination): ViewModelState {
            val savedSelection = savedSelections[destination.key].takeIf { hasBothKinds }
            return copy(
                destination = destination,
                textSelected = text != null && savedSelection?.textSelected != false,
                selectedImageUris = if (savedSelection?.imageSelected != false) imageUris.toSet() else setOf(),
            )
        }
    }
}
