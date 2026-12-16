package com.uberprofit.calculator.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfferCardAnchorValidatorTest {

    private lateinit var validator: OfferCardAnchorValidator

    @Before
    fun setUp() {
        validator = OfferCardAnchorValidator()
    }

    @Test
    fun testValidOfferCardWithAceptarButton() {
        val text = """
            UberX Exclusivo
            $6.99
            $0.22/km (estimado)
            A 6 min (1.8 km)
            Viaje: 1 h 4 min (29.5 km)
            Aceptar
        """.trimIndent()
        assertTrue("Debe validar oferta con botón Aceptar y métricas de viaje", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidOfferCardWithMeInteresaButton() {
        val text = """
            Uber Priority
            $1.56
            $0.54/km (estimado)
            +$0.34 por inicio de viaje
            A 3 min (0.7 km)
            Viaje: 9 min (2.3 km)
            Me interesa
        """.trimIndent()
        assertTrue("Debe validar oferta con botón Me interesa", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidOfferCardWithVehicleAndTripMetricsWithoutExplicitButton() {
        val text = """
            UberX 15.50
            5.2 km (14 min)
        """.trimIndent()
        assertTrue("Debe validar oferta con categoría y métricas de distancia y tiempo", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsIdleMapScreenWithSurgeBubbleAndPoints() {
        val text = """
            Estás conectado
            Accede al nivel Diamante
            882/1000 puntos
            6%
            +$1.10
            Parque Metropolitano del Sur
            Hospital Gineco Obstétrico
            1-8 min
        """.trimIndent()
        assertFalse("Debe rechazar pantalla del mapa en espera con burbuja de tarifa dinámica", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsOfflineScreen() {
        val text = """
            Estás desconectado
            Conéctate para recibir viajes
        """.trimIndent()
        assertFalse("Debe rechazar pantalla de desconectado", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsAgendaScreen() {
        val text = """
            Agenda de solicitud de viaje
            Ver oportunidades
            Gana más en horas pico
        """.trimIndent()
        assertFalse("Debe rechazar menú de agenda", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsUberChallengeQuestAndIdleSearchingMapScreen() {
        val ocrRaw = """
            L
            Coleaia
            dos^ 1-9 min ONDADo
            ge Eco
            Quito
            il Santa
            Dcollao
            Condac
            HOY
            Parque Inglés
            Desafío
            cOTOCOLI AO
            Centro de Especialidades
            Comité del Pueblo..
            6% O
            La Ofelia(
            cOCHAPAMBA
            Centro Con +$0.50
            El Bosaue
            ing
            A 1-2 min
            Socio de la App
            nivel Diamante
            A 1-2 min
            Radar de solicitud de viaje o
            Bicentenario
            Hospital de Solca (H
            Av. de la Prens
            Estás conectado
            ${'$'}31 adicionales por realizar 60 soli.
            ensa
            Más tarde hoy
            DE
            Universi
            Amé
            30/60
            O1010 puntos
        """.trimIndent()
        assertFalse("Debe rechazar pantalla de mapa con Desafío promocional y radar 0", validator.isOfferCardPresent(ocrRaw))
    }

    @Test
    fun testValidRealWorldQuitoOfferCardWithoutActionButtonOrVehicleCategory() {
        val text = """
            $1.76 \
            $0.35/km (estimado)
            @ Evaluación de seguridad o Tarjeta
            Xx 5.00 (3)
            A 9 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 13 min (3.4 km)
            S35 835, San Martin, Quitumbe
        """.trimIndent()
        assertTrue(
            "Debe validar oferta real de Quito aunque OCR no haya capturado 'Aceptar' ni 'UberX'",
            validator.isOfferCardPresent(text)
        )
    }

    @Test
    fun testValidNotificationBannerWithVehicleAndMetrics() {
        val text = """
            Uber · Ahora
            Nueva solicitud: UberX
            ${'$'}3.75 · 4.2 km · 12 min
        """.trimIndent()
        assertTrue("Debe validar notificación heads-up con vehículo y métricas completas", validator.isOfferCardPresent(text))
        assertTrue("Debe clasificar como oferta de notificación", validator.isNotificationOffer(text))
    }

    @Test
    fun testValidNotificationBannerWithIncomingPhraseAndDistanceOnly() {
        val text = """
            Uber Driver
            Nueva solicitud de viaje
            ${'$'}4.20 · 5.1 km
        """.trimIndent()
        assertTrue("Debe validar notificación con frase 'Nueva solicitud de viaje' y distancia", validator.isOfferCardPresent(text))
        assertTrue("Debe clasificar como oferta de notificación", validator.isNotificationOffer(text))
    }

    @Test
    fun testValidNotificationBannerWithCategoryAndDistanceOnly() {
        val text = """
            UberX
            ${'$'}2.80 · 3.5 km
        """.trimIndent()
        assertTrue("Debe validar notificación o banner con vehículo, tarifa y distancia", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidNotificationBannerWithIncomingPhraseAndDurationOnly() {
        val text = """
            Tienes una solicitud
            ${'$'}3.10 · 9 min
        """.trimIndent()
        assertTrue("Debe validar notificación con frase entrante y duración", validator.isOfferCardPresent(text))
        assertTrue("Debe clasificar como oferta de notificación", validator.isNotificationOffer(text))
    }

    @Test
    fun testRejectsLowBatteryWarningBanner() {
        val text = """
            Queda un 16 % de batería en el teléfono. Considera la posibilidad de conectarlo a un cargador pronto.
            Estás desconectado
            IR
        """.trimIndent()
        assertFalse("Debe rechazar aviso de batería baja y pantalla desconectado", validator.isOfferCardPresent(text))
        assertFalse("No debe considerarse notificación de oferta", validator.isNotificationOffer(text))
    }

    @Test
    fun testRejectsSearchingScreenWithSurge() {
        val text = """
            Estás conectado
            Buscando viajes
            +${'$'}0.40
            1-8 min
        """.trimIndent()
        assertFalse("Debe rechazar pantalla de búsqueda con burbuja de tarifa dinámica", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsDisconnectedMapWithDynamicSurgeBubblesReport309d9374() {
        val text = """
            1:28 9**
            Quito
            rANECILLO
            VILLAFLORA
            Google
            El Recreo
            Centro Comercia A 1-3 min
            GUAJALO
            Av. Simón Bolivar
            CHIRIYACU
            +$1
            925
            +$0.40
            AUniy
            Internaciolw
            a 1-7min
            Centro de Rehabilitación
            Integral Especializada
            Hospital Psiquiatrico (G
            Julio Endara
            cONOCOTO
            IR
            Colegio La Salle
            Pa +$0.60
            ConuuUw
            1-6 min
            +$0.50
            panthus Plaza
            Huerta & Grill (y
            Estás desconectado
            LA ARMEI
            Centro Come
            El Triáng
            Ilaló
            Av Gral,
            undT
        """.trimIndent()
        assertFalse("El reporte 309d9374 en estado desconectado con tarifas dinámicas no debe considerarse oferta", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsPromoCardTripId55() {
        // Raw text from Supabase trip #55: challenge/promo popup with "VER DETALLES"
        val text = """
            Lloa
            Completa 5 solicitud de
            Viaje más para generar una
            ganancia adicional de ${'$'}22
            +${'$'}1
            45| 50
            Google
            PROMOCIÓN
            VER DETALLES
            CHILLOGALLO
            A1-2 min Los CHILLOs
            SOLANDA
            1-5 min
            EL VALLE DE
            41-7 min
            Parque Acuático Aquazul
            Centro
            El Recre
            241-4 min
            regjde Metropolitantr
            GUAJALO
            del Sur
            CON
            Agape
            Estás conectado
            A
            +${'$'}0.8
            Parque
            Conoco
            ola
            +${'$'}0.
        """.trimIndent()
        assertFalse("Debe rechazar tarjeta de promoción/desafío sin botón de viaje", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsEarningsHistoryScreenTripId63() {
        // Raw text from Supabase trip #63: driver checking past earnings
        val text = """
            Atrás
            Historial de ganancias
            Selector de fecha
            Filtro
            Tipo
            Característica todo
            Dom, 4 de oct
            ${'$'}1.28 aumentó UberX · 3.2 km
        """.trimIndent()
        assertFalse("Debe rechazar pantalla de historial de ganancias del chofer", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsRadarScreenWithOnlyOverlayCurrencyAndTrafficRanges() {
        val ocrC3ae4a70 = """
            A Centro Comercial
            tano
            PELIGR0 PUENGASI0
            Mariscal
            l-3 min
            6.1k 25m
            ${'$'}0.26/km
            ${'$'}2.89/h
            A-3 min
            NA
            SOLANDA
            MERCADO
            MAYORISTA
            1-2
            on alo
            Ripalda
            GUAJALO
            +${'$'}0.60
            28A
            osolívar
            uneraria
            m
            Radar de solicitud de viaje
            oogle
            Estás conectado
        """.trimIndent()
        assertFalse("Debe rechazar pantalla radar sin oferta activa con solo overlay", validator.isOfferCardPresent(ocrC3ae4a70))

        val ocrF4d4e36e = """
            0.6k 2m ${'$'}0.31/km ${'$'}6.44/h
            +${'$'}0.50
            Gal
            +${'$'}0.60
            Radar de solicitud de viaje 1
            Dogle
            Universidad
            Internacional del.
            FLORA
            Centro Comercial
            Gral. Runiñar
            El Recreo
            1-6 min
            Hospital Psiquiatrico () LA ARMENI
            Julio Endara
            P
            41-8 m
            Monto mínimo de Tarifa dinámica
        """.trimIndent()
        assertFalse("Debe rechazar pantalla radar 1 sin oferta activa con solo overlay", validator.isOfferCardPresent(ocrF4d4e36e))
    }

    @Test
    fun testPreservesQuestAndIdleRejectionEvenWithVehicleCategory() {
        assertFalse(
            "Debe rechazar promoción con UberX y Ver detalles sin botón de acción",
            validator.isOfferCardPresent("Promoción UberX: ${'$'}20 adicionales por realizar 10 viajes · 5 km · Ver detalles")
        )
        assertFalse(
            "Debe rechazar desafío con Promo y Ver detalles sin botón de acción",
            validator.isOfferCardPresent("Desafío Promo: ${'$'}20 adicionales por realizar 10 viajes · 5 km · Ver detalles")
        )
        assertFalse(
            "Debe rechazar pantalla Buscando viajes aunque mencione UberX",
            validator.isOfferCardPresent("Estás conectado\nBuscando viajes UberX\n${'$'}15\n10 min")
        )
    }

    @Test
    fun testAcceptsCroppedRealRadarWithTripLegEvidenceWithoutActionOrVehicle() {
        val croppedRadar = """
            Radar de solicitud de viaje
            ${'$'}3.50
            12 min 4.5 km ${'$'}0.30/km est.
            A 4 min (1.2 km)
            Viaje: 8 min (3.3 km)
        """.trimIndent()
        assertTrue(
            "Debe aceptar radar real recortado con tarifa y piernas de viaje aunque falten botón/vehículo",
            validator.isOfferCardPresent(croppedRadar)
        )
    }

    @Test
    fun testPreservesRateOnlyGenuineOffersWithAndWithoutEstimado() {
        val withEstimado = """
            1.76
            ${'$'}0.35/km (estimado)
            A 9 min (1.8 km)
            Viaje: 13 min (3.4 km)
        """.trimIndent()
        assertTrue(
            "Debe aceptar oferta genuina cuya única divisa está en la tasa estimada",
            validator.isOfferCardPresent(withEstimado)
        )

        val withoutEstimado = """
            1.76
            ${'$'}0.35/km
            A 9 min (1.8 km)
            Viaje: 13 min (3.4 km)
        """.trimIndent()
        assertTrue(
            "Debe aceptar oferta genuina cuya única divisa está en la tasa sin '(estimado)'",
            validator.isOfferCardPresent(withoutEstimado)
        )
    }

    @Test
    fun testAcceptsCroppedCardWithLostFareGlyphButCurrencyDistanceAndDuration() {
        // Cause 4 (D4): the camera/ROI crop lost the "$" glyph on the fare line, the card has no
        // "Aceptar" and no vehicle badge. Currency (estimated rate), distance and duration remain,
        // which is unambiguous trip evidence.
        val text = """
            3.85
            ${'$'}0.30/km
            5.2 km
            14 min
        """.trimIndent()
        assertTrue(
            "Debe aceptar tarjeta recortada con divisa, distancia y duración aunque falte el glifo de la tarifa",
            validator.isOfferCardPresent(text)
        )
    }

    @Test
    fun testAcceptsCardWithCroppedActionButtonWhenVehicleAndTwoMetricsPresent() {
        // Cause 4 (D4): "Aceptar" cropped out of the frame; vehicle badge plus both metrics remain.
        val text = """
            UberX
            5.2 km
            14 min
        """.trimIndent()
        assertTrue(
            "Debe aceptar tarjeta con categoría y dos métricas aunque el botón Aceptar esté recortado",
            validator.isOfferCardPresent(text)
        )
    }

    @Test
    fun testStillRejectsCardWithoutMetrics() {
        // The new tolerance must not weaken the rule that a card needs metrics.
        assertFalse(
            "Debe rechazar tarjeta con tarifa pero sin métricas de viaje",
            validator.isOfferCardPresent("14.50\n${'$'}0.35/km (estimado)")
        )
        assertFalse(
            "Debe rechazar tarjeta con vehículo y tarifa pero sin métricas de viaje",
            validator.isOfferCardPresent("UberX\n${'$'}14.50")
        )
    }

    @Test
    fun testStillRejectsCardWithoutPayEvidence() {
        // The new tolerance must not weaken the rule that a card needs pay/currency evidence.
        assertFalse(
            "Debe rechazar métricas de viaje sin ninguna evidencia de pago",
            validator.isOfferCardPresent("5.2 km\n14 min\nA 6 min (1.8 km)")
        )
    }

    @Test
    fun testRejectsEarningsHistoryRowWithoutHeaderFromReport776b4e20() {
        val text = """
            GOMDATA28C
            Quito
            PAN
            Lumbisi
            Google
            ${'$'}l.75
            8:28 p.m.
            Tarifa de prioridad de Uber - 8 min
            7 seg-3.39 km
            PULO
            FLoRESTA
            CUMBA
            Quito
            Google
            Map data ©2026 Goo
            José de Antepara, Quito, Pichincha, Ecuador
            Pontevedra, Quito, Pichincha, Ecuador
            ${'$'}2.26
            8:15 p.m.
            Tarifa de prioridad de Uber3 min
            42 seg148 km
            ${'$'}0.70 Tarifa dinámica
        """.trimIndent()
        assertFalse(
            "Una fila del historial de ganancias no debe detectarse como oferta",
            validator.isOfferCardPresent(text)
        )
        assertFalse(validator.isNotificationOffer(text))
    }

    @Test
    fun testRejectsDanubAnalyticsScreensAndAnrDialogFromReportsD6f0322fAnd283270df() {
        val withAnrDialog = """
            Danub
            Actualizar
            V1.0.220 (Build 221)
            5 ANALIZAR
            793 Ofertas
            Tarifa Mediana
            Efectividad: 75%
            Auditoría de Decisiones
            8 viajes hoy 6 aciertos 2 carreras trampa.
            V ${'$'}6.41 25.0 km (1m) -> Tarifa muy baja (${'$'}0.26/km).
            V ${'$'}2.78 7.0 km (1m) -> Tarifa muy baja (${'$'}0.40/km).
            Danub no responde
            Esperar
            Aceptar
        """.trimIndent()
        assertFalse(
            "La pantalla de análisis de Danub con diálogo ANR no debe ser oferta",
            validator.isOfferCardPresent(withAnrDialog)
        )

        val analyticsAudit = """
            8 viajes hoy- 6 aciertos 2 carreras trampa. Fuga
            estimada: -${'$'}2.90.
            V ${'$'}1.52 4.2 km (1m) -> Tarifa muy baja (${'$'}0.36/km).
            V ${'$'}6.41 25.0 km (1m) -> Tarifa muy baja (${'$'}0.26/km).
            A ${'$'}1.71 2.8 km (12m) -> Tiempo excesivo (12 min) para ${'$'}1.71.
            Top Zonas Rentables
            Análisis
        """.trimIndent()
        assertFalse(
            "La auditoría de decisiones de Danub no debe ser oferta",
            validator.isOfferCardPresent(analyticsAudit)
        )
    }

    @Test
    fun testRejectsNavigationTurnListWithTollFromReportDa86d2ca() {
        val text = """
            70 m
            El Vengador
            PRÓXIMOS GIROS
            REPORTES POR DELANTE
            340 m
            Av. 6 de Diciembre
            1.8 km
            Ingreso Túnel Guayasamín
            2.3 km
            Peaje Túnel Guayasamín, 0.40 USD
            410 m
            Av. Simón Bolívar > (S)
            3.7 km
            Ruta Viva > Aeropuerto
            6:57 PM
            38 min 16 km
        """.trimIndent()
        assertFalse(
            "La pantalla de navegación con peaje no debe detectarse como oferta",
            validator.isOfferCardPresent(text)
        )
        assertFalse(validator.isNotificationOffer(text))
    }

    @Test
    fun testRejectsChatsRecentAppsAndAiScreensFromRecentReports() {
        val whatsappSplitScreen = """
            netos, solo únicamente
            Todos
            No leidos 4
            Favoritos Grupos
            Entonces el día de mañana
            tengo que hacer 69 dólares.
            Archivados
            5
            Estableció meta diaria de ingresos brutos.
            Tu meta para los 13 turnos restantes queda en ${'$'}69 brutos por turno
            Uber
            Danub
            Uber Driver
            Actualizar
            ${'$'}85.23
            BOT ACTIVADO
            Asistente escaneando ofertas en pantalla
        """.trimIndent()
        assertFalse(
            "La pantalla dividida de WhatsApp/Gemini no debe detectarse como oferta",
            validator.isOfferCardPresent(whatsappSplitScreen)
        )

        val aiChat = """
            pending; 4 Son de la v1.0.211). El problema del recuadro no es uno solo, y sí: conviene atacarlo
            En 10 de 36 reportes el ocr_raw_text contiene los chips de Danub (1.0k 10m ${'$'}0.41/km,
            ${'$'}3.34/h, RESID, etc.).
            d9dc33f8: tarjeta real 2.3+2.3 = 4.6 km/17 min, pero Danub guardó 3.3 km.
            + Mensaje
        """.trimIndent()
        assertFalse(
            "Un chat de IA con texto de ejemplo no debe detectarse como oferta",
            validator.isOfferCardPresent(aiChat)
        )

        val recentApps = """
            Waze
            OpenCode
            PRÓXIMOS GIROS
            REPORTES POR DELANTE
            200 m Gaspar Esparza
            290 m Av. Ajaví
            17 herramientas utilizadas
            Trabajando
            + Mensaje
            10 min 2.8 km
        """.trimIndent()
        assertFalse(
            "La vista de apps recientes no debe detectarse como oferta",
            validator.isOfferCardPresent(recentApps)
        )
        assertFalse(validator.isNotificationOffer(recentApps))
    }

    @Test
    fun testIncomingTripBannerVsRadarHeaderWithWhitespace() {
        assertTrue(
            "Debe aceptar notificación entrante explícita de solicitud de viaje",
            validator.isOfferCardPresent("Solicitud de viaje\n${'$'}6.50\n12 min")
        )
        assertTrue(
            "Debe aceptar notificación entrante en isNotificationOffer",
            validator.isNotificationOffer("Solicitud de viaje · ${'$'}6.50 · 12 min")
        )
        assertFalse(
            "Debe rechazar encabezado de radar con espacios múltiples sin piernas ni botón",
            validator.isOfferCardPresent("Radar   de   solicitud   de   viaje\n+${'$'}0.60\n5 min")
        )
        assertFalse(
            "Debe rechazar encabezado de radar en isNotificationOffer",
            validator.isNotificationOffer("Radar de solicitud de viaje · ${'$'}0.30/km · 5 min")
        )
    }
}
