package net.matsudamper.gptclient.localmodel

import android.content.Context
import androidx.lifecycle.Observer
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel

internal class LocalModelRepositoryImpl(
    private val context: Context,
    private val workManager: WorkManager,
) : LocalModelRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshTrigger = MutableStateFlow(0)
    private val mlKitStatuses = MutableStateFlow<Map<LocalModelId, LocalModelState>>(emptyMap())
    private val mlKitDownloadJobs = MutableStateFlow<Map<LocalModelId, Job>>(mapOf())

    init {
        scope.launch {
            refreshMlKitStatuses()
        }
    }

    override fun cachedModelDefinitions(): List<LocalModelDefinition> =
        AndroidLocalModels.entries.map { model ->
            when (model.providerId) {
                LocalModelProviderId.MlKitPrompt -> model.toDefinition()
                LocalModelProviderId.LiteRtLm -> cachedLiteRtModel(model)
            }
        }

    override suspend fun getModels(): List<LocalModelDefinition> =
        withContext(Dispatchers.IO) {
            AndroidLocalModels.entries.map { model ->
                when (model.providerId) {
                    LocalModelProviderId.MlKitPrompt -> model.toDefinition()
                    LocalModelProviderId.LiteRtLm -> resolveLiteRtModel(model)
                }
            }
        }

    override suspend fun getResolvedModels(): List<LocalModelDefinition> =
        withContext(Dispatchers.IO) {
            AndroidLocalModels.entries.map { model ->
                when (model.providerId) {
                    LocalModelProviderId.MlKitPrompt -> resolveMlKitModel(model)
                    LocalModelProviderId.LiteRtLm -> resolveLiteRtModel(model)
                }
            }
        }

    override fun observeEngineLabels(): Flow<Map<LocalModelId, String>> = LiteRtLmEngineStore.backendLabels

    override fun observeStatuses(): Flow<Map<LocalModelId, LocalModelState>> {
        val liteRtWorkInfoFlows =
            AndroidLocalModels.entries
                .filter { it.providerId == LocalModelProviderId.LiteRtLm }
                .map { model ->
                    observeWorkInfos(
                        LocalModelDownloadWorker.getUniqueWorkName(model.modelId),
                    ).map { workInfos ->
                        model.modelId to workInfos
                    }
                }

        val liteRtStatusesFlow =
            if (liteRtWorkInfoFlows.isEmpty()) {
                MutableStateFlow<Map<LocalModelId, List<WorkInfo>>>(emptyMap())
            } else {
                combine(liteRtWorkInfoFlows) { it.toMap() }
            }

        return combine(
            refreshTrigger,
            mlKitStatuses,
            liteRtStatusesFlow,
        ) { _, mlKitStateMap, liteRtWorkInfoMap ->
            AndroidLocalModels.entries.associate { model ->
                val state =
                    when (model.providerId) {
                        LocalModelProviderId.MlKitPrompt ->
                            mlKitStateMap[model.modelId] ?: LocalModelState(LocalModelStatus.UNAVAILABLE)

                        LocalModelProviderId.LiteRtLm ->
                            createLiteRtState(
                                modelId = model.modelId,
                                workInfos = liteRtWorkInfoMap[model.modelId].orEmpty(),
                            )
                    }
                model.modelId to state
            }
        }
    }

    override suspend fun refreshStatuses() {
        refreshMlKitStatuses()
    }

    override suspend fun enqueueDownload(modelId: LocalModelId) {
        val model = AndroidLocalModels.find(modelId) ?: return
        when (model.providerId) {
            LocalModelProviderId.MlKitPrompt -> startMlKitDownload(model)
            LocalModelProviderId.LiteRtLm -> enqueueLiteRtModel(model)
        }
    }

    override suspend fun cancelDownload(modelId: LocalModelId) {
        val model = AndroidLocalModels.find(modelId) ?: return
        when (model.providerId) {
            LocalModelProviderId.MlKitPrompt -> cancelMlKitDownload(model)
            LocalModelProviderId.LiteRtLm -> cancelLiteRtDownload(modelId)
        }
    }

    override suspend fun delete(modelId: LocalModelId) {
        val model = AndroidLocalModels.find(modelId) ?: return
        when (model.providerId) {
            LocalModelProviderId.MlKitPrompt -> Unit
            LocalModelProviderId.LiteRtLm -> {
                workManager.cancelUniqueWork(LocalModelDownloadWorker.getUniqueWorkName(modelId))
                LiteRtLmEngineStore.remove(modelId)
                val modelFile = getModelFile(context, modelId)
                LiteRtModelOptionsStore.delete(modelFile)
                modelFile.delete()
                getTempModelFile(context, modelId).delete()
                refreshTrigger.update { it + 1 }
            }
        }
    }

    private fun cachedLiteRtModel(model: AndroidLocalModel): LocalModelDefinition =
        toResolvedDefinition(
            model = model,
            options = savedLiteRtOptions(model),
        )

    private fun resolveLiteRtModel(model: AndroidLocalModel): LocalModelDefinition =
        toResolvedDefinition(
            model = model,
            options = savedOrReadLiteRtOptions(model),
        )

    private fun savedLiteRtOptions(model: AndroidLocalModel): LiteRtModelOptions {
        val modelFile = modelFile(model)
        val saved = if (modelFile != null && modelFile.exists()) {
            LiteRtModelOptionsStore.read(modelFile)
        } else {
            null
        }
        return saved ?: unavailableLiteRtOptions()
    }

    private fun savedOrReadLiteRtOptions(model: AndroidLocalModel): LiteRtModelOptions {
        val modelFile = modelFile(model)
        if (modelFile == null || !modelFile.exists()) {
            return unavailableLiteRtOptions()
        }
        return LiteRtModelOptionsStore.readOrLoad(modelFile)
    }

    private fun modelFile(model: AndroidLocalModel): File? {
        val fileName = model.fileName ?: return null
        return File(getModelsDirectory(context), fileName)
    }

    private fun unavailableLiteRtOptions(): LiteRtModelOptions =
        LiteRtModelOptions(
            supportsThinking = false,
            supportsVision = false,
        )

    private fun toResolvedDefinition(
        model: AndroidLocalModel,
        options: LiteRtModelOptions,
    ): LocalModelDefinition {
        val definition = model.toDefinition()
        return definition.copy(
            enableImage = options.supportsVision,
            supportedImageMimeTypes = if (options.supportsVision) {
                model.supportedImageMimeTypes
            } else {
                listOf()
            },
            maxImageCount = if (options.supportsVision) 1 else 0,
            supportsThinking = options.supportsThinking,
        )
    }

    private suspend fun resolveMlKitModel(model: AndroidLocalModel): LocalModelDefinition {
        val client = try {
            Generation.getClient(model.createMlKitGenerationConfig())
        } catch (_: Exception) {
            mlKitStatuses.update {
                it + (model.modelId to LocalModelState(LocalModelStatus.UNAVAILABLE))
            }
            return model.toDefinition()
        }

        return try {
            val state = try {
                client.toLocalModelState()
            } catch (_: Exception) {
                LocalModelState(LocalModelStatus.UNAVAILABLE)
            }
            mlKitStatuses.update { it + (model.modelId to state) }
            if (state.status == LocalModelStatus.UNAVAILABLE) {
                model.toDefinition()
            } else {
                val variant = requireNotNull(model.mlKitModelVariant)
                val baseModelName = try {
                    client.getBaseModelName()
                } catch (_: Exception) {
                    null
                }
                if (baseModelName == null) {
                    model.toDefinition()
                } else {
                    model.toDefinition(
                        resolvedDisplayName = "$baseModelName / ${variant.preferenceDisplayName}",
                    )
                }
            }
        } finally {
            client.close()
        }
    }

    private suspend fun refreshMlKitStatuses() {
        val states =
            AndroidLocalModels.entries
                .filter { it.providerId == LocalModelProviderId.MlKitPrompt }
                .associate { model ->
                    model.modelId to checkMlKitStatus(model)
                }
        mlKitStatuses.value = states
    }

    private suspend fun checkMlKitStatus(model: AndroidLocalModel): LocalModelState {
        return try {
            val client = Generation.getClient(model.createMlKitGenerationConfig())
            val state = try {
                client.toLocalModelState()
            } finally {
                client.close()
            }
            state
        } catch (_: Exception) {
            LocalModelState(status = LocalModelStatus.UNAVAILABLE)
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun GenerativeModel.toLocalModelState(): LocalModelState {
        val state = checkStatus().toLocalModelState()
        if (state.status != LocalModelStatus.DOWNLOADED) return state

        return if (isStructuredOutputFeatureAvailable()) {
            state
        } else {
            LocalModelState(
                status = LocalModelStatus.DOWNLOADED,
                unavailableReason = STRUCTURED_OUTPUT_UNAVAILABLE_REASON,
            )
        }
    }

    private fun Int.toLocalModelState(): LocalModelState =
        LocalModelState(
            status =
            when (this) {
                FeatureStatus.AVAILABLE -> LocalModelStatus.DOWNLOADED
                FeatureStatus.DOWNLOADABLE -> LocalModelStatus.NOT_DOWNLOADED
                FeatureStatus.DOWNLOADING -> LocalModelStatus.DOWNLOADING
                else -> LocalModelStatus.UNAVAILABLE
            },
        )

    private fun startMlKitDownload(model: AndroidLocalModel) {
        if (mlKitDownloadJobs.value[model.modelId]?.isActive == true) return

        val job = scope.launch {
            downloadMlKitModel(model)
        }
        mlKitDownloadJobs.update { it + (model.modelId to job) }
        job.invokeOnCompletion {
            mlKitDownloadJobs.update { jobs ->
                if (jobs[model.modelId] == job) jobs - model.modelId else jobs
            }
        }
    }

    private suspend fun cancelMlKitDownload(model: AndroidLocalModel) {
        mlKitDownloadJobs.value[model.modelId]?.cancelAndJoin()
        mlKitStatuses.update { it + (model.modelId to checkMlKitStatus(model)) }
    }

    private fun cancelLiteRtDownload(modelId: LocalModelId) {
        workManager.cancelUniqueWork(LocalModelDownloadWorker.getUniqueWorkName(modelId))
        getTempModelFile(context, modelId).delete()
        refreshTrigger.update { it + 1 }
    }

    private suspend fun downloadMlKitModel(model: AndroidLocalModel) {
        val client = try {
            Generation.getClient(model.createMlKitGenerationConfig())
        } catch (_: Exception) {
            mlKitStatuses.update { it + (model.modelId to LocalModelState(LocalModelStatus.UNAVAILABLE)) }
            return
        }

        var totalBytes = 0L
        try {
            client.download().collect { status ->
                when (status) {
                    is DownloadStatus.DownloadStarted -> {
                        totalBytes = status.bytesToDownload
                        mlKitStatuses.update {
                            it + (model.modelId to LocalModelState(LocalModelStatus.DOWNLOADING))
                        }
                    }

                    is DownloadStatus.DownloadProgress -> {
                        val progress =
                            if (totalBytes > 0) {
                                status.totalBytesDownloaded.toFloat() / totalBytes
                            } else {
                                null
                            }
                        mlKitStatuses.update {
                            it + (
                                model.modelId to LocalModelState(
                                    status = LocalModelStatus.DOWNLOADING,
                                    progress = progress,
                                )
                                )
                        }
                    }

                    is DownloadStatus.DownloadCompleted -> {
                        mlKitStatuses.update {
                            it + (model.modelId to client.toLocalModelState())
                        }
                    }

                    is DownloadStatus.DownloadFailed -> {
                        mlKitStatuses.update {
                            it + (model.modelId to LocalModelState(LocalModelStatus.NOT_DOWNLOADED))
                        }
                    }
                }
            }
        } catch (_: Exception) {
            mlKitStatuses.update {
                it + (model.modelId to LocalModelState(LocalModelStatus.NOT_DOWNLOADED))
            }
        } finally {
            client.close()
        }
    }

    private fun enqueueLiteRtModel(model: AndroidLocalModel) {
        val request =
            OneTimeWorkRequestBuilder<LocalModelDownloadWorker>()
                .setInputData(LocalModelDownloadWorker.createInputData(model.modelId))
                .build()
        workManager.enqueueUniqueWork(
            LocalModelDownloadWorker.getUniqueWorkName(model.modelId),
            ExistingWorkPolicy.KEEP,
            request,
        )
        refreshTrigger.update { it + 1 }
    }

    private fun createLiteRtState(
        modelId: LocalModelId,
        workInfos: List<WorkInfo>,
    ): LocalModelState {
        if (getModelFile(context, modelId).exists()) {
            return LocalModelState(status = LocalModelStatus.DOWNLOADED)
        }

        val runningWorkInfo =
            workInfos.firstOrNull { workInfo ->
                workInfo.state == WorkInfo.State.RUNNING ||
                    workInfo.state == WorkInfo.State.ENQUEUED ||
                    workInfo.state == WorkInfo.State.BLOCKED
            }
        if (runningWorkInfo != null) {
            return LocalModelState(
                status = LocalModelStatus.DOWNLOADING,
                progress = LocalModelDownloadWorker.getProgress(runningWorkInfo.progress),
            )
        }

        return LocalModelState(status = LocalModelStatus.NOT_DOWNLOADED)
    }

    private fun observeWorkInfos(
        uniqueWorkName: String,
    ): Flow<List<WorkInfo>> = callbackFlow {
        val liveData = workManager.getWorkInfosForUniqueWorkLiveData(uniqueWorkName)
        val observer = Observer<List<WorkInfo>> { workInfos ->
            trySend(workInfos.orEmpty())
        }
        liveData.observeForever(observer)
        awaitClose {
            liveData.removeObserver(observer)
        }
    }

    companion object {
        private const val STRUCTURED_OUTPUT_UNAVAILABLE_REASON =
            "この端末のGemini NanoではStructured Outputを利用できないため、有効化できません"

        internal fun getModelsDirectory(context: Context): File =
            File(context.filesDir, "models").apply {
                mkdirs()
            }

        internal fun getModelFile(context: Context, modelId: LocalModelId): File {
            val definition = requireNotNull(AndroidLocalModels.find(modelId)) {
                "Unknown modelId: ${modelId.value}"
            }
            val fileName = requireNotNull(definition.fileName) {
                "Model does not use a local file: ${modelId.value}"
            }
            return File(getModelsDirectory(context), fileName)
        }

        internal fun getTempModelFile(context: Context, modelId: LocalModelId): File =
            File(getModelsDirectory(context), "${getModelFile(context, modelId).name}.download")
    }
}
