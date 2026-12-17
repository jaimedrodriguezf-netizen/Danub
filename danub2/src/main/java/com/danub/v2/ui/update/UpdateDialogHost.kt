package com.danub.v2.ui.update

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danub.v2.update.UpdateUiState
import java.util.Locale

@Composable
fun UpdateDialogHost(viewModel: UpdateViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onPermissionSettingsReturned()
    }

    fun launchSettings(intent: Intent) {
        if (!viewModel.markLaunchingSettings()) return
        try {
            settingsLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            viewModel.onLaunchFailed("No se pudieron abrir los ajustes de instalación")
        } catch (e: SecurityException) {
            viewModel.onLaunchFailed(e.message ?: "No se pudieron abrir los ajustes de instalación")
        }
    }

    fun launchInstaller(intent: Intent) {
        try {
            context.startActivity(intent)
            viewModel.onInstallerLaunched()
        } catch (_: ActivityNotFoundException) {
            viewModel.onLaunchFailed("No se encontró el instalador del sistema")
        } catch (e: SecurityException) {
            viewModel.onLaunchFailed(e.message ?: "Permiso denegado para abrir el instalador")
        }
    }

    when (val current = state) {
        is UpdateUiState.UpdateAvailable -> AlertDialog(
            onDismissRequest = { viewModel.cancel() },
            title = { Text("Actualización disponible") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Versión ${current.manifest.versionName} (${current.manifest.versionCode})")
                    if (current.manifest.releaseNotes.isNotBlank()) {
                        Text(
                            text = current.manifest.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.startDownload() }) { Text("Actualizar") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancel() }) { Text("Más tarde") }
            }
        )

        is UpdateUiState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Descargando actualización") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(
                        progress = { current.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "${current.progressPercent}% · " +
                            "${formatBytes(current.bytesRead)} de ${formatBytes(current.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.cancel() }) { Text("Cancelar") }
            }
        )

        is UpdateUiState.Verifying -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Verificando actualización") },
            text = { Text("Verificando integridad, firma y versión del APK...") },
            confirmButton = {
                TextButton(onClick = { viewModel.cancel() }) { Text("Cancelar") }
            }
        )

        is UpdateUiState.PermissionRequired -> {
            val settingsIntent = current.settingsIntent
            AlertDialog(
                onDismissRequest = { viewModel.cancel() },
                title = { Text("Permiso requerido") },
                text = {
                    Text(
                        if (current.retryAfterDenial) {
                            "El permiso para instalar apps desconocidas sigue desactivado. " +
                                "Actívalo en Ajustes para continuar."
                        } else {
                            "Para instalar la actualización, habilita \"Instalar apps desconocidas\" " +
                                "para Danub 2 en Ajustes."
                        }
                    )
                },
                confirmButton = {
                    if (settingsIntent != null) {
                        TextButton(onClick = { launchSettings(settingsIntent) }) {
                            Text(if (current.retryAfterDenial) "Reintentar" else "Abrir ajustes")
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.cancel() }) { Text("Cancelar") }
                }
            )
        }

        is UpdateUiState.ReadyToInstall -> {
            val installIntent = current.installIntent
            AlertDialog(
                onDismissRequest = { viewModel.cancel() },
                title = { Text("Instalar actualización") },
                text = {
                    Text(
                        "El APK fue verificado. Se abrirá el instalador del sistema para " +
                            "instalar la versión ${current.manifest.versionName}."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (installIntent != null) {
                                launchInstaller(installIntent)
                            } else {
                                viewModel.onLaunchFailed("El instalador del sistema no está disponible")
                            }
                        }
                    ) { Text("Instalar") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.cancel() }) { Text("Cancelar") }
                }
            )
        }

        is UpdateUiState.InstallRejected -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("No se pudo instalar") },
            text = { Text(current.reason) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Cerrar") }
            }
        )

        is UpdateUiState.InstallerLaunched -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("Instalador del sistema abierto") },
            text = {
                Text(
                    "Sigue los pasos del instalador para actualizar a la versión " +
                        "${current.versionName}. Al volver, Danub 2 quedará actualizado."
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Aceptar") }
            }
        )

        is UpdateUiState.UpToDate -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("Estás al día") },
            text = {
                Text(
                    "Tienes la última versión (código ${current.currentVersionCode}, " +
                        "remota ${current.remoteVersionCode})."
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Aceptar") }
            }
        )

        is UpdateUiState.Unavailable -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("Actualizaciones no disponibles") },
            text = { Text(current.reason) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Aceptar") }
            }
        )

        is UpdateUiState.Invalid -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("Respuesta de actualización inválida") },
            text = { Text(current.reason) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Aceptar") }
            }
        )

        is UpdateUiState.NetworkError -> AlertDialog(
            onDismissRequest = { viewModel.dismissTerminalState() },
            title = { Text("Error de actualización") },
            text = { Text(current.message) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissTerminalState() }) { Text("Aceptar") }
            }
        )

        UpdateUiState.Idle,
        is UpdateUiState.Checking,
        UpdateUiState.AwaitingPermissionReturn -> Unit
    }
}

private fun formatBytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
