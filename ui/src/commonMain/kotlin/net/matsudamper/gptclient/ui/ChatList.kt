package net.matsudamper.gptclient.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import net.matsudamper.gptclient.ui.chat.ChatMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.TextMessageComposableInterface
import net.matsudamper.gptclient.ui.component.ChatFooter
import net.matsudamper.gptclient.ui.component.ChatFooterImage
import net.matsudamper.gptclient.ui.component.UsageMenu

data class ChatListUiState(
    val items: List<Message>,
    val title: String,
    val modelInfo: ModelInfo?,
    val selectedImage: List<ChatFooterImage>,
    val visibleMediaLoading: Boolean,
    val errorDialogMessage: String?,
    val enableSend: Boolean,
    val imageAttachmentBlocked: Boolean,
    val usage: Usage,
    val listener: Listener,
) {
    data class ModelInfo(val modelName: String, val description: String?)

    sealed interface Usage {
        data class Recorded(
            val inputTokens: String,
            val cachedInputTokens: String,
            val outputTokens: String,
            val totalTokens: String,
            val estimatedCost: String,
            val notes: List<String>,
        ) : Usage

        data class NotRecorded(val message: String) : Usage
    }

    sealed interface Message {
        val uiSet: ChatMessageComposableInterface

        data class Agent(override val uiSet: ChatMessageComposableInterface) : Message
        data class User(override val uiSet: ChatMessageComposableInterface) : Message
    }

    @Immutable
    interface Listener {
        fun onClickImage()
        fun onClickVoice()
        fun onClickSend(text: String): Boolean
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun ChatList(
    uiState: ChatListUiState,
    onClickMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.errorDialogMessage != null) {
        Dialog(
            onDismissRequest = { },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
            ),
        ) {
            Card(
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(uiState.errorDialogMessage)
            }
        }
    }
    Scaffold(
        modifier = modifier
            .imePadding(),
        // 下部のフッターが navigationBarsPadding を持つため、Scaffold 側では下部インセットを消費しない
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                modifier = Modifier,
                navigationIcon = {
                    IconButton(onClick = { onClickMenu() }) {
                        Icon(imageVector = Icons.Default.Menu, contentDescription = null)
                    }
                },
                title = {
                    Text(text = uiState.title)
                },
                actions = {
                    UsageMenu(usage = uiState.usage)
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(innerPadding),
        ) {
            val listState = rememberLazyListState()
            InitialScrollToEndEffect(
                listState = listState,
                uiState = uiState,
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth()
                    .weight(1f),
                state = listState,
            ) {
                if (uiState.modelInfo != null) {
                    item {
                        ModelInfoHeader(
                            modifier = Modifier.fillMaxWidth(),
                            modelInfo = uiState.modelInfo,
                        )
                    }
                }
                items(uiState.items) { item ->
                    Box(modifier = Modifier.padding(vertical = 4.dp)) {
                        when (item) {
                            is ChatListUiState.Message.Agent -> {
                                AgentItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    item = item,
                                )
                            }

                            is ChatListUiState.Message.User -> {
                                UserItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    item = item,
                                )
                            }
                        }
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .navigationBarsPadding(),
            ) {
                val state = rememberTextFieldState()
                ChatFooter(
                    modifier = Modifier.fillMaxWidth(),
                    textFieldState = state,
                    onClickAddImage = { uiState.listener.onClickImage() },
                    onClickVoice = { uiState.listener.onClickVoice() },
                    selectedMedia = uiState.selectedImage,
                    visibleMediaLoading = uiState.visibleMediaLoading,
                    onClickSend = {
                        val sent = uiState.listener.onClickSend(state.text.toString())
                        if (sent) {
                            state.clearText()
                        }
                        sent
                    },
                    enableSend = uiState.enableSend && state.text.isNotEmpty(),
                    imageAttachmentBlocked = uiState.imageAttachmentBlocked,
                )
            }
        }
    }
}

@Composable
private fun InitialScrollToEndEffect(
    listState: LazyListState,
    uiState: ChatListUiState,
) {
    var scrolled by rememberSaveable { mutableStateOf(false) }
    // エラー表示だけが会話より先に届くことがあるため、会話が読み込まれるまで待つ
    val messagesLoaded = uiState.items.any { it is ChatListUiState.Message.User }
    LaunchedEffect(messagesLoaded) {
        if (messagesLoaded && !scrolled) {
            val headerCount = if (uiState.modelInfo != null) 1 else 0
            listState.scrollToItem(
                index = headerCount + uiState.items.lastIndex,
                scrollOffset = Int.MAX_VALUE,
            )
            scrolled = true
        }
    }
}

@Composable
internal fun ChatListPreviewContent(isDark: Boolean) {
    MaterialTheme(
        colorScheme = if (isDark) darkColorScheme() else lightColorScheme(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
        ) {
            ChatList(
                uiState = ChatListUiState(
                    items = listOf(
                        ChatListUiState.Message.User(
                            TextMessageComposableInterface(
                                uiState = AnnotatedString("こんにちは"),
                            ),
                        ),
                        ChatListUiState.Message.Agent(
                            TextMessageComposableInterface(
                                uiState = AnnotatedString("こんにちは、ご用件は何ですか？"),
                            ),
                        ),
                    ),
                    title = "New Chat",
                    modelInfo = null,
                    selectedImage = listOf(),
                    visibleMediaLoading = false,
                    errorDialogMessage = null,
                    enableSend = true,
                    imageAttachmentBlocked = false,
                    usage = ChatListUiState.Usage.NotRecorded(message = "トークン数の記録がありません"),
                    listener = object : ChatListUiState.Listener {
                        override fun onClickImage() = Unit
                        override fun onClickVoice() = Unit
                        override fun onClickSend(text: String): Boolean = false
                    },
                ),
                onClickMenu = {},
            )
        }
    }
}

private val AgentUserHorizontalPadding = 24.dp
private val ChatHorizontalPadding = 12.dp

@Composable
private fun AgentItem(
    item: ChatListUiState.Message.Agent,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            item.uiSet.Content(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.padding(horizontal = ChatHorizontalPadding),
            )
        }
        Spacer(modifier = Modifier.width(AgentUserHorizontalPadding))
    }
}

@Composable
private fun UserItem(
    item: ChatListUiState.Message.User,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        Spacer(modifier = Modifier.width(AgentUserHorizontalPadding))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd,
        ) {
            item.uiSet.Content(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.padding(horizontal = ChatHorizontalPadding),
            )
        }
    }
}

@Composable
private fun ModelInfoHeader(
    modelInfo: ChatListUiState.ModelInfo,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = modelInfo.modelName,
            style = MaterialTheme.typography.titleMedium,
        )
        if (modelInfo.description != null) {
            Text(
                text = modelInfo.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
