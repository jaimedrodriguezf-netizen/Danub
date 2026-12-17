package com.danub.v2.ui.update

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.danub.v2.BuildConfig
import com.danub.v2.update.AndroidUpdateGateway
import com.danub.v2.update.UpdateUiController
import com.danub.v2.update.UpdateUiState
import kotlinx.coroutines.flow.StateFlow

class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = UpdateUiController(
        scope = viewModelScope,
        currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
        gateway = AndroidUpdateGateway(application)
    )

    val state: StateFlow<UpdateUiState> = controller.state

    fun checkForUpdates(): Boolean = controller.startCheck()

    /**
     * Silent foreground check: only surfaces a dialog when a newer version exists.
     */
    fun autoCheckIfIdle(): Boolean =
        if (state.value is UpdateUiState.Idle) controller.startAutomaticCheck() else false

    fun startDownload(): Boolean = controller.startDownload()

    fun cancel() = controller.cancel()

    fun dismissTerminalState() = controller.dismissTerminalState()

    fun markLaunchingSettings(): Boolean = controller.markLaunchingSettings()

    fun onPermissionSettingsReturned(): Boolean = controller.onPermissionSettingsReturned()

    fun onInstallerLaunched() = controller.onInstallerLaunched()

    fun onLaunchFailed(message: String) = controller.onLaunchFailed(message)

    override fun onCleared() {
        controller.onHostDestroyed()
        super.onCleared()
    }
}
