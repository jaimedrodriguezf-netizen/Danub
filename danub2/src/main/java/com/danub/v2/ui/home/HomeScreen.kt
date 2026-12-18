package com.danub.v2.ui.home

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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danub.v2.BuildConfig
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
    RoadmapStage("Detección automática / HUD", "En desarrollo"),
    RoadmapStage("Ciclo de viaje", "Próximamente"),
    RoadmapStage("Historial, sincronización y analítica", "Próximamente")
)

@Composable
fun HomeScreen(
    updateViewModel: UpdateViewModel,
    onOpenEvaluator: () -> Unit
) {
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val isManualChecking = updateState is UpdateUiState.Checking && !(updateState as UpdateUiState.Checking).automatic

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

        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = { updateViewModel.checkForUpdates() },
            enabled = !updateState.isBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isManualChecking) "Buscando actualizaciones..." else "Buscar actualizaciones")
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = "La detección automática de ofertas (HUD) y las demás secciones están en desarrollo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            roadmap.forEach { stage -> RoadmapRow(stage) }
        }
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
