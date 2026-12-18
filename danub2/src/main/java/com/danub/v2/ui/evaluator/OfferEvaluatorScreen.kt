package com.danub.v2.ui.evaluator

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.danub.v2.domain.Category
import com.danub.v2.domain.SafetyEvaluation
import com.danub.v2.domain.TripEvaluation
import com.danub.v2.domain.TripProfitabilityCalculator
import java.util.Locale
import kotlin.math.abs

private val calculator = TripProfitabilityCalculator()

@Composable
fun OfferEvaluatorScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var input by rememberSaveable { mutableStateOf("") }
    var evaluation by remember { mutableStateOf<TripEvaluation?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Volver") }
            Text(
                text = "Evaluar oferta",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = "Pega el texto de una oferta de Uber para calcular su rentabilidad.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                evaluation = null
                error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Texto de la oferta") },
            placeholder = { Text("\$15.00 - 20 min (10.0 km)") },
            minLines = 4,
            maxLines = 8
        )

        Button(
            onClick = {
                val result = runCatching { calculator.evaluateOfferText(input) }.getOrNull()
                if (result == null || (result.offer.pay <= 0.0 && result.metrics.totalDistanceKm <= 0.0 && result.metrics.totalDurationMinutes <= 0)) {
                    evaluation = null
                    error = "No se pudo leer la oferta. Revisa que incluya pago, tiempo y distancia."
                } else {
                    evaluation = result
                    error = null
                }
            },
            enabled = input.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Evaluar")
        }

        error?.let { message ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    text = message,
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        evaluation?.let { result ->
            EvaluationResultCard(result)
        }
    }
}

@Composable
private fun EvaluationResultCard(evaluation: TripEvaluation) {
    val metrics = evaluation.metrics
    val (label, color) = when (evaluation.category) {
        Category.GREAT -> "Excelente" to Color(0xFF00B35E)
        Category.GOOD -> "Bueno" to Color(0xFF7CB342)
        Category.ACCEPTABLE -> "Aceptable" to Color(0xFFF9A825)
        Category.POOR -> "Malo" to Color(0xFFE53935)
        Category.UNKNOWN -> "Sin datos" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    text = label,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
                MetricRow("Pago", money(evaluation.offer.pay))
                MetricRow("Ganancia neta", money(metrics.netProfit))
                MetricRow("Costo operativo", money(metrics.operatingCost))
                MetricRow("Neto por km", money(metrics.netRatePerKm) + "/km")
                MetricRow("Neto por hora", money(metrics.effectiveHourlyRate) + "/h")
                MetricRow(
                    "Distancia total",
                    String.format(Locale.US, "%.1f km", metrics.totalDistanceKm)
                )
                MetricRow(
                    "Tiempo total",
                    "${metrics.totalDurationMinutes} min"
                )
                if (metrics.pickupDistanceKm > 0.0 || metrics.pickupDurationMinutes > 0) {
                    MetricRow(
                        "Recogida",
                        String.format(
                            Locale.US,
                            "%.1f km · %d min",
                            metrics.pickupDistanceKm,
                            metrics.pickupDurationMinutes
                        )
                    )
                }
            }
        }

        metrics.pickupWarning?.let { warning ->
            WarningCard(warning)
        }

        evaluation.safety?.let { safety ->
            SafetyWarnings(safety)
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun WarningCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.onTertiaryContainer
        )
    }
}

@Composable
private fun SafetyWarnings(safety: SafetyEvaluation) {
    if (safety.isSafe && safety.flags.isEmpty() && safety.isNoReturnZone.not() && safety.isCiclopaseoCorridor.not()) {
        return
    }
    val messages = buildList {
        if (!safety.isSafe) add("Riesgo detectado en la oferta")
        safety.safetyLock.shortReason?.takeIf { it.isNotBlank() && !safety.isSafe }?.let { add("Motivo: $it") }
        safety.warningMessage?.takeIf { it.isNotBlank() }?.let { add(it) }
        if (safety.isNoReturnZone) add("Zona sin retorno: el regreso puede salir vacío")
        if (safety.isCiclopaseoCorridor) add("Corredor de Ciclopaseo: posible congestión")
    }
    if (messages.isEmpty()) return
    WarningCard(messages.joinToString("\n"))
}

private fun money(value: Double): String {
    val sign = if (value < 0) "-" else ""
    return sign + "\$" + String.format(Locale.US, "%.2f", abs(value))
}
