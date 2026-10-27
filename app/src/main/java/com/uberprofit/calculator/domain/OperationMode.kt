package com.uberprofit.calculator.domain

/**
 * Modos de operación para el conductor:
 * - [RENDIMIENTO]: Maximiza ganancia neta $/km y $/h, optimizando los kilómetros conducidos.
 * - [VELOCIDAD]: Optimiza el tiempo para que cada viaje cumpla con un mínimo por hora.
 * - [DESTINO]: Filtra exclusivamente carreras que acerquen al conductor a su destino elegido.
 */
enum class OperationMode(
    val id: String,
    val title: String,
    val description: String,
    val borderStrokeColorHex: String = "#10B981"
) {
    RENDIMIENTO(
        id = "RENDIMIENTO",
        title = "Rendimiento",
        description = "Optimiza tus kilómetros",
        borderStrokeColorHex = "#10B981" // Verde
    ),
    VELOCIDAD(
        id = "VELOCIDAD",
        title = "Velocidad",
        description = "Optimiza tu tiempo. Solo abre si alcanza tu mínimo por hora.",
        borderStrokeColorHex = "#38BDF8" // Celeste
    ),
    DESTINO(
        id = "DESTINO",
        title = "Destino",
        description = "Solo carreras que te acerquen a tu destino y cumplan tus límites.",
        borderStrokeColorHex = "#EA580C" // Naranja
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

    // Rendimiento mode
    val rendimientoTargetPricePerKm: Double = 0.50,
    val rendimientoMinHourly: Double = 8.0,
    val rendimientoLimitPickupDistance: Boolean = true,
    val rendimientoMaxPickupKm: Double = 1.5,
    val rendimientoMaxTripKm: Double = 0.0, // 0.0 = Sin límite
    val rendimientoMinSpeedKmH: Double = 16.0,

    // Velocidad mode
    val velocidadMinHourly: Double = 10.0,
    val velocidadLimitPickupDistance: Boolean = false,
    val velocidadMaxPickupKm: Double = 1.5,
    val velocidadMaxTotalMinutes: Int = 0 // 0 = Sin límite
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
