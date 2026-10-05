package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CostConfigurationTest {

    @Test
    fun testFuelCostPerKmCalculation() {
        val config = CostConfiguration(
            fuelPricePerLiter = 1.20,
            kmPerLiter = 10.0,
            maintenanceCostPerKm = 0.05,
            depreciationCostPerKm = 0.03
        )

        // Fuel cost: 1.20 / 10.0 = 0.12 $/km
        assertEquals(0.12, config.fuelCostPerKm, 0.0001)

        // Total operating cost: 0.12 + 0.05 + 0.03 = 0.20 $/km
        assertEquals(0.20, config.totalOperatingCostPerKm, 0.0001)
    }

    @Test
    fun testZeroKmPerLiterDoesNotCrash() {
        val config = CostConfiguration(
            fuelPricePerLiter = 1.20,
            kmPerLiter = 0.0
        )
        assertEquals(0.0, config.fuelCostPerKm, 0.0001)
    }

    @Test
    fun testEcuadorGrooveGallonAndLitersPer100Km() {
        // Gasolina Extra Ecuador: $2.40 / galón
        // Chevrolet Groove 1.5L: 7.0 L/100km
        val config = CostConfiguration.fromGallonAndLitersPer100Km(
            fuelPricePerGallon = 2.40,
            litersPer100Km = 7.0,
            maintenanceCostPerKm = 0.035,
            depreciationCostPerKm = 0.025
        )

        // Price per liter: 2.40 / 3.785411784 = 0.63401 $/L
        assertEquals(0.6340, config.fuelPricePerLiter, 0.001)

        // Km per liter: 100 / 7.0 = 14.2857 km/L
        assertEquals(14.2857, config.kmPerLiter, 0.001)

        // Fuel cost per km: 0.63401 / 14.2857 = (7.0 / 100) * 0.63401 = 0.04438 $/km
        assertEquals(0.04438, config.fuelCostPerKm, 0.0005)

        // Total operating cost per km: 0.04438 + 0.035 + 0.025 = 0.10438 $/km (~10.4 centavos/km)
        assertEquals(0.10438, config.totalOperatingCostPerKm, 0.0005)

        // Verify default pickup deadhead limits
        assertEquals(10, config.maxPickupMinutesDay)
        assertEquals(14, config.maxPickupMinutesNight)
        assertEquals(2.5, config.maxPickupDistanceKm, 0.001)
    }

    @Test
    fun testCustomPickupLimits() {
        val config = CostConfiguration(
            maxPickupMinutesDay = 8,
            maxPickupMinutesNight = 12,
            maxPickupDistanceKm = 2.0
        )
        assertEquals(8, config.maxPickupMinutesDay)
        assertEquals(12, config.maxPickupMinutesNight)
        assertEquals(2.0, config.maxPickupDistanceKm, 0.001)
    }

    @Test
    fun testDefaultCostConfigurationWith321GallonFuelPrice() {
        val config = CostConfiguration()

        assertEquals(3.21, config.fuelPricePerGallon, 0.001)
        assertEquals(0.8480, config.fuelPricePerLiter, 0.001)
        assertEquals(14.2857, config.kmPerLiter, 0.001)

        // Fuel cost per km at $3.21/gal and 7.0 L/100km: 0.05936 $/km
        assertEquals(0.05936, config.fuelCostPerKm, 0.001)

        // Total operating cost per km: 0.05936 + 0.035 + 0.025 = ~0.11936 $/km (~11.9 centavos/km)
        assertEquals(0.11936, config.totalOperatingCostPerKm, 0.001)

        // Verify updated profitability targets
        assertEquals(8.0, config.targetHourlyRate, 0.01)
        assertEquals(0.35, config.minAcceptableRatePerKm, 0.01)
    }
}
