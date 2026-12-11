package app.anots.android.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.anots.android.AnotsApp
import app.anots.android.AppContainer
import app.anots.android.session.Prefs
import app.anots.core.api.ApiException
import app.anots.core.api.NetworkException
import app.anots.core.auth.AccountService
import app.anots.core.sync.SyncEngine
import app.anots.core.sync.SyncReport
import app.anots.core.sync.asSyncApi
import app.anots.core.vault.ConflictResolver
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

enum class SyncPhase { IDLE, SYNCING, OFFLINE, ERROR, QUOTA, SIGNED_OUT }

data class SyncStatus(
    val phase: SyncPhase = SyncPhase.IDLE,
    val message: String? = null,
    val lastSuccessAt: Long? = null,
    val lastReport: SyncReport? = null,
)

/**
 * Runs the core [SyncEngine] (ciphertext only, works while the vault is locked) and resolves
 * conflict entries when the vault is unlocked. Scheduling uses WorkManager with network
 * constraints and exponential backoff, so offline edits are sent automatically later.
 */
class SyncManager(private val c: AppContainer) {
    private val engine = SyncEngine(c.api.asSyncApi(), c.store)
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    private var debounce: Job? = null

    init {
        c.scope.launch {
            val last = c.prefs.snapshot()[Prefs.K.lastSync]
            _status.update { it.copy(lastSuccessAt = last) }
        }
    }

    /** Called after local edits: coalesces bursts of saves into one sync. */
    fun requestSync(delayMs: Long = 1_500) {
        if (c.token == null) return
        debounce?.cancel()
        debounce = c.scope.launch {
            delay(delayMs)
            runCatching { syncNow() }
        }
    }

    /** Manual or background sync. Returns true on success. */
    suspend fun syncNow(): Boolean {
        if (c.token == null || c.session.sessionInvalid.value) {
            _status.update { it.copy(phase = SyncPhase.SIGNED_OUT, message = "Entre novamente para sincronizar.") }
            return false
        }
        _status.update { it.copy(phase = SyncPhase.SYNCING, message = null) }
        return try {
            var report = engine.sync()
            val lib = c.session.library
            if (lib != null && ConflictResolver(c.store, lib, c.defaultDeviceName()).resolve() > 0) report = engine.sync()
            val now = System.currentTimeMillis()
            c.prefs.set(Prefs.K.lastSync, now)
            val quota = report.blockedUploads > 0
            _status.value = SyncStatus(
                phase = if (quota) SyncPhase.QUOTA else SyncPhase.IDLE,
                message = if (quota) "Alguns anexos aguardam espaço na nuvem; continuam salvos neste aparelho." else null,
                lastSuccessAt = now,
                lastReport = report,
            )
            true
        } catch (e: NetworkException) {
            _status.update { it.copy(phase = SyncPhase.OFFLINE, message = AccountService.message(e)) }
            scheduleRetry()
            false
        } catch (e: ApiException) {
            val phase = when {
                e.status == 401 -> SyncPhase.SIGNED_OUT
                e.isQuota -> SyncPhase.QUOTA
                else -> SyncPhase.ERROR
            }
            _status.update { it.copy(phase = phase, message = AccountService.message(e)) }
            if (e.status >= 500 || e.status == 429) scheduleRetry()
            false
        } catch (e: Exception) {
            _status.update { it.copy(phase = SyncPhase.ERROR, message = "Falha na sincronização. Tentaremos novamente.") }
            scheduleRetry()
            false
        }
    }

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(c.context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun scheduleRetry() {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(30, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(c.context).enqueueUniqueWork(RETRY, ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelAll() {
        WorkManager.getInstance(c.context).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(c.context).cancelUniqueWork(RETRY)
        _status.value = SyncStatus(phase = SyncPhase.SIGNED_OUT)
    }

    companion object {
        private const val PERIODIC = "anots-sync-periodic"
        private const val RETRY = "anots-sync-retry"
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AnotsApp).container
        container.session.ready.await()
        if (container.token == null) return Result.success()
        return if (container.sync.syncNow()) {
            Result.success()
        } else if (container.sync.status.value.phase in setOf(SyncPhase.OFFLINE, SyncPhase.ERROR)) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
