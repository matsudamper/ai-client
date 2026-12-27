package net.matsudamper.gptclient.worker

import java.time.Instant
import kotlin.coroutines.coroutineContext
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.matsudamper.gptclient.PlatformRequest
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.client.gemini.GeminiClient
import net.matsudamper.gptclient.client.openai.ChatGptClient
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.localmodel.LocalModelAiClientFactory
import net.matsudamper.gptclient.localmodel.LocalModelId
import net.matsudamper.gptclient.localmodel.LocalModelRepository
import net.matsudamper.gptclient.localmodel.matchesModelKey
import net.matsudamper.gptclient.localmodel.toChatGptModel
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.Chat
import net.matsudamper.gptclient.room.entity.ChatRoom
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ChatUsage
import net.matsudamper.gptclient.util.Log
import net.matsudamper.gptclient.util.toDetailMessage
import net.matsudamper.gptclient.viewmodel.GetBuiltinProjectInfoUseCase

class ChatRequestRunner(
    private val appDatabase: AppDatabase,
    private val platformRequest: PlatformRequest,
    private val settingDataStore: SettingDataStore,
    private val localModelRepository: LocalModelRepository,
    private val localModelAiClientFactory: LocalModelAiClientFactory,
) {
    /**
     * onProcessStarted には実処理の開始境界（この関数の先頭）で採った時刻を渡す。
     * ここで run() を待たせると、呼び出し元が callback 内で行う setForeground/setProgress
     * の時間だけ実処理の開始が遅れ、表示時間にその分が混入してしまう。
     * そのため callback は待ち合わせず並行に実行し、実処理はすぐ続行する。
     */
    suspend fun run(
        chatRoomId: ChatRoomId,
        onProcessStarted: suspend (Instant) -> Unit,
    ): Result {
        val processStartedAt = Instant.now()
        val notifyJob = CoroutineScope(coroutineContext).launch { onProcessStarted(processStartedAt) }
        try {
            return try {
                val room = appDatabase.chatRoomDao().get(chatRoomId = chatRoomId.value).first()
                val requestInfo = createRequestInfo(room)
                val chatModel = ChatGptModel.findByModelKey(requestInfo.modelKey)
                    ?: run {
                        val localDef = localModelRepository.getModels()
                            .find { it.matchesModelKey(requestInfo.modelKey) }
                        if (localDef != null) {
                            localDef.toChatGptModel(modelKey = requestInfo.modelKey)
                        } else {
                            return fail(chatRoomId = chatRoomId, errorMessage = "モデルが見つかりません")
                        }
                    }

                val gptClient = createClient(chatModel, requestInfo.useGeminiBillingKey)
                    ?: return fail(
                        chatRoomId = chatRoomId,
                        errorMessage = when {
                            chatModel is ChatGptModel.Local -> "モデルファイルが見つかりません。ダウンロードしてください"
                            chatModel is ChatGptModel.Remote.Gemini &&
                                shouldUseGeminiBillingKey(chatModel, requestInfo.useGeminiBillingKey) -> "Gemini Billing Key が未設定です"
                            chatModel is ChatGptModel.Remote.Gemini -> "Gemini API Key が未設定です"
                            else -> "APIキーが未設定です"
                        },
                    )

                val messages = createMessage(
                    systemMessage = requestInfo.systemMessage,
                    chatRoomId = chatRoomId,
                ) ?: return fail(chatRoomId = chatRoomId, errorMessage = "画像を読み込めませんでした")

                val response = when (
                    val response = gptClient.request(
                        messages = messages,
                        format = requestInfo.format,
                    )
                ) {
                    is AiClient.GptResult.Error -> {
                        val reason = response.reason
                        if (reason is AiClient.GptResult.ErrorReason.EmptyResponse) {
                            writeUsage(chatRoomId = chatRoomId, usage = reason.usage)
                        }
                        return fail(chatRoomId = chatRoomId, errorMessage = response.reason.message)
                    }

                    is AiClient.GptResult.Success -> response.response
                }

                writeUsage(chatRoomId = chatRoomId, usage = response.usage)
                val saved = writeResponse(chatRoomId = chatRoomId, response = response)
                if (!saved) {
                    return fail(chatRoomId = chatRoomId, errorMessage = "チャットが削除されたため、応答を保存しませんでした")
                }

                Result.Success
            } catch (cancellation: CancellationException) {
                // キャンセルはエラーではないため、workerIdの解放はWorkの状態監視側に任せる
                throw cancellation
            } catch (throwable: Throwable) {
                Log.e("ChatRequestRunner", throwable.stackTraceToString())
                fail(
                    chatRoomId = chatRoomId,
                    errorMessage = throwable.toDetailMessage(),
                )
            }
        } finally {
            // 実処理の完了後に、呼び出し元の onProcessStarted（progress/通知の更新）を確実に待ち合わせる
            withContext(NonCancellable) { notifyJob.join() }
        }
    }

    private suspend fun createRequestInfo(room: ChatRoom): RequestInfo {
        return when (val builtinProjectId = room.builtInProjectId) {
            null -> when (val projectId = room.projectId) {
                null -> {
                    RequestInfo(
                        format = AiClient.Format.Text,
                        systemMessage = null,
                        modelKey = room.modelKey,
                        useGeminiBillingKey = room.useGeminiBillingKey,
                    )
                }

                else -> {
                    val project = appDatabase.projectDao().get(projectId.id).first()
                    RequestInfo(
                        format = AiClient.Format.Text,
                        systemMessage = project?.systemMessage,
                        modelKey = room.modelKey,
                        useGeminiBillingKey = room.useGeminiBillingKey,
                    )
                }
            }

            else -> {
                val builtinProjectInfo = GetBuiltinProjectInfoUseCase().exec(
                    builtinProjectId = builtinProjectId,
                    platformRequest = platformRequest,
                )
                RequestInfo(
                    format = builtinProjectInfo.format,
                    systemMessage = builtinProjectInfo.systemMessage,
                    modelKey = room.modelKey,
                    useGeminiBillingKey = room.useGeminiBillingKey,
                )
            }
        }
    }

    private suspend fun createClient(
        chatModel: ChatGptModel,
        useGeminiBillingKey: Boolean?,
    ): AiClient? {
        return when (chatModel) {
            is ChatGptModel.Remote.Gpt -> ChatGptClient(
                secretKey = settingDataStore.getSecretKey(),
                model = chatModel,
            )

            is ChatGptModel.Remote.Gemini -> {
                val apiKey = if (shouldUseGeminiBillingKey(chatModel, useGeminiBillingKey)) {
                    settingDataStore.getGeminiBillingKey()
                } else {
                    settingDataStore.getGeminiSecretKey()
                }
                apiKey.takeIf { it.isNotBlank() }?.let { GeminiClient(apiKey = it, model = chatModel) }
            }

            is ChatGptModel.Local -> createLocalAiClient(chatModel)
            else -> null
        }
    }

    private fun shouldUseGeminiBillingKey(
        model: ChatGptModel.Remote.Gemini,
        storedFlag: Boolean?,
    ): Boolean {
        return storedFlag ?: model.requireBillingKey
    }

    private fun createLocalAiClient(model: ChatGptModel.Local): AiClient? {
        return localModelAiClientFactory.create(
            modelId = LocalModelId(model.baseModelKey),
            enableThinking = model.modelKey != model.baseModelKey,
        )
    }

    private suspend fun writeUsage(
        chatRoomId: ChatRoomId,
        usage: AiClient.AiResponse.Usage?,
    ) {
        if (usage == null) return
        try {
            appDatabase.chatUsageDao().insertIfChatRoomExists(
                ChatUsage(
                    chatRoomId = chatRoomId,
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
            // 使用量を記録できなくても、取得済みの応答は失わせない
            Log.e("ChatRequestRunner", e.stackTraceToString())
        }
    }

    /** @return チャットが既に削除されていて、保存しなかった場合は false */
    private suspend fun writeResponse(
        chatRoomId: ChatRoomId,
        response: AiClient.AiResponse,
    ): Boolean {
        val chatDao = appDatabase.chatDao()
        val lastItem = chatDao.getChatRoomLastIndexItem(
            chatRoomId = chatRoomId.value,
        )
        val newChatIndex = lastItem?.index?.plus(1) ?: 0

        val roomChats = response.choices.mapIndexed { index, choice ->
            Chat(
                chatRoomId = chatRoomId,
                index = newChatIndex + index,
                textMessage = choice.message.content,
                imageUri = null,
                role = when (choice.message.role) {
                    AiClient.AiResponse.Choice.Role.System -> Chat.Role.System
                    AiClient.AiResponse.Choice.Role.User -> Chat.Role.User
                    AiClient.AiResponse.Choice.Role.Assistant -> Chat.Role.Assistant
                    null -> Chat.Role.User
                },
            )
        }

        val inserted = chatDao.insertAllIfChatRoomExists(chatRoomId = chatRoomId.value, chats = roomChats)
        if (inserted) writeSummary(chatRoomId = chatRoomId, response = response)
        return inserted
    }

    private suspend fun writeSummary(
        chatRoomId: ChatRoomId,
        response: AiClient.AiResponse,
    ) {
        val chatRoomDao = appDatabase.chatRoomDao()
        val chatDao = appDatabase.chatDao()
        val room = chatRoomDao.get(chatRoomId = chatRoomId.value).first()
        val firstInstruction = chatDao.get(chatRoomId.value)
            .firstOrNull()
            ?.firstOrNull { it.role == Chat.Role.User }
            ?.textMessage
            ?.takeIf { it.isNotBlank() }
        val lastInstruction = chatDao.get(chatRoomId.value)
            .first()
            .lastOrNull { it.role == Chat.Role.User }
            ?.textMessage
            ?.takeIf { it.isNotBlank() }
        val message = response.choices
            .lastOrNull { it.message.role == AiClient.AiResponse.Choice.Role.Assistant }
            ?.message ?: return

        val summary = when (val builtinProjectId = room.builtInProjectId) {
            null -> {
                message.content.take(50).takeIf { it.isNotBlank() }?.let { summary ->
                    if (summary.length == 50 && message.content.length > 50) "$summary..." else summary
                }
            }

            else -> {
                val builtinProjectInfo = GetBuiltinProjectInfoUseCase().exec(
                    builtinProjectId = builtinProjectId,
                    platformRequest = platformRequest,
                )
                builtinProjectInfo.summaryProvider.provide(firstInstruction, lastInstruction, message.content)
            }
        }

        if (summary != null) {
            chatRoomDao.update(
                room.copy(summary = summary),
            )
        }
    }

    /**
     * @return 読み込めない画像がある場合は null
     */
    private suspend fun createMessage(
        systemMessage: String?,
        chatRoomId: ChatRoomId,
    ): List<AiClient.GptMessage>? {
        val chatDao = appDatabase.chatDao()
        val chats = chatDao.get(chatRoomId = chatRoomId.value)
            .first()

        val systemRequest = systemMessage?.let {
            AiClient.GptMessage(
                role = AiClient.GptMessage.Role.System,
                contents = listOf(AiClient.GptMessage.Content.Text(it)),
            )
        }
        val messages = chats.map { chat ->
            val role = when (chat.role) {
                Chat.Role.System -> AiClient.GptMessage.Role.System
                Chat.Role.User -> AiClient.GptMessage.Role.User
                Chat.Role.Assistant -> AiClient.GptMessage.Role.Assistant
                Chat.Role.Unknown -> AiClient.GptMessage.Role.User
            }
            val contents = buildList {
                val textMessage = chat.textMessage
                if (textMessage != null) {
                    add(AiClient.GptMessage.Content.Text(textMessage))
                }
                val imageMessage = chat.imageUri
                if (imageMessage != null) {
                    val imageData = platformRequest.readImageData(uri = imageMessage)
                    if (imageData == null) {
                        return null
                    }
                    add(
                        AiClient.GptMessage.Content.Base64Image(
                            @OptIn(ExperimentalEncodingApi::class)
                            Base64.encode(imageData.bytes),
                            mimeType = imageData.mimeType,
                        ),
                    )
                }
            }

            AiClient.GptMessage(
                role = role,
                contents = contents,
            )
        }
        return buildList {
            add(systemRequest)
            addAll(messages)
        }.filterNotNull()
    }

    /**
     * workerId は Work の状態監視が所有するため、Runner は実行結果だけを書き込む。
     */
    private suspend fun fail(
        chatRoomId: ChatRoomId,
        errorMessage: String,
    ): Result.Error {
        Log.e("ChatRequestRunner", errorMessage)
        appDatabase.chatRoomDao().updateLatestErrorMessage(
            chatRoomId = chatRoomId.value,
            errorMessage = errorMessage,
        )
        return Result.Error(errorMessage = errorMessage)
    }

    private data class RequestInfo(
        val format: AiClient.Format,
        val systemMessage: String?,
        val modelKey: String,
        val useGeminiBillingKey: Boolean?,
    )

    sealed interface Result {
        data object Success : Result
        data class Error(val errorMessage: String) : Result
    }
}
