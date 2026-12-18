package com.danub.v2.ui.home

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.danub.v2.BuildConfig
import com.danub.v2.service.DanubAccessibilityService
import com.danub.v2.service.ScreenOcrService
import com.danub.v2.update.UpdateUiState
import com.danub.v2.ui.update.UpdateViewModel

private data class RoadmapStage(
    val title: String,
    val state: String
)

private val roadmap = listOf(
    RoadmapStage("Base", "Listo"),
    RoadmapStage("Dominio de ofertas", "Listo"),
    RoadmapStage("Evaluador manual", "Listo"),
    RoadmapStage("Lectura + HUD", "En desarrollo"),
    RoadmapStage("Ciclo de viaje", "Próximamente"),
    RoadmapStage("Historial, sincronización y analítica", "Próximamente")
)

@Composable
fun HomeScreen(
    updateViewModel: UpdateViewModel,
    onOpenEvaluator: () -> Unit,
    onOpenReadingTest: () -> Unit
) {
    val context = LocalContext.current
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val isManualChecking = updateState is UpdateUiState.Checking && !(updateState as UpdateUiState.Checking).automatic

    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val overlayGranted = remember(permissionTick) { Settings.canDrawOverlays(context) }
    val accessibilityEnabled = remember(permissionTick) { isAccessibilityServiceEnabled(context) }
    val ocrRunning = remember(permissionTick) { ScreenOcrService.isRunning }

    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenOcrService.start(context, result.resultCode, data)
        }
        Handler(Looper.getMainLooper()).postDelayed({ permissionTick++ }, 800)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Danub 2",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Base modular lista",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Versión ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = onOpenEvaluator,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Evaluar oferta manual")
        }

        Spacer(Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Asistente automático",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                StatusLine("Ventana flotante", overlayGranted)
                StatusLine("Accesibilidad", accessibilityEnabled)
                StatusLine("Lectura de pantalla", ocrRunning)

                if (!overlayGranted) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Permiso de ventana flotante")
                    }
                }
                if (!accessibilityEnabled) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Activar accesibilidad")
                    }
                }
                if (!ocrRunning) {
                    Button(
                        onClick = {
                            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            runCatching { projectionLauncher.launch(manager.createScreenCaptureIntent()) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Activar lectura de pantalla")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            ScreenOcrService.stop(context)
                            Handler(Looper.getMainLooper()).postDelayed({ permissionTick++ }, 500)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Detener lectura de pantalla")
                    }
                }
                OutlinedButton(
                    onClick = onOpenReadingTest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Probar lectura")
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = { updateViewModel.checkForUpdates() },
            enabled = !updateState.isBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isManualChecking) "Buscando actualizaciones..." else "Buscar actualizaciones")
        }

        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            roadmap.forEach { stage -> RoadmapRow(stage) }
        }
    }
}

@Composable
private fun StatusLine(label: String, ready: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (ready) "Activo" else "Pendiente",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val component = ComponentName(context, DanubAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(':').any {
        it.equals(component.flattenToString(), ignoreCase = true) ||
            it.equals(component.flattenToShortString(), ignoreCase = true)
    }
}

@Composable
private fun RoadmapRow(stage: RoadmapStage) {
    val isReady = stage.state == "Listo"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isReady) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stage.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isReady) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = stage.state,
                style = MaterialTheme.typography.labelLarge,
                color = if (isReady) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
