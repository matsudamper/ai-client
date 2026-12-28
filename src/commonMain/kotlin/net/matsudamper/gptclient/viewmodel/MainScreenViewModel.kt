package net.matsudamper.gptclient.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.matsudamper.gptclient.MainScreenUiState
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.entity.VoiceInput
import net.matsudamper.gptclient.entity.getName
import net.matsudamper.gptclient.navigation.AppNavigator
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ChatRoomWithSummary
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.room.entity.VoiceInputId
import net.matsudamper.gptclient.usecase.DeleteChatRoomUseCase
import net.matsudamper.gptclient.usecase.DeleteVoiceInputUseCase
import net.matsudamper.gptclient.util.EventSender

class MainScreenViewModel(
    private val appDatabase: AppDatabase,
    private val deleteChatRoomUseCase: DeleteChatRoomUseCase,
    private val deleteVoiceInputUseCase: DeleteVoiceInputUseCase,
    private val appNavigator: AppNavigator,
) : ViewModel() {
    private val eventSender = EventSender<Event>()
    val eventHandler = eventSender.asHandler()

    interface Event {
        fun providePlatformRequest(): PlatformRequest
    }

    private val viewModelStateFlow = MutableStateFlow(ViewModelState())
    val uiStateFlow: StateFlow<MainScreenUiState> = MutableStateFlow(
        MainScreenUiState(
            history = MainScreenUiState.History.Loading,
            listener = object : MainScreenUiState.Listener {
                override fun onClickSettings() {
                    appNavigator.navigate(Navigator.Settings)
                }

                override fun onClickHome() {
                    appNavigator.navigateToStart()
                }

                override fun clearHistory() {
                    clearAllHistory()
                }
            },
        ),
    ).also { uiState ->
        viewModelScope.launch {
            appDatabase.chatRoomDao().getAllChatRoomWithStartChat(isAsc = false).collectLatest { rooms ->
                viewModelStateFlow.update { viewModelState ->
                    viewModelState.copy(
                        rooms = rooms,
                    )
                }
            }
        }
        viewModelScope.launch {
            appDatabase.voiceInputDao().getAll().collectLatest { voiceInputs ->
                viewModelStateFlow.update { it.copy(voiceInputs = voiceInputs) }
            }
        }
        viewModelScope.launch {
            viewModelStateFlow.collectLatest { viewModelState ->
                uiState.update {
                    it.copy(
                        history = if (viewModelState.rooms == null || viewModelState.voiceInputs == null) {
                            MainScreenUiState.History.Loading
                        } else {
                            MainScreenUiState.History.Loaded(
                                items = viewModelState.rooms.map { room -> room.toHistoryItem() }
                                    .plus(viewModelState.voiceInputs.map { voiceInput -> voiceInput.toHistoryItem() })
                                    .sortedByDescending { item -> item.updatedAt },
                            )
                        },
                    )
                }
            }
        }
    }

    private fun ChatRoomWithSummary.toHistoryItem() = MainScreenUiState.HistoryItem(
        listener = HistoryItemListenerImpl(chatRoom.id),
        icon = MainScreenUiState.HistoryItem.Icon.Chat,
        projectName = projectName ?: chatRoom.builtInProjectId?.getName(),
        updatedAt = chatRoom.createDateAt,
        text = chatRoom.summary
            ?: textMessage?.replace("\n", "")?.takeIf { it.isNotBlank() }
            ?: "(空白)",
    )

    private fun VoiceInput.toHistoryItem() = MainScreenUiState.HistoryItem(
        listener = VoiceInputHistoryItemListener(id),
        icon = MainScreenUiState.HistoryItem.Icon.VoiceInput,
        projectName = BuiltinProjectId.VoiceInput.getName(),
        updatedAt = createdAt,
        text = (summary ?: text).replace("\n", "").ifBlank { "(空白)" },
    )

    private inner class VoiceInputHistoryItemListener(val voiceInputId: VoiceInputId) : MainScreenUiState.HistoryItemListener {
        override fun onClick() {
            appNavigator.navigateClearToStart(Navigator.VoiceInput.create(voiceInputId = voiceInputId))
        }
    }

    private inner class HistoryItemListenerImpl(val roomId: ChatRoomId) : MainScreenUiState.HistoryItemListener {
        override fun onClick() {
            appNavigator.navigateClearToStart(
                Navigator.Chat(Navigator.Chat.ChatOpenContext.OpenChat(roomId)),
            )
        }
    }

    private fun clearAllHistory() {
        appNavigator.closeChats()
        viewModelScope.launch {
            val allChatRooms = appDatabase.chatRoomDao().getAll().first()

            for (chatRoom in allChatRooms) {
                deleteChatRoomUseCase.deleteChatRoom(
                    chatRoomId = chatRoom.id,
                    deleteFile = { uri ->
                        withPlatformRequest {
                            deleteFile(uri)
                        }
                    },
                )
            }
            deleteVoiceInputUseCase.deleteAllFinished()
        }
    }

    private suspend fun <R> withPlatformRequest(
        block: suspend PlatformRequest.() -> R,
    ): R {
        return eventSender.send { event ->
            event.providePlatformRequest().block()
        }
    }

    private data class ViewModelState(val rooms: List<ChatRoomWithSummary>? = null, val voiceInputs: List<VoiceInput>? = null)
}
