package net.matsudamper.gptclient.ui

import androidx.collection.intListOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import compose.icons.FeatherIcons
import compose.icons.feathericons.ChevronDown
import compose.icons.feathericons.Clock
import compose.icons.feathericons.Copy
import compose.icons.feathericons.CornerUpLeft
import compose.icons.feathericons.Mic
import compose.icons.feathericons.MoreVertical
import compose.icons.feathericons.Plus
import compose.icons.feathericons.Share2
import compose.icons.feathericons.Square
import compose.icons.feathericons.Trash2
import net.matsudamper.gptclient.ui.component.ModelSelectorDialog
import net.matsudamper.gptclient.ui.component.ModelSelectorUiState
import net.matsudamper.gptclient.ui.component.SelectableListItem
import net.matsudamper.gptclient.ui.component.UsageMenuContent
import net.matsudamper.gptclient.ui.component.UsageUiState
import net.matsudamper.gptclient.ui.theme.AppTheme

private val HorizontalPadding = 12.dp
private val TranscriptPadding = 12.dp
private val ControlsMaxWidth = 424.dp
private val ControlButtonHeight = 56.dp
private val RecordMenuSpacing = 4.dp
private val AboveEndAligned = MenuAnchorPosition.Custom(
    xCandidates = { intListOf(anchorBounds.right - menuSize.width) },
    yCandidates = { intListOf(anchorBounds.top - menuSize.height) },
)

data class VoiceInputUiState(
    val recognitionMethods: List<RecognitionMethod>,
    val recognitionMethodMenuEnabled: Boolean,
    val transcript: Transcript,
    val status: Status?,
    val errorMessage: String?,
    val recordButton: RecordButton,
    val audioCompressions: List<AudioCompression>,
    val audioCompressionLabel: String,
    val newButtonEnabled: Boolean,
    val shareButtonVisible: Boolean,
    val shareButtonEnabled: Boolean,
    val copyButtonEnabled: Boolean,
    /** null の間はボタンを表示しない */
    val revertButton: RevertButton?,
    val lockButtonEnabled: Boolean,
    val correctButtonEnabled: Boolean,
    val correctionModelSelector: ModelSelectorUiState,
    val history: List<HistoryItem>,
    val usage: UsageUiState,
    val listener: Listener,
) {
    data class RecognitionMethod(
        val label: String,
        val selected: Boolean,
        val onClick: () -> Unit,
    )

    data class AudioCompression(
        val label: String,
        val description: String,
        val selected: Boolean,
        val onClick: () -> Unit,
    )

    sealed interface Transcript {
        /**
         * @property unlockedRange 修正と確定の対象として強調する範囲。null の場合は強調しない
         * @property lastInputRange 取消の対象として強調する範囲。null の場合は強調しない
         */
        data class Editable(
            val textFieldState: TextFieldState,
            val readOnly: Boolean,
            val unlockedRange: TextRange?,
            val lastInputRange: TextRange?,
        ) : Transcript

        /**
         * @property lockedPrecedingText 認識中の文章の前にある、確定した文章
         * @property unlockedText 修正と確定の対象として強調する文章
         * @property unconfirmedText 認識の途中で、内容が変わり得る文章
         * @property lockedFollowingText 認識中の文章の後ろに続く、確定した文章
         */
        data class Recognizing(
            val lockedPrecedingText: String,
            val unlockedText: String,
            val unconfirmedText: String,
            val lockedFollowingText: String,
        ) : Transcript
    }

    data class Status(val text: String, val progressVisible: Boolean, val cancelButtonVisible: Boolean)

    enum class RevertButton {
        UndoCorrection,
        DeleteLastInput,
        UndoLock,
    }

    sealed interface RecordButton {
        val text: String
        val enabled: Boolean

        data class Start(override val text: String, override val enabled: Boolean) : RecordButton
        data class Stop(override val text: String, override val enabled: Boolean) : RecordButton
    }

    data class HistoryItem(
        val text: String,
        val createdAtText: String,
        val selected: Boolean,
        val openEnabled: Boolean,
        val deleteButtonEnabled: Boolean,
        val listener: Listener,
    ) {
        @Immutable
        interface Listener {
            fun onClick()
            fun onClickDelete()
        }
    }

    @Immutable
    interface Listener {
        fun onClickRecord()
        fun onErrorMessageShown()
        fun onClickNew()
        fun onClickCorrect()
        fun onClickLock()
        fun onClickUndoLock()
        fun onClickCancelProcessing()
        fun onClickUndo()
        fun onClickDeleteLastInput()
        fun onClickShare()
        fun onClickCopy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceInputScreen(
    uiState: VoiceInputUiState,
    onClickMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val currentListener by rememberUpdatedState(uiState.listener)
    LaunchedEffect(uiState.errorMessage) {
        val errorMessage = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = errorMessage,
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        currentListener.onErrorMessageShown()
    }
    var visibleHistory by remember { mutableStateOf(false) }
    if (visibleHistory) {
        ModalBottomSheet(onDismissRequest = { visibleHistory = false }) {
            VoiceInputHistory(
                items = uiState.history,
                onOpened = { visibleHistory = false },
            )
        }
    }

    var visibleCorrectionModelDialog by remember { mutableStateOf(false) }
    if (visibleCorrectionModelDialog) {
        ModelSelectorDialog(
            title = "文章の修正に使うモデル",
            uiState = uiState.correctionModelSelector,
            onDismiss = { visibleCorrectionModelDialog = false },
        )
    }

    var visibleAudioCompressionDialog by remember { mutableStateOf(false) }
    if (visibleAudioCompressionDialog) {
        AudioCompressionDialog(
            audioCompressions = uiState.audioCompressions,
            onDismiss = { visibleAudioCompressionDialog = false },
        )
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text("音声入力") },
                navigationIcon = {
                    IconButton(onClick = onClickMenu) {
                        Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { uiState.listener.onClickNew() },
                        enabled = uiState.newButtonEnabled,
                    ) {
                        Icon(
                            modifier = Modifier.padding(end = 4.dp).size(18.dp),
                            imageVector = FeatherIcons.Plus,
                            contentDescription = null,
                        )
                        Text("新規")
                    }
                    IconButton(onClick = { visibleHistory = true }) {
                        Icon(imageVector = FeatherIcons.Clock, contentDescription = "録音履歴")
                    }
                    OptionMenu(
                        usage = uiState.usage,
                        correctionModelName = uiState.correctionModelSelector.selectedModelName,
                        audioCompressionLabel = uiState.audioCompressionLabel,
                        onClickCorrectionModel = { visibleCorrectionModelDialog = true },
                        onClickAudioCompression = { visibleAudioCompressionDialog = true },
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = HorizontalPadding)
                    .padding(top = 8.dp),
            ) {
                TranscriptArea(
                    modifier = Modifier.fillMaxSize(),
                    transcript = uiState.transcript,
                )
                // Scaffold の標準の位置では録音のボタンに重なるため、文章の上に表示する
                SnackbarHost(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    hostState = snackbarHostState,
                )
            }
            TextActions(
                modifier = Modifier.fillMaxWidth().padding(horizontal = HorizontalPadding),
                uiState = uiState,
            )
            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .widthIn(max = ControlsMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = HorizontalPadding, vertical = 8.dp)
                    .height(ControlButtonHeight),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RecordButton(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    recordButton = uiState.recordButton,
                    recognitionMethods = uiState.recognitionMethods,
                    recognitionMethodMenuEnabled = uiState.recognitionMethodMenuEnabled,
                    onClick = { uiState.listener.onClickRecord() },
                )
                OutlinedButton(
                    modifier = Modifier.fillMaxHeight(),
                    onClick = { uiState.listener.onClickCorrect() },
                    enabled = uiState.correctButtonEnabled,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    border = if (uiState.correctButtonEnabled) {
                        BorderStroke(width = 1.dp, color = MaterialTheme.colorScheme.outline)
                    } else {
                        ButtonDefaults.outlinedButtonBorder(enabled = false)
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text("修正")
                }
                Button(
                    modifier = Modifier.fillMaxHeight(),
                    onClick = { uiState.listener.onClickLock() },
                    enabled = uiState.lockButtonEnabled,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text("確定")
                }
            }
        }
    }
}

@Composable
private fun OptionMenu(
    usage: UsageUiState,
    correctionModelName: String,
    audioCompressionLabel: String,
    onClickCorrectionModel: () -> Unit,
    onClickAudioCompression: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(imageVector = FeatherIcons.MoreVertical, contentDescription = "オプション")
        }
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                UsageMenuContent(usage = usage)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                DropdownMenuItem(
                    onClick = {
                        expanded = false
                        onClickCorrectionModel()
                    },
                    text = { Text("文章の修正に使うモデル") },
                    shape = MenuDefaults.middleItemShape,
                    supportingText = { Text(correctionModelName) },
                )
                DropdownMenuItem(
                    onClick = {
                        expanded = false
                        onClickAudioCompression()
                    },
                    text = { Text("送信する音声の圧縮") },
                    shape = MenuDefaults.trailingItemShape,
                    supportingText = { Text(audioCompressionLabel) },
                )
            }
        }
    }
}

@Composable
private fun AudioCompressionDialog(
    audioCompressions: List<VoiceInputUiState.AudioCompression>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("送信する音声の圧縮") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                Text(
                    modifier = Modifier.padding(bottom = 12.dp),
                    text = "文章の修正と一括認識で送る音声に使います。",
                )
                audioCompressions.forEachIndexed { index, audioCompression ->
                    SelectableListItem(
                        text = audioCompression.label,
                        supportingText = audioCompression.description,
                        selected = audioCompression.selected,
                        enabled = true,
                        index = index,
                        count = audioCompressions.size,
                        onClick = { audioCompression.onClick() },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("閉じる")
            }
        },
    )
}

@Composable
private fun RecognitionMethodMenuItem(
    text: String,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = onClick,
        text = { Text(text) },
        shapes = MenuDefaults.itemShape(index = index, count = count),
        leadingIcon = { Spacer(modifier = Modifier.size(MenuDefaults.LeadingIconSize)) },
        selectedLeadingIcon = {
            Icon(
                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                imageVector = Icons.Default.Check,
                contentDescription = null,
            )
        },
    )
}

@Composable
private fun TranscriptArea(
    transcript: VoiceInputUiState.Transcript,
    modifier: Modifier = Modifier,
) {
    val contentModifier = Modifier.fillMaxSize().padding(TranscriptPadding)
    val unlockedTextStyle = SpanStyle(
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        background = MaterialTheme.colorScheme.tertiaryContainer,
    )
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    Box(
        modifier = modifier
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline,
                shape = MaterialTheme.shapes.extraSmall,
            ),
    ) {
        when (transcript) {
            is VoiceInputUiState.Transcript.Editable -> {
                val lastInputTextStyle = SpanStyle(
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                BasicTextField(
                    modifier = contentModifier,
                    state = transcript.textFieldState,
                    readOnly = transcript.readOnly,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorator = { innerTextField ->
                        Box {
                            if (transcript.textFieldState.text.isEmpty()) {
                                Text(
                                    text = "話すか、文章を入力してください",
                                    style = textStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            innerTextField()
                        }
                    },
                    outputTransformation = {
                        val unlockedRange = transcript.unlockedRange
                        if (unlockedRange != null) {
                            addStyleWithinText(unlockedTextStyle, unlockedRange)
                        }
                        val lastInputRange = transcript.lastInputRange
                        if (lastInputRange != null) {
                            addStyleWithinText(lastInputTextStyle, lastInputRange)
                        }
                    },
                )
            }

            is VoiceInputUiState.Transcript.Recognizing -> {
                val unconfirmedColor = MaterialTheme.colorScheme.onSurfaceVariant
                val scrollState = rememberScrollState()
                val verticalPadding = with(LocalDensity.current) { (TranscriptPadding * 2).roundToPx() }
                val recognizedEndIndex = transcript.run { lockedPrecedingText.length + unlockedText.length + unconfirmedText.length }
                var recognizedTextBottom by remember { mutableIntStateOf(0) }
                LaunchedEffect(recognizedTextBottom, scrollState.maxValue, scrollState.viewportSize) {
                    val target = recognizedTextBottom + verticalPadding - scrollState.viewportSize
                    scrollState.animateScrollTo(target.coerceIn(0, scrollState.maxValue))
                }
                SelectionContainer(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(TranscriptPadding),
                ) {
                    Text(
                        text = buildAnnotatedString {
                            append(transcript.lockedPrecedingText)
                            withStyle(unlockedTextStyle) {
                                append(transcript.unlockedText)
                            }
                            withStyle(SpanStyle(color = unconfirmedColor)) {
                                append(transcript.unconfirmedText)
                            }
                            append(transcript.lockedFollowingText)
                        },
                        style = textStyle,
                        onTextLayout = { layout ->
                            val line = layout.getLineForOffset(recognizedEndIndex.coerceAtMost(layout.layoutInput.text.length))
                            recognizedTextBottom = ceil(layout.getLineBottom(line)).toInt()
                        },
                    )
                }
            }
        }
    }
}

private fun TextFieldBuffer.addStyleWithinText(style: SpanStyle, range: TextRange) {
    val end = range.end.coerceAtMost(length)
    if (range.start < end) {
        addStyle(style, range.start, end)
    }
}

@Composable
private fun TextActions(
    uiState: VoiceInputUiState,
    modifier: Modifier = Modifier,
) {
    var visibleDeleteLastInputDialog by remember { mutableStateOf(false) }
    if (visibleDeleteLastInputDialog) {
        DeleteConfirmDialog(
            title = "直前の入力を取消しますか？",
            text = "直前に追加した文章と音声を削除します。元に戻せません。",
            onConfirm = {
                visibleDeleteLastInputDialog = false
                uiState.listener.onClickDeleteLastInput()
            },
            onDismiss = { visibleDeleteLastInputDialog = false },
        )
    }
    Row(
        modifier = modifier.height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val status = uiState.status
            if (status != null) {
                if (status.progressVisible) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Text(text = status.text, style = MaterialTheme.typography.bodyMedium)
                if (status.cancelButtonVisible) {
                    TextButton(onClick = { uiState.listener.onClickCancelProcessing() }) {
                        Text("キャンセル")
                    }
                }
            }
        }
        when (uiState.revertButton) {
            VoiceInputUiState.RevertButton.UndoCorrection -> {
                RevertButton(
                    text = "修正を取消",
                    onClick = { uiState.listener.onClickUndo() },
                )
            }

            VoiceInputUiState.RevertButton.DeleteLastInput -> {
                RevertButton(
                    text = "直前の入力を取消",
                    onClick = { visibleDeleteLastInputDialog = true },
                )
            }

            VoiceInputUiState.RevertButton.UndoLock -> {
                RevertButton(
                    text = "確定を取消",
                    onClick = { uiState.listener.onClickUndoLock() },
                )
            }

            null -> Unit
        }
        if (uiState.shareButtonVisible) {
            IconButton(
                onClick = { uiState.listener.onClickShare() },
                enabled = uiState.shareButtonEnabled,
            ) {
                Icon(imageVector = FeatherIcons.Share2, contentDescription = "共有")
            }
        }
        IconButton(
            onClick = { uiState.listener.onClickCopy() },
            enabled = uiState.copyButtonEnabled,
        ) {
            Icon(imageVector = FeatherIcons.Copy, contentDescription = "コピー")
        }
    }
}

@Composable
private fun DeleteConfirmDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("削除する")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("キャンセル")
            }
        },
        title = { Text(title) },
        text = {
            Text(
                text = text,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun RevertButton(
    text: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick) {
        Icon(
            modifier = Modifier.padding(end = 4.dp).size(18.dp),
            imageVector = FeatherIcons.CornerUpLeft,
            contentDescription = null,
        )
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecordButton(
    recordButton: VoiceInputUiState.RecordButton,
    recognitionMethods: List<VoiceInputUiState.RecognitionMethod>,
    recognitionMethodMenuEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    SplitButtonLayout(
        modifier = modifier,
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                // 録音中に文字が変わっても幅が変わらないようにする
                modifier = Modifier.fillMaxWidth(),
                onClick = onClick,
                enabled = recordButton.enabled,
                shapes = SplitButtonDefaults.leadingButtonShapesFor(ControlButtonHeight),
            ) {
                val iconModifier = Modifier
                    .padding(end = ButtonDefaults.IconSpacing)
                    .size(SplitButtonDefaults.LeadingIconSize)
                when (recordButton) {
                    is VoiceInputUiState.RecordButton.Start -> {
                        Icon(modifier = iconModifier, imageVector = FeatherIcons.Mic, contentDescription = "録音を開始")
                    }

                    is VoiceInputUiState.RecordButton.Stop -> {
                        Icon(modifier = iconModifier, imageVector = FeatherIcons.Square, contentDescription = "録音を停止")
                    }
                }
                Text(text = recordButton.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        trailingButton = {
            val iconRotation by animateFloatAsState(if (menuExpanded) 180f else 0f)
            Box(propagateMinConstraints = true) {
                SplitButtonDefaults.TrailingButton(
                    modifier = Modifier.semantics {
                        stateDescription = if (menuExpanded) "展開" else "折りたたみ"
                    },
                    checked = menuExpanded,
                    onCheckedChange = { menuExpanded = it },
                    enabled = recognitionMethodMenuEnabled,
                    shapes = SplitButtonDefaults.trailingButtonShapesFor(ControlButtonHeight),
                ) {
                    Icon(
                        modifier = Modifier
                            .size(SplitButtonDefaults.TrailingIconSize)
                            .rotate(iconRotation),
                        imageVector = FeatherIcons.ChevronDown,
                        contentDescription = "認識方法を選ぶ",
                    )
                }
                DropdownMenuPopup(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
                        dropdownMenuAnchorPosition = AboveEndAligned,
                        offset = DpOffset(x = 0.dp, y = -RecordMenuSpacing),
                    ),
                ) {
                    DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                        recognitionMethods.forEachIndexed { index, method ->
                            RecognitionMethodMenuItem(
                                text = method.label,
                                selected = method.selected,
                                index = index,
                                count = recognitionMethods.size,
                                onClick = {
                                    menuExpanded = false
                                    method.onClick()
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun VoiceInputHistory(
    items: List<VoiceInputUiState.HistoryItem>,
    onOpened: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var deletingItem by remember { mutableStateOf<VoiceInputUiState.HistoryItem?>(null) }
    val currentDeletingItem = deletingItem
    if (currentDeletingItem != null) {
        DeleteConfirmDialog(
            title = "音声入力を削除しますか？",
            text = currentDeletingItem.text,
            onConfirm = {
                deletingItem = null
                currentDeletingItem.listener.onClickDelete()
            },
            onDismiss = { deletingItem = null },
        )
    }
    LazyColumn(modifier = modifier.fillMaxWidth()) {
        if (items.isEmpty()) {
            item {
                Text(
                    modifier = Modifier.padding(24.dp),
                    text = "録音はまだありません",
                )
            }
        }
        items(items) { item ->
            Surface(
                color = if (item.selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                enabled = item.openEnabled,
                onClick = {
                    item.listener.onClick()
                    onOpened()
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    ) {
                        Text(
                            text = item.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = item.createdAtText,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    IconButton(
                        onClick = { deletingItem = item },
                        enabled = item.deleteButtonEnabled,
                    ) {
                        Icon(imageVector = FeatherIcons.Trash2, contentDescription = "録音を削除")
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoiceInputScreenRecordingPreviewContent(isDark: Boolean) {
    AppTheme(isDark = isDark) {
        VoiceInputScreen(
            modifier = Modifier.fillMaxSize(),
            uiState = createPreviewUiState(
                transcript = VoiceInputUiState.Transcript.Recognizing(
                    lockedPrecedingText = "",
                    unlockedText = "明日の打ち合わせは10時からに変更になりました。",
                    unconfirmedText = "資料は今日中に共有して",
                    lockedFollowingText = "",
                ),
                status = VoiceInputUiState.Status(text = "録音中 0:12", progressVisible = false, cancelButtonVisible = false),
                recordButton = VoiceInputUiState.RecordButton.Stop(text = "停止", enabled = true),
                idle = false,
            ),
            onClickMenu = {},
        )
    }
}

@Composable
internal fun VoiceInputScreenInsertingPreviewContent(isDark: Boolean) {
    AppTheme(isDark = isDark) {
        VoiceInputScreen(
            modifier = Modifier.fillMaxSize(),
            uiState = createPreviewUiState(
                transcript = VoiceInputUiState.Transcript.Recognizing(
                    lockedPrecedingText = "おはようございます。",
                    unlockedText = "明日の打ち合わせは10時からに変更になりました。",
                    unconfirmedText = "場所は会議室で",
                    lockedFollowingText = "資料は今日中に共有してください。",
                ),
                status = VoiceInputUiState.Status(text = "録音中 0:12", progressVisible = false, cancelButtonVisible = false),
                recordButton = VoiceInputUiState.RecordButton.Stop(text = "停止", enabled = true),
                idle = false,
            ),
            onClickMenu = {},
        )
    }
}

@Composable
internal fun AudioCompressionDialogPreviewContent(isDark: Boolean) {
    AppTheme(isDark = isDark) {
        AudioCompressionDialog(
            audioCompressions = createPreviewUiState(
                transcript = VoiceInputUiState.Transcript.Recognizing(lockedPrecedingText = "", unlockedText = "", unconfirmedText = "", lockedFollowingText = ""),
                status = null,
                recordButton = VoiceInputUiState.RecordButton.Start(text = "リアルタイム", enabled = true),
                idle = true,
            ).audioCompressions,
            onDismiss = {},
        )
    }
}

@Composable
internal fun VoiceInputScreenEditingPreviewContent(isDark: Boolean) {
    AppTheme(isDark = isDark) {
        VoiceInputScreen(
            modifier = Modifier.fillMaxSize(),
            uiState = createPreviewUiState(
                transcript = VoiceInputUiState.Transcript.Editable(
                    textFieldState = TextFieldState("おはようございます。明日の打ち合わせは10時からに変更になりました。資料は今日中に共有してください。"),
                    readOnly = false,
                    unlockedRange = TextRange(
                        start = "おはようございます。".length,
                        end = "おはようございます。明日の打ち合わせは10時からに変更になりました。資料は今日中に共有してください。".length,
                    ),
                    lastInputRange = TextRange(
                        start = "おはようございます。明日の打ち合わせは10時からに変更になりました。".length,
                        end = "おはようございます。明日の打ち合わせは10時からに変更になりました。資料は今日中に共有してください。".length,
                    ),
                ),
                status = null,
                recordButton = VoiceInputUiState.RecordButton.Start(text = "リアルタイム", enabled = true),
                idle = true,
            ),
            onClickMenu = {},
        )
    }
}

private fun createPreviewUiState(
    transcript: VoiceInputUiState.Transcript,
    status: VoiceInputUiState.Status?,
    recordButton: VoiceInputUiState.RecordButton,
    idle: Boolean,
): VoiceInputUiState {
    return VoiceInputUiState(
        recognitionMethods = listOf(
            VoiceInputUiState.RecognitionMethod(label = "リアルタイム", selected = true, onClick = {}),
            VoiceInputUiState.RecognitionMethod(label = "一括", selected = false, onClick = {}),
        ),
        recognitionMethodMenuEnabled = idle,
        transcript = transcript,
        status = status,
        errorMessage = null,
        recordButton = recordButton,
        audioCompressions = listOf(
            VoiceInputUiState.AudioCompression(label = "圧縮A", description = "容量は約10分の1", selected = true, onClick = {}),
            VoiceInputUiState.AudioCompression(label = "圧縮しない", description = "録音したままの容量と音質", selected = false, onClick = {}),
        ),
        audioCompressionLabel = "圧縮A",
        newButtonEnabled = idle,
        shareButtonVisible = true,
        shareButtonEnabled = true,
        copyButtonEnabled = true,
        revertButton = if (idle) VoiceInputUiState.RevertButton.DeleteLastInput else null,
        lockButtonEnabled = idle,
        correctButtonEnabled = idle,
        correctionModelSelector = ModelSelectorUiState(
            selectedModelName = "Gemini Helium",
            items = listOf(),
            thinkingEnabled = false,
            thinkingToggleEnabled = true,
            overflowMenu = ModelSelectorUiState.OverflowMenu.Gemini(
                billingKeyEnabled = false,
                billingKeyToggleEnabled = true,
                onChangeBillingKey = {},
            ),
            listener = object : ModelSelectorUiState.Listener {
                override fun onChangeThinking(enabled: Boolean) = Unit
            },
        ),
        history = listOf(),
        usage = UsageUiState.NotRecorded(message = "トークン数の記録がありません"),
        listener = object : VoiceInputUiState.Listener {
            override fun onClickRecord() = Unit
            override fun onErrorMessageShown() = Unit
            override fun onClickNew() = Unit
            override fun onClickCorrect() = Unit
            override fun onClickLock() = Unit
            override fun onClickUndoLock() = Unit
            override fun onClickCancelProcessing() = Unit
            override fun onClickUndo() = Unit
            override fun onClickDeleteLastInput() = Unit
            override fun onClickShare() = Unit
            override fun onClickCopy() = Unit
        },
    )
}
