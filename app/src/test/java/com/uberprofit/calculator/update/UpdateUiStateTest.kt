package com.uberprofit.calculator.update

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class UpdateUiStateTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private val manifest = UpdateManifest(
        12L, "1.0.2",
        "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2.apk",
        "a".repeat(64), 1024L, "Notas <literal> & mejoras"
    )

    private class FakeGateway(
        var fetchHandler: suspend (Long) -> UpdateFetchResult = { UpdateFetchResult.NoUpdate(10L, 10L) },
        var downloadHandler: suspend (UpdateManifest, (Long, Long) -> Unit) -> File = { _, _ -> error("unused") },
        var prepareHandler: suspend (File, UpdateManifest) -> UpdateInstallStep = { _, _ -> UpdateInstallStep.ReadyToInstall(null) }
    ) : UpdateGateway {
        val fetchCount = AtomicInteger(0)
        val downloadCount = AtomicInteger(0)
        val prepareCount = AtomicInteger(0)
        override suspend fun fetchManifest(currentVersionCode: Long): UpdateFetchResult {
            fetchCount.incrementAndGet(); return fetchHandler(currentVersionCode)
        }
        override suspend fun downloadApk(manifest: UpdateManifest, onProgress: (Long, Long) -> Unit): File {
            downloadCount.incrementAndGet(); return downloadHandler(manifest, onProgress)
        }
        override suspend fun prepareInstall(apkFile: File, manifest: UpdateManifest): UpdateInstallStep {
            prepareCount.incrementAndGet(); return prepareHandler(apkFile, manifest)
        }
    }

    @Test fun transitionsThroughAllFetchTerminalStatesAndRestoresButton() = runBlocking {
        val gw = FakeGateway()
        val c = UpdateUiController(this, 10L, gw)
        assertEquals(UpdateUiState.Idle, c.state.value); assertFalse(c.state.value.isActiveFlow)

        assertTrue(c.startCheck()); yield()
        assertTrue(c.state.value is UpdateUiState.UpToDate); assertFalse(c.state.value.isActiveFlow)
        c.dismissTerminalState(); assertEquals(UpdateUiState.Idle, c.state.value)

        gw.fetchHandler = { UpdateFetchResult.Unavailable("404") }
        assertTrue(c.startCheck()); yield(); assertTrue(c.state.value is UpdateUiState.Unavailable)

        gw.fetchHandler = { UpdateFetchResult.Invalid("bad json") }
        assertTrue(c.startCheck()); yield(); assertTrue(c.state.value is UpdateUiState.Invalid)

        gw.fetchHandler = { throw IOException("offline") }
        assertTrue(c.startCheck()); yield(); assertTrue(c.state.value is UpdateUiState.NetworkError)
    }

    @Test fun preventsConcurrentChecksAndDownloadsAndCancelsCleanlyToIdle() = runBlocking {
        val releaseFetch = CompletableDeferred<UpdateFetchResult>()
        val releaseDownload = CompletableDeferred<File>()
        val apkFile = tempFolder.newFile("danub.apk")
        val gw = FakeGateway(
            fetchHandler = { releaseFetch.await() },
            downloadHandler = { _, p -> p(512L, 1024L); releaseDownload.await() }
        )
        val c = UpdateUiController(this, 10L, gw)

        assertTrue(c.startCheck()); assertFalse(c.startCheck()); yield(); assertFalse(c.startCheck())
        assertTrue(c.state.value is UpdateUiState.Checking); assertTrue(c.state.value.isActiveFlow)
        c.cancel()
        assertEquals(UpdateUiState.Idle, c.state.value); assertFalse(c.state.value.isActiveFlow); assertEquals(1, gw.fetchCount.get())

        gw.fetchHandler = { UpdateFetchResult.UpdateAvailable(manifest) }
        assertTrue(c.startCheck()); yield()
        assertEquals(UpdateUiState.UpdateAvailable(manifest), c.state.value); assertFalse(c.startCheck())

        assertTrue(c.startDownload()); assertFalse(c.startDownload()); yield(); assertFalse(c.startDownload())
        assertTrue(c.state.value is UpdateUiState.Downloading)
        c.cancel()
        assertEquals(UpdateUiState.Idle, c.state.value); assertFalse(c.state.value.isActiveFlow)
        assertEquals(1, gw.downloadCount.get()); assertTrue(apkFile.exists())
    }

    @Test fun automaticCheckIsSilentUnlessAnUpdateIsAvailable() = runBlocking {
        val gw = FakeGateway()
        val c = UpdateUiController(this, 10L, gw)
        val pendingFetch = CompletableDeferred<UpdateFetchResult>()
        gw.fetchHandler = { pendingFetch.await() }

        assertTrue(c.startAutomaticCheck())
        assertEquals(UpdateUiState.Checking(automatic = true), c.state.value)
        assertFalse(c.startAutomaticCheck())
        assertFalse(c.startCheck())
        pendingFetch.complete(UpdateFetchResult.NoUpdate(10L, 10L))
        yield()
        assertEquals(UpdateUiState.Idle, c.state.value)

        gw.fetchHandler = { UpdateFetchResult.Unavailable("404") }
        assertTrue(c.startAutomaticCheck()); yield()
        assertEquals(UpdateUiState.Idle, c.state.value)

        gw.fetchHandler = { UpdateFetchResult.Invalid("bad json") }
        assertTrue(c.startAutomaticCheck()); yield()
        assertEquals(UpdateUiState.Idle, c.state.value)

        gw.fetchHandler = { throw IOException("offline") }
        assertTrue(c.startAutomaticCheck()); yield()
        assertEquals(UpdateUiState.Idle, c.state.value)

        gw.fetchHandler = { UpdateFetchResult.UpdateAvailable(manifest) }
        assertTrue(c.startAutomaticCheck()); yield()
        assertEquals(UpdateUiState.UpdateAvailable(manifest), c.state.value)
        assertFalse(c.startAutomaticCheck())
    }

    @Test fun revalidatesOnPermissionReturnWithoutLoopOrAutoInstallAndKeepsApkOnLaunch() = runBlocking {
        val apkFile = tempFolder.newFile("verified.apk")
        var allowInstall = false
        val gw = FakeGateway(
            fetchHandler = { UpdateFetchResult.UpdateAvailable(manifest) },
            downloadHandler = { _, _ -> apkFile },
            prepareHandler = { _, _ -> if (allowInstall) UpdateInstallStep.ReadyToInstall(null) else UpdateInstallStep.PermissionRequired(null) }
        )
        val c = UpdateUiController(this, 10L, gw)
        assertFalse(c.onPermissionSettingsReturned()); assertEquals(0, gw.prepareCount.get())

        assertTrue(c.startCheck()); yield(); assertTrue(c.startDownload()); yield()
        assertFalse((c.state.value as UpdateUiState.PermissionRequired).retryAfterDenial); assertEquals(1, gw.prepareCount.get())

        assertTrue(c.markLaunchingSettings()); assertEquals(UpdateUiState.AwaitingPermissionReturn, c.state.value)
        assertTrue(c.onPermissionSettingsReturned()); yield()
        assertTrue((c.state.value as UpdateUiState.PermissionRequired).retryAfterDenial); assertEquals(2, gw.prepareCount.get())

        allowInstall = true
        assertTrue(c.markLaunchingSettings()); assertTrue(c.onPermissionSettingsReturned()); yield()
        assertEquals(apkFile, (c.state.value as UpdateUiState.ReadyToInstall).apkFile); assertEquals(3, gw.prepareCount.get())
        assertFalse(c.onPermissionSettingsReturned())

        c.onInstallerLaunched()
        assertTrue(c.state.value is UpdateUiState.InstallerLaunched); assertFalse(c.state.value.isActiveFlow); assertTrue(apkFile.exists())
    }
}
