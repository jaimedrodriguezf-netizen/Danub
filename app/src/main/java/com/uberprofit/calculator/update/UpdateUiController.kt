package com.uberprofit.calculator.update

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.IOException

sealed interface UpdateInstallStep {
    data class ReadyToInstall(val intent: Intent?) : UpdateInstallStep
    data class PermissionRequired(val intent: Intent?) : UpdateInstallStep
    data class Rejected(val reason: String) : UpdateInstallStep
}

interface UpdateGateway {
    suspend fun fetchManifest(currentVersionCode: Long): UpdateFetchResult
    suspend fun downloadApk(manifest: UpdateManifest, onProgress: (Long, Long) -> Unit): File
    suspend fun prepareInstall(apkFile: File, manifest: UpdateManifest): UpdateInstallStep
}

class AndroidUpdateGateway(
    context: Context,
    private val downloader: UpdateDownloader = UpdateDownloader(),
    private val installer: UpdateInstaller = UpdateInstaller()
) : UpdateGateway {
    private val appContext = context.applicationContext
    override suspend fun fetchManifest(currentVersionCode: Long) = downloader.fetchManifest(currentVersionCode)
    override suspend fun downloadApk(manifest: UpdateManifest, onProgress: (Long, Long) -> Unit) =
        downloader.download(manifest, UpdateInstaller.updatesDirectory(appContext), onProgress)
    override suspend fun prepareInstall(apkFile: File, manifest: UpdateManifest): UpdateInstallStep =
        when (val res = installer.prepareInstall(appContext, apkFile, manifest)) {
            is UpdateInstallResult.ReadyToInstall -> UpdateInstallStep.ReadyToInstall(res.installIntent)
            is UpdateInstallResult.PermissionRequired -> UpdateInstallStep.PermissionRequired(res.settingsIntent)
            is UpdateInstallResult.Rejected -> UpdateInstallStep.Rejected(res.reason)
        }
}

class UpdateUiController(
    private val scope: CoroutineScope,
    private val currentVersionCode: Long,
    private val gateway: UpdateGateway
) {
    private data class PendingSession(val manifest: UpdateManifest, val apkFile: File)
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private var activeJob: Job? = null
    private var pending: PendingSession? = null

    fun startCheck(): Boolean = startCheckInternal(automatic = false)

    /**
     * Foreground check triggered whenever Danub is opened. It stays silent for every outcome
     * except a newer version, which is shown through the existing in-app UpdateAvailable dialog.
     */
    fun startAutomaticCheck(): Boolean = startCheckInternal(automatic = true)

    private fun startCheckInternal(automatic: Boolean): Boolean {
        if (_state.value.isActiveFlow || activeJob?.isActive == true) return false
        clearPending(deleteApk = true)
        _state.value = UpdateUiState.Checking(automatic = automatic)
        launchTracked(silentOnError = automatic) { job ->
            val next = when (val res = gateway.fetchManifest(currentVersionCode)) {
                is UpdateFetchResult.UpdateAvailable -> UpdateUiState.UpdateAvailable(res.manifest)
                is UpdateFetchResult.NoUpdate -> if (automatic) UpdateUiState.Idle
                    else UpdateUiState.UpToDate(res.currentVersionCode, res.remoteVersionCode)
                is UpdateFetchResult.Unavailable -> if (automatic) UpdateUiState.Idle
                    else UpdateUiState.Unavailable(res.reason)
                is UpdateFetchResult.Invalid -> if (automatic) UpdateUiState.Idle
                    else UpdateUiState.Invalid(res.reason)
            }
            if (activeJob === job) _state.value = next
        }
        return true
    }

    fun startDownload(): Boolean {
        val manifest = (_state.value as? UpdateUiState.UpdateAvailable)?.manifest ?: return false
        if (activeJob?.isActive == true) return false
        _state.value = UpdateUiState.Downloading(manifest, 0L, manifest.sizeBytes)
        launchTracked(deletePendingOnError = true) { job ->
            val apkFile = gateway.downloadApk(manifest) { read, total ->
                _state.update { cur -> if (activeJob === job && cur is UpdateUiState.Downloading) cur.copy(bytesRead = read, totalBytes = total) else cur }
            }
            if (activeJob !== job) return@launchTracked
            pending = PendingSession(manifest, apkFile)
            _state.value = UpdateUiState.Verifying(manifest)
            val step = gateway.prepareInstall(apkFile, manifest)
            if (activeJob === job) applyInstallStep(manifest, apkFile, step, retryAfterDenial = false)
        }
        return true
    }

    fun markLaunchingSettings(): Boolean {
        if (_state.value !is UpdateUiState.PermissionRequired || pending == null) return false
        _state.value = UpdateUiState.AwaitingPermissionReturn
        return true
    }

    fun onPermissionSettingsReturned(): Boolean {
        val session = pending ?: return false
        if (_state.value !is UpdateUiState.AwaitingPermissionReturn || activeJob?.isActive == true) return false
        _state.value = UpdateUiState.Verifying(session.manifest)
        launchTracked(deletePendingOnError = true, rejectOnError = true) { job ->
            val step = gateway.prepareInstall(session.apkFile, session.manifest)
            if (activeJob === job) applyInstallStep(session.manifest, session.apkFile, step, retryAfterDenial = true)
        }
        return true
    }

    fun onInstallerLaunched() {
        val ready = _state.value as? UpdateUiState.ReadyToInstall ?: return
        pending = null // Keep APK file available while system installer reads content URI.
        _state.value = UpdateUiState.InstallerLaunched(ready.manifest.versionName)
    }

    fun onLaunchFailed(message: String) { clearPending(deleteApk = true); _state.value = UpdateUiState.InstallRejected(message) }
    fun dismissTerminalState() { if (!_state.value.isActiveFlow) _state.value = UpdateUiState.Idle }
    fun cancel() { activeJob.also { activeJob = null }?.cancel(); clearPending(deleteApk = true); _state.value = UpdateUiState.Idle }
    fun onHostDestroyed() {
        val keepApk = _state.value is UpdateUiState.InstallerLaunched
        activeJob.also { activeJob = null }?.cancel()
        clearPending(deleteApk = !keepApk)
        _state.value = UpdateUiState.Idle
    }

    private fun launchTracked(
        deletePendingOnError: Boolean = false,
        rejectOnError: Boolean = false,
        silentOnError: Boolean = false,
        block: suspend (Job) -> Unit
    ) {
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block(job)
            } catch (e: CancellationException) {
                if (activeJob === job) { clearPending(deleteApk = true); _state.value = UpdateUiState.Idle }
                throw e
            } catch (e: Exception) {
                if (activeJob === job) {
                    if (deletePendingOnError) clearPending(deleteApk = true)
                    val msg = (e as? IOException)?.message ?: e.message ?: "Error inesperado"
                    _state.value = when {
                        silentOnError -> UpdateUiState.Idle
                        rejectOnError -> UpdateUiState.InstallRejected(msg)
                        else -> UpdateUiState.NetworkError(msg)
                    }
                }
            } finally {
                if (activeJob === job) activeJob = null
            }
        }
        activeJob = job; job.start()
    }

    private fun applyInstallStep(manifest: UpdateManifest, apkFile: File, step: UpdateInstallStep, retryAfterDenial: Boolean) {
        _state.value = when (step) {
            is UpdateInstallStep.ReadyToInstall -> UpdateUiState.ReadyToInstall(manifest, apkFile, step.intent)
            is UpdateInstallStep.PermissionRequired -> UpdateUiState.PermissionRequired(manifest, apkFile, step.intent, retryAfterDenial)
            is UpdateInstallStep.Rejected -> { clearPending(deleteApk = true); UpdateUiState.InstallRejected(step.reason) }
        }
    }

    private fun clearPending(deleteApk: Boolean) {
        val session = pending; pending = null
        if (deleteApk && session != null && session.apkFile.isFile) runCatching { session.apkFile.delete() }
    }
}
