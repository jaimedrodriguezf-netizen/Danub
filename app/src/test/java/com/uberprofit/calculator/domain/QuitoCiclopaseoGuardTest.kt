package com.uberprofit.calculator.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class QuitoCiclopaseoGuardTest {

    @Test
    fun testIsCiclopaseoActive_OnSundayDuringHours_ReturnsTrue() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 30)
        }
        assertTrue("Domingo a las 10:30 debe estar activo el Ciclopaseo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal))
    }

    @Test
    fun testIsCiclopaseoActive_OnSundayAtStartAndEndBoundaries() {
        val cal8 = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 0)
        }
        assertTrue("Domingo 08:00 debe estar activo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal8))

        val cal15 = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 59)
        }
        assertTrue("Domingo 15:59 debe estar activo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal15))

        val cal16 = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 16)
            set(Calendar.MINUTE, 0)
        }
        assertFalse("Domingo 16:00 ya no debe estar activo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal16))
    }

    @Test
    fun testIsCiclopaseoActive_OnSundayEarlyMorning_ReturnsFalse() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 6)
            set(Calendar.MINUTE, 30)
        }
        assertFalse("Domingo 06:30 no debe estar activo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal))
    }

    @Test
    fun testIsCiclopaseoActive_OnWeekday_ReturnsFalse() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 10)
        }
        assertFalse("Lunes a las 10:00 no hay Ciclopaseo", QuitoCiclopaseoGuard.isCiclopaseoActive(cal))
    }

    @Test
    fun testTouchesCiclopaseoCorridor_AmazonasTrip_ReturnsTrue() {
        val tripOcr = "A 4 min (1.2 km) Av. Amazonas y República · Viaje: 10 min La Carolina"
        assertTrue("Viaje sobre Amazonas debe detectar corredor de Ciclopaseo", QuitoCiclopaseoGuard.touchesCiclopaseoCorridor(tripOcr))
    }

    @Test
    fun testTouchesCiclopaseoCorridor_RodrigoDeChavez_ReturnsTrue() {
        val tripOcr = "Recogida: Av. Rodrigo de Chávez, Villaflora · Destino: El Recreo"
        assertTrue("Viaje en Rodrigo de Chávez debe detectar corredor", QuitoCiclopaseoGuard.touchesCiclopaseoCorridor(tripOcr))
    }

    @Test
    fun testTouchesCiclopaseoCorridor_CumbayaValleyTrip_ReturnsFalse() {
        val tripOcr = "Recogida: Francisco de Orellana, Cumbayá · Destino: Tumbaco Centro"
        assertFalse("Viaje en Cumbayá/Tumbaco no toca el Ciclopaseo", QuitoCiclopaseoGuard.touchesCiclopaseoCorridor(tripOcr))
    }
}
