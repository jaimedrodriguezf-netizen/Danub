package com.uberprofit.calculator.domain

/**
 * Modos de operación para el conductor:
 * - [RENDIMIENTO]: Maximiza ganancia neta $/km y $/h, optimizando los kilómetros conducidos.
 * - [VELOCIDAD]: Prioriza recogida rápida y viaje corto para alta rotación y volumen.
 * - [DESTINO]: Filtra exclusivamente carreras que acerquen al conductor a su destino elegido.
 */
enum class OperationMode(
    val id: String,
    val title: String,
    val description: String
) {
    RENDIMIENTO(
        id = "RENDIMIENTO",
        title = "Rendimiento",
        description = "Optimiza tus kilómetros"
    ),
    VELOCIDAD(
        id = "VELOCIDAD",
        title = "Velocidad",
        description = "Carreras con recogida rápida y trayecto corto para rotar sin esperas."
    ),
    DESTINO(
        id = "DESTINO",
        title = "Destino",
        description = "Solo carreras que te acerquen a tu destino y cumplan tus límites."
    );

    companion object {
        val DEFAULT = RENDIMIENTO

        fun fromId(id: String?): OperationMode {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT
        }
    }
}

data class OperationModeConfig(
    val mode: OperationMode = OperationMode.DEFAULT,
    val selectedDestinationName: String = "Casa",
    val maxDestinationDeviationKm: Double = 2.0,
    val maxSpeedPickupMinutes: Int = 5,
    val maxSpeedPickupDistanceKm: Double = 1.8,
    val targetPricePerKm: Double = 0.70,
    val maxPickupDistanceKm: Double = 1.5,
    val maxTripDistanceKm: Double = 0.0 // 0.0 means "Sin límite"
) {
    companion object {
        val DEFAULT_SAVED_DESTINATIONS = listOf(
            "Casa",
            "Trabajo",
            "Norte (Quicentro)",
            "Sur (Quicentro Sur)",
            "Valle (Cumbayá)",
            "Aeropuerto (Tababela)"
        )
    }
}
