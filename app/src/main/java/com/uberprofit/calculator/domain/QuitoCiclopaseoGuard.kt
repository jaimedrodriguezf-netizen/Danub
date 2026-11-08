package com.uberprofit.calculator.domain

import java.util.Calendar

/**
 * Componente de dominio que supervisa el Paseo Dominical (Ciclopaseo de Quito):
 * - Horario: Domingos de 08:00 a 16:00.
 * - Eje longitudinal cerrado (~30 km): Galo Plaza Lasso -> Av. Amazonas -> Centro Histórico -> Av. Maldonado -> Rodrigo de Chávez.
 */
object QuitoCiclopaseoGuard {

    val CORRIDOR_KEYWORDS = listOf(
        "amazonas",
        "av. amazonas",
        "av amazonas",
        "galo plaza",
        "av. galo plaza",
        "galo plaza lasso",
        "maldonado",
        "av. maldonado",
        "pedro vicente maldonado",
        "rodrigo de chávez",
        "rodrigo de chavez",
        "guayaquil",
        "garcía moreno",
        "garcia moreno",
        "parque el ejido",
        "el ejido",
        "parque la alameda",
        "la alameda",
        "la carolina",
        "parque de los recuerdos",
        "parque las cuadras"
    )

    fun isSunday(calendar: Calendar = Calendar.getInstance()): Boolean {
        return calendar.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
    }

    fun isCiclopaseoActive(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!isSunday(calendar)) return false
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        // 08:00 a 16:00 (horas 8..15 inclusive)
        return hour in 8..15
    }

    fun touchesCiclopaseoCorridor(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return CORRIDOR_KEYWORDS.any { keyword ->
            lower.contains(keyword)
        }
    }
}
