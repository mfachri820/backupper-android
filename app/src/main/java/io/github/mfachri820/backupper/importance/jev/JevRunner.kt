package io.github.mfachri820.backupper.importance.jev

import android.content.Context
import io.github.mfachri820.backupper.data.AppLog
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.data.di.ApplicationScope
import io.github.mfachri820.backupper.importance.FeatureContextFactory
import io.github.mfachri820.backupper.importance.Reason
import io.github.mfachri820.backupper.importance.RuleBasedClassifier
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.ScanState
import java.util.concurrent.atomic.AtomicInteger
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class JevProgress(val done: Int, val total: Int, val running: Boolean, val error: String? = null)

/**
 * The composite classifier at work (brief 6.2/6.4): the rules have already scored every file;
 * Jev is asked only about files the rules are unsure about (or that the user sent with
 * "Ask Jev"), one file per request, at most 4 in flight. Safety overrides are applied to Jev's
 * answers, learned user patterns last. Verdicts are cached; failures leave the rules' verdict.
 */
@Singleton
class JevRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: JevSettingsRepository,
    private val verdictDao: VerdictDao,
    private val fileDao: FileDao,
    private val features: FeatureContextFactory,
    private val rules: RuleBasedClassifier,
    private val scanner: FileScanner,
    @ApplicationScope private val appScope: CoroutineScope,
) {
    private val _progress = MutableStateFlow<JevProgress?>(null)
    val progress: StateFlow<JevProgress?> = _progress.asStateFlow()

    /** Schedules a pass after each analysis while Jev is enabled. Called once at app start. */
    fun startAutoScheduling() {
        appScope.launch {
            scanner.state.filterIsInstance<ScanState.Done>().collect {
                if (settings.current().let { s -> s.enabled && s.hasKey }) schedule(null)
            }
        }
    }

    /** [fileIds] = "Ask Jev" on a group (forces those files); null = all uncertain files. */
    suspend fun schedule(fileIds: LongArray?) {
        val s = settings.current()
        if (!s.enabled || !s.hasKey) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (s.onlyOnWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(s.onlyWhileCharging)
            .build()
        val request = OneTimeWorkRequestBuilder<JevWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(JevWorker.KEY_IDS to (fileIds?.take(MAX_ASK)?.toLongArray() ?: LongArray(0))))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            JevWorker.UNIQUE,
            if (fileIds != null) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Returns false if it should be retried later (e.g. stopped, network). */
    suspend fun run(fileIds: LongArray?): Boolean = coroutineScope {
        val s = settings.current()
        val key = settings.apiKey()
        if (!s.enabled || key == null) return@coroutineScope true
        val client = JevClient(JevClient.defaultHttpClient(), s.baseUrl, key)
        val (ctx, _) = features.build()
        val todo: List<FileEntity> = if (fileIds != null && fileIds.isNotEmpty()) {
            fileIds.toList().chunked(900).flatMap { fileDao.byIds(it) }
        } else {
            verdictDao.uncertainFiles(s.askBelowConfidence)
        }.filter { Volumes.isPhone(it.volumeId) } // importance is judged for phone files only
        _progress.value = JevProgress(0, todo.size, running = true)
        val done = AtomicInteger(0)
        val permits = Semaphore(CONCURRENCY)
        var authFailed = false
        val results = todo.map { f ->
            async {
                permits.withPermit {
                    if (authFailed) return@withPermit false
                    val ok = try {
                        val featuresOf = ctx.features(f)
                        val rulesVerdict = rules.classifyNow(featuresOf)
                        val answers = JevProtocol.parseAnswers(client.ask(JevProtocol.buildRequest(s.model, featuresOf, s.sendFileNames)))
                        val v = ctx.applyLearning(
                            f,
                            JevProtocol.toVerdict(answers, featuresOf, s.thresholds, "${RuleBasedClassifier.ENGINE_VERSION}+jev:${answers.model}", rulesVerdict.reasons),
                        )
                        verdictDao.upsert(
                            listOf(
                                VerdictEntity(
                                    fileId = f.id, label = v.label, importance = v.importance, category = v.category,
                                    confidence = v.confidence, reasons = Reason.encodeAll(v.reasons), source = v.source,
                                    engineVersion = v.engineVersion, fileSize = f.sizeBytes, fileModifiedAt = f.modifiedAt,
                                    computedAt = System.currentTimeMillis(),
                                ),
                            ),
                        )
                        true
                    } catch (e: JevHttpException) {
                        if (e.code == 401) authFailed = true
                        AppLog.w(TAG, "Jev request failed: ${e.code}")
                        false
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        AppLog.w(TAG, "Jev request failed: ${e.javaClass.simpleName}")
                        false
                    }
                    val n = done.incrementAndGet()
                    _progress.value = JevProgress(n, todo.size, running = true)
                    ok
                }
            }
        }.awaitAll()
        val failed = results.count { !it }
        _progress.value = JevProgress(done.get(), todo.size, running = false, error = when {
            authFailed -> "key"
            failed > 0 -> "$failed"
            else -> null
        })
        !authFailed && failed < todo.size || todo.isEmpty()
    }

    companion object {
        private const val TAG = "Jev"
        const val CONCURRENCY = 4
        const val MAX_ASK = 1000
    }
}

@HiltWorker
class JevWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val runner: JevRunner,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ids = inputData.getLongArray(KEY_IDS)?.takeIf { it.isNotEmpty() }
        val ok = runner.run(ids)
        return if (ok || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        const val KEY_IDS = "ids"
        const val UNIQUE = "jev-classify"
    }
}
