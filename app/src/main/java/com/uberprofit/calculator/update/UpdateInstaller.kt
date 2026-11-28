package com.uberprofit.calculator.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException

sealed interface UpdateInstallResult {
    data class ReadyToInstall(val installIntent: Intent) : UpdateInstallResult
    data class PermissionRequired(val settingsIntent: Intent) : UpdateInstallResult
    data class Rejected(val reason: String) : UpdateInstallResult
}

/**
 * Android pre-install verification and explicit system-installer handoff bridge.
 * Does not launch Activities, install silently, or delete [apkFile]; final APK signature/integrity
 * verification is enforced by the Android system installer.
 */
class UpdateInstaller(private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {

    suspend fun prepareInstall(context: Context, apkFile: File, manifest: UpdateManifest): UpdateInstallResult {
        val appContext = context.applicationContext
        return withContext(ioDispatcher) {
            try {
                UpdateApkPolicy.validateManifestForInstall(manifest)
                    ?.let { return@withContext UpdateInstallResult.Rejected(it) }
                val loc = UpdateApkPolicy.validateApkFileLocation(apkFile, updatesDirectory(appContext))
                if (loc is ApkPolicyResult.Rejected) return@withContext UpdateInstallResult.Rejected(loc.reason)

                val canonicalApk = apkFile.canonicalFile
                val hash = UpdateApkPolicy.verifyApkBytesAndSha256(
                    canonicalApk, manifest.sizeBytes, manifest.sha256
                ) { coroutineContext.ensureActive() }
                if (hash is ApkPolicyResult.Rejected) return@withContext UpdateInstallResult.Rejected(hash.reason)

                val pm = appContext.packageManager
                val installedInfo = queryInstalledInfo(pm, appContext.packageName)
                val installed = InstalledAppMetadata(
                    installedInfo.packageName ?: "", versionCodeOf(installedInfo), extractSigners(installedInfo)
                )
                val downloaded = queryArchiveInfo(pm, canonicalApk.path)?.let { info ->
                    DownloadedApkMetadata(info.packageName, versionCodeOf(info), info.versionName, extractSigners(info))
                }
                val verdict = UpdateApkPolicy.evaluateMetadata(appContext.packageName, manifest, installed, downloaded)
                if (verdict is ApkPolicyResult.Rejected) return@withContext UpdateInstallResult.Rejected(verdict.reason)

                if (!pm.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${appContext.packageName}"))
                    return@withContext UpdateInstallResult.PermissionRequired(settingsIntent)
                }

                val contentUri = FileProvider.getUriForFile(appContext, fileProviderAuthority(appContext), canonicalApk)
                if (contentUri.scheme != "content") return@withContext UpdateInstallResult.Rejected("Installer URI must use content:// scheme")
                val installIntent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(contentUri, APK_MIME_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                UpdateInstallResult.ReadyToInstall(installIntent)
            } catch (e: CancellationException) {
                throw e
            } catch (_: PackageManager.NameNotFoundException) {
                UpdateInstallResult.Rejected("Installed package metadata unavailable")
            } catch (e: IOException) {
                UpdateInstallResult.Rejected(e.message ?: "Unable to verify APK file")
            } catch (e: SecurityException) {
                UpdateInstallResult.Rejected(e.message ?: "Package metadata query denied")
            } catch (e: IllegalArgumentException) {
                UpdateInstallResult.Rejected(e.message ?: "Invalid FileProvider APK path")
            }
        }
    }

    private fun queryInstalledInfo(pm: PackageManager, packageName: String): PackageInfo = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
            @Suppress("DEPRECATION") pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        else -> @Suppress("DEPRECATION") pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    }

    private fun queryArchiveInfo(pm: PackageManager, archivePath: String): PackageInfo? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
            @Suppress("DEPRECATION") pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
        else -> @Suppress("DEPRECATION") pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNATURES)
    }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()

    private fun extractSigners(info: PackageInfo): Set<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val s = info.signingInfo ?: return emptySet()
            return UpdateApkPolicy.selectCurrentSignersApi28(
                s.hasMultipleSigners(),
                s.apkContentsSigners?.map { it?.toByteArray() },
                s.signingCertificateHistory?.map { it?.toByteArray() }
            )
        }
        @Suppress("DEPRECATION")
        return UpdateApkPolicy.normalizeCertDigests(info.signatures?.map { it?.toByteArray() })
    }

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        fun updatesDirectory(context: Context): File = File(context.applicationContext.cacheDir, UpdateApkPolicy.UPDATES_DIR_NAME)
        fun fileProviderAuthority(context: Context): String = "${context.applicationContext.packageName}.updates"
    }
}
