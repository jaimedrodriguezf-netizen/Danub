package com.uberprofit.calculator.domain.analytics

import java.text.Normalizer
import java.util.Locale

/** Canonical Quito sector/zone catalog shared by analytics, history and address parsing. */
object QuitoZoneCatalog {

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }

    fun matchZone(text: String?): String {
        if (text.isNullOrBlank()) return "Otras Zonas"
        val lower = normalize(text)
        return when {
            lower.contains("carolina") || lower.contains("shyris") -> "La Carolina"
            lower.contains("inaquito") || lower.contains("pereira") -> "Iñaquito"
            lower.contains("gonzalez suarez") -> "González Suárez"
            lower.contains("mariscal") || lower.contains("foch") || lower.contains("reina victoria") -> "La Mariscal"
            lower.contains("floresta") -> "La Floresta"
            lower.contains("pradera") -> "La Pradera"
            lower.contains("batan") -> "El Batán"
            lower.contains("bellavista") -> "Bellavista"
            lower.contains("monteserrin") -> "Monteserrín"
            lower.contains("jipijapa") -> "Jipijapa"
            lower.contains("rumipamba") || lower.contains("mariana de jesus") -> "Rumipamba"
            lower.contains("la paz") -> "La Paz"
            lower.contains("gasca") || lower.contains("las casas") || lower.contains("belisario") || lower.contains("santa clara") -> "Belisario / La Gasca"
            lower.contains("solanda") -> "Solanda"
            lower.contains("magdalena") || lower.contains("rodrigo de chavez") -> "La Magdalena"
            lower.contains("recreo") || lower.contains("maldonado") -> "El Recreo"
            lower.contains("villaflora") -> "Villaflora"
            lower.contains("chimbacalle") -> "Chimbacalle"
            lower.contains("san bartolo") -> "San Bartolo"
            lower.contains("quitumbe") -> "Quitumbe"
            lower.contains("chillogallo") -> "Chillogallo"
            lower.contains("chilibulo") -> "Chilibulo"
            lower.contains("guamani") -> "Guamaní"
            lower.contains("ecuatoriana") -> "La Ecuatoriana"
            lower.contains("cumbaya") -> "Cumbayá"
            lower.contains("tumbaco") -> "Tumbaco"
            lower.contains("conocoto") -> "Conocoto"
            lower.contains("los chillos") || lower.contains("valle de los chillos") -> "Valle de los Chillos"
            lower.contains("puengasi") -> "Puengasí"
            lower.contains("inca") -> "El Inca"
            lower.contains("carcelen") -> "Carcelén"
            lower.contains("ponceano") -> "Ponceano"
            lower.contains("cotocollao") -> "Cotocollao"
            lower.contains("san carlos") -> "San Carlos"
            lower.contains("bosque") -> "El Bosque"
            lower.contains("carapungo") -> "Carapungo"
            lower.contains("calderon") -> "Calderón"
            lower.contains("san roque") -> "San Roque"
            lower.contains("tejar") || lower.contains("marin") || lower.contains("centro historico") -> "Centro / La Marín"
            lower.contains("comite del pueblo") -> "Comité del Pueblo"
            lower.contains("vicentina") -> "La Vicentina"
            lower.contains("itchimbia") -> "Itchimbía"
            lower.contains("guapulo") -> "Guápulo"
            lower.contains("san juan") -> "San Juan"
            lower.contains("pomasqui") || lower.contains("san antonio") || lower.contains("mitad del mundo") -> "Pomasqui / Mitad del Mundo"
            lower.contains("sangolqui") || lower.contains("san rafael") || lower.contains("el tingo") -> "Valle (Sangolquí / S. Rafael)"
            lower.contains("aeropuerto") || lower.contains("tababela") -> "Aeropuerto / Tababela"
            else -> "Otras Zonas"
        }
    }
}
