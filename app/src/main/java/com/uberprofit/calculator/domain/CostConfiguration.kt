package com.uberprofit.calculator.domain

data class CostConfiguration(
    val fuelPricePerLiter: Double = DEFAULT_FUEL_PRICE_PER_LITER,     // Gasolina Extra Ecuador ($2.40/galón oficial -> $0.634/L)
    val kmPerLiter: Double = DEFAULT_KM_PER_LITER,                     // Chevrolet Groove 1.5L (7.0 L/100km -> ~14.2857 km/L)
    val maintenanceCostPerKm: Double = DEFAULT_MAINTENANCE_PER_KM,     // Mantenimiento preventivo (aceite, frenos, llantas)
    val depreciationCostPerKm: Double = DEFAULT_DEPRECIATION_PER_KM,   // Amortización / desgaste
    val targetHourlyRate: Double = DEFAULT_TARGET_HOURLY_RATE,         // Meta horaria neta en mano ($8.00/hr)
    val minAcceptableRatePerKm: Double = DEFAULT_MIN_ACCEPTABLE_RATE,  // Piso mínimo neto ($0.30/km)
    val greenRatePerKm: Double = DEFAULT_GREEN_RATE,                   // Excelente ($0.60/km neto)
    val orangeRatePerKm: Double = DEFAULT_ORANGE_RATE,                 // Bueno ($0.40/km neto)
    val fuelPricePerGallon: Double = fuelPricePerLiter * LITERS_PER_GALLON, // Precio en $/galón
    val litersPer100Km: Double = if (kmPerLiter > 0.0) 100.0 / kmPerLiter else 0.0 // L/100km derivado
) {
    companion object {
        const val LITERS_PER_GALLON = 3.785411784
        const val DEFAULT_FUEL_PRICE_PER_GALLON = 2.40
        const val DEFAULT_LITERS_PER_100KM = 7.0
        const val DEFAULT_FUEL_PRICE_PER_LITER = DEFAULT_FUEL_PRICE_PER_GALLON / LITERS_PER_GALLON // ~0.63401
        const val DEFAULT_KM_PER_LITER = 100.0 / DEFAULT_LITERS_PER_100KM                          // ~14.2857
        const val DEFAULT_MAINTENANCE_PER_KM = 0.035
        const val DEFAULT_DEPRECIATION_PER_KM = 0.025
        const val DEFAULT_TARGET_HOURLY_RATE = 6.0
        const val DEFAULT_MIN_ACCEPTABLE_RATE = 0.30
        const val DEFAULT_GREEN_RATE = 0.60
        const val DEFAULT_ORANGE_RATE = 0.40

        fun fromGallonAndLitersPer100Km(
            fuelPricePerGallon: Double,
            litersPer100Km: Double,
            maintenanceCostPerKm: Double = DEFAULT_MAINTENANCE_PER_KM,
            depreciationCostPerKm: Double = DEFAULT_DEPRECIATION_PER_KM,
            targetHourlyRate: Double = DEFAULT_TARGET_HOURLY_RATE,
            minAcceptableRatePerKm: Double = DEFAULT_MIN_ACCEPTABLE_RATE,
            greenRatePerKm: Double = DEFAULT_GREEN_RATE,
            orangeRatePerKm: Double = DEFAULT_ORANGE_RATE
        ): CostConfiguration {
            val pricePerLiter = if (fuelPricePerGallon > 0.0) fuelPricePerGallon / LITERS_PER_GALLON else 0.0
            val kmPerL = if (litersPer100Km > 0.0) 100.0 / litersPer100Km else 0.0
            return CostConfiguration(
                fuelPricePerLiter = pricePerLiter,
                kmPerLiter = kmPerL,
                maintenanceCostPerKm = maintenanceCostPerKm,
                depreciationCostPerKm = depreciationCostPerKm,
                targetHourlyRate = targetHourlyRate,
                minAcceptableRatePerKm = minAcceptableRatePerKm,
                greenRatePerKm = greenRatePerKm,
                orangeRatePerKm = orangeRatePerKm,
                fuelPricePerGallon = fuelPricePerGallon,
                litersPer100Km = litersPer100Km
            )
        }
    }

    val fuelCostPerKm: Double
        get() = if (kmPerLiter > 0.0) fuelPricePerLiter / kmPerLiter else 0.0

    val totalOperatingCostPerKm: Double
        get() = fuelCostPerKm + maintenanceCostPerKm + depreciationCostPerKm
}
