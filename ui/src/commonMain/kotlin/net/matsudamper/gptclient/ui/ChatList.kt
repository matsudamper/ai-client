package net.matsudamper.gptclient.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.Serializable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.runningReduce
import kotlinx.coroutines.isActive
import net.matsudamper.gptclient.ui.chat.ChatMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.LoadingMessageComposableInterface
import net.matsudamper.gptclient.ui.chat.TextMessageComposableInterface
import net.matsudamper.gptclient.ui.component.ChatFooter
import net.matsudamper.gptclient.ui.component.ChatFooterImage
import net.matsudamper.gptclient.ui.component.UsageMenu
import net.matsudamper.gptclient.ui.theme.AppTheme

data class ChatListUiState(
    val items: List<Message>,
    val title: String,
    val modelInfo: ModelInfo?,
    val selectedImage: List<ChatFooterImage>,
    val visibleMediaLoading: Boolean,
    val errorDialogMessage: String?,
    val enableSend: Boolean,
    val imageAttachmentBlocked: Boolean,
    val addImageButtonEnabled: Boolean,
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
            var lastScrolledMessageCount by rememberSaveable { mutableStateOf<MessageCount?>(null) }
            ScrollToNewMessageEffect(
                listState = listState,
                uiState = uiState,
                lastScrolledMessageCount = lastScrolledMessageCount,
                onScrolledMessageCountChange = { lastScrolledMessageCount = it },
            )
            val initialMessagesDisplayed = lastScrolledMessageCount != null
            val loadingIndex = uiState.items.indexOfFirst { it.isLoading }.takeIf { it >= 0 }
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
                itemsIndexed(
                    items = uiState.items,
                    key = { index, item ->
                        if (index == loadingIndex) {
                            LOADING_ITEM_KEY
                        } else {
                            val messageIndex = if (loadingIndex != null && index > loadingIndex) index - 1 else index
                            when (item) {
                                is ChatListUiState.Message.Agent -> "agent-$messageIndex"
                                is ChatListUiState.Message.User -> "user-$messageIndex"
                            }
                        }
                    },
                ) { _, item ->
                    Box(
                        modifier = Modifier
                            .then(
                                if (initialMessagesDisplayed) {
                                    Modifier.animateItem(placementSpec = null, fadeOutSpec = null)
                                } else {
                                    Modifier
                                },
                            )
                            .padding(vertical = 4.dp),
                    ) {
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
                    addImageButtonEnabled = uiState.addImageButtonEnabled,
                )
            }
        }
    }
}

private const val LOADING_ITEM_KEY = "loading"

/** エラー表示が消えると同時に送信内容が追加されると合計は変わらないため、送信者ごとに数える */
private data class MessageCount(
    val user: Int,
    val agent: Int,
) : Serializable

private data class LoadingItemPosition(
    val index: Int?,
    val size: Int?,
    val isListAtEnd: Boolean,
)

private val ChatListUiState.Message.isLoading: Boolean
    get() = uiSet is LoadingMessageComposableInterface

@Composable
private fun ScrollToNewMessageEffect(
    listState: LazyListState,
    uiState: ChatListUiState,
    lastScrolledMessageCount: MessageCount?,
    onScrolledMessageCountChange: (MessageCount) -> Unit,
) {
    // エラー表示だけが会話より先に届くことがあるため、会話が読み込まれるまで待つ
    val messagesLoaded = uiState.items.any { it is ChatListUiState.Message.User }
    val messageCount = MessageCount(
        user = uiState.items.count { it is ChatListUiState.Message.User },
        agent = uiState.items.count { it is ChatListUiState.Message.Agent && !it.isLoading },
    )
    var isRevealingMessage by remember { mutableStateOf(false) }
    LaunchedEffect(messagesLoaded, messageCount) {
        if (!messagesLoaded || messageCount == lastScrolledMessageCount) return@LaunchedEffect

        val headerCount = if (uiState.modelInfo != null) 1 else 0
        val lastItemIndex = headerCount + uiState.items.lastIndex
        if (lastScrolledMessageCount == null) {
            listState.scrollToItem(
                index = lastItemIndex,
                scrollOffset = Int.MAX_VALUE,
            )
            onScrolledMessageCountChange(messageCount)
        } else {
            onScrolledMessageCountChange(messageCount)
            val animateScrollToRevealMessage: suspend (Int) -> Unit = { index ->
                isRevealingMessage = true
                try {
                    listState.animateScrollToRevealItem(index)
                } finally {
                    // 次のメッセージによる中断ではこの coroutine がキャンセルされるため、追従中のまま引き継ぐ
                    if (currentCoroutineContext().isActive) {
                        isRevealingMessage = false
                    }
                }
            }
            val newMessageIndex = uiState.items.indexOfLast { !it.isLoading }
            if (uiState.items[newMessageIndex] is ChatListUiState.Message.User) {
                animateScrollToRevealMessage(lastItemIndex)
            } else {
                val newMessageItemIndex = headerCount + newMessageIndex
                val lastVisibleItem = listState.layoutInfo.visibleItemsInfo.lastOrNull()
                val previousMessageItemIndex = newMessageItemIndex - 1
                val isPreviousMessageEndHidden = when {
                    lastVisibleItem == null -> false
                    lastVisibleItem.index == previousMessageItemIndex -> {
                        lastVisibleItem.offset + lastVisibleItem.size > listState.layoutInfo.viewportEndOffset
                    }

                    else -> lastVisibleItem.index < previousMessageItemIndex
                }
                val isReadingHistory = !isRevealingMessage && isPreviousMessageEndHidden
                if (!isReadingHistory) {
                    animateScrollToRevealMessage(newMessageItemIndex)
                }
            }
        }
    }
    LaunchedEffect(messagesLoaded, messageCount) {
        // ローディングは表示後に経過時間などが加わって高さが増える
        snapshotFlow {
            val loadingItem = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key == LOADING_ITEM_KEY }
            LoadingItemPosition(
                index = loadingItem?.index,
                size = loadingItem?.size,
                isListAtEnd = !listState.canScrollForward,
            )
        }.runningReduce { previous, current ->
            if (previous.isListAtEnd && previous.size != null && current.index != null && previous.size != current.size) {
                listState.animateScrollToRevealItem(current.index)
            }
            current
        }.collect()
    }
}

/**
 * 画面に収まる項目は全体が見える位置、収まらない項目は先頭から読める位置で止まる。
 *
 * animateScrollToItem だけでは画面外の項目へほぼ一瞬で移動してしまうため、
 * 描画される前に一度スクロールして戻し、実際の移動量を測ってからアニメーションする。
 * スクロールは同期的に再計測を起こし、コンポジションの適用中に行うとクラッシュするため、フレームの先頭で測る。
 */
private suspend fun LazyListState.animateScrollToRevealItem(index: Int) {
    val distance = withFrameNanos {
        val scrolledDistance = dispatchRawDelta(layoutInfo.viewportSize.height.toFloat())
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        dispatchRawDelta(-scrolledDistance)
        if (item != null) scrolledDistance + item.offset.coerceAtMost(0) else null
    }
    if (distance != null) {
        animateScrollBy(distance)
    }
    animateScrollToItem(index)
}

@Composable
internal fun ChatListPreviewContent(isDark: Boolean, addImageButtonEnabled: Boolean) {
    AppTheme(isDark = isDark) {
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
                    addImageButtonEnabled = addImageButtonEnabled,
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
