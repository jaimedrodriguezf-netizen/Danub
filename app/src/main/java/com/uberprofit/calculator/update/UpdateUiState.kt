package com.uberprofit.calculator.update

import android.content.Intent
import java.io.File

sealed interface UpdateUiState {
    val isBusy: Boolean get() = false
    val isActiveFlow: Boolean get() = isBusy

    data object Idle : UpdateUiState
    data class Checking(val automatic: Boolean = false) : UpdateUiState { override val isBusy = true }
    data class UpToDate(val currentVersionCode: Long, val remoteVersionCode: Long) : UpdateUiState
    data class Unavailable(val reason: String) : UpdateUiState
    data class Invalid(val reason: String) : UpdateUiState
    data class NetworkError(val message: String) : UpdateUiState
    data class UpdateAvailable(val manifest: UpdateManifest) : UpdateUiState { override val isActiveFlow = true }
    data class Downloading(val manifest: UpdateManifest, val bytesRead: Long, val totalBytes: Long) : UpdateUiState {
        override val isBusy = true
        val progressPercent: Int get() = if (totalBytes > 0L) ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
    }
    data class Verifying(val manifest: UpdateManifest) : UpdateUiState { override val isBusy = true }
    data class PermissionRequired(
        val manifest: UpdateManifest, val apkFile: File, val settingsIntent: Intent?, val retryAfterDenial: Boolean = false
    ) : UpdateUiState { override val isActiveFlow = true }
    data object AwaitingPermissionReturn : UpdateUiState { override val isBusy = true }
    data class ReadyToInstall(val manifest: UpdateManifest, val apkFile: File, val installIntent: Intent?) : UpdateUiState {
        override val isActiveFlow = true
    }
    data class InstallRejected(val reason: String) : UpdateUiState
    data class InstallerLaunched(val versionName: String) : UpdateUiState
}
