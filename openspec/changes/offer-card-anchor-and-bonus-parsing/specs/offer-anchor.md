# Specification: Offer Card Anchor & Bonus Parsing

## Requirements

### REQ-ANC-1: Eliminación de Fallback al Mapa en Accesibilidad
El servicio de accesibilidad `UberAccessibilityService` MUST NOT extraer ni evaluar texto si no se identifica un nodo de tarjeta de oferta delimitado (`card != null`). El servicio SHALL descartar silenciosamente ventanas de mapa en reposo ("Estás conectado").

### REQ-ANC-2: Reconocimiento de Botón "Me interesa"
El sistema MUST reconocer `"me interesa"` como un botón de acción válido de oferta, idéntico en precedencia a `"aceptar"` y `"accept"`.

### REQ-ANC-3: Exclusión de Bonos e Incentivos de la Tarifa Principal
El parser `OfferTextParser` MUST NOT interpretar líneas de incentivo/bono adicional (con formato `+$X.XX por inicio de viaje` o similar) como la tarifa base o total de la carrera.

---

## Acceptance Scenarios (Gherkin)

### Scenario 1: Rechazo de pantalla de mapa en reposo sin tarjeta
- **Given** el conductor está en la pantalla principal de Uber ("Estás conectado") con burbuja de surge `+$1.10` en el mapa
- **When** el servicio de accesibilidad o el OCR analizan la pantalla
- **Then** `OfferCardAnchorValidator.isOfferCardPresent` SHALL retornar `false`
- **And** el HUD flotante SHALL NOT activar el estado `🚗 OFERTA DETECTADA`

### Scenario 2: Extracción correcta de tarifa en oferta con bono de inicio de viaje
- **Given** una tarjeta de oferta de Uber Priority con tarifa principal `$1.56`, incentivo `+$0.34 por inicio de viaje` y botón `"Me interesa"`
- **When** `OfferTextParser.parse` procesa el texto
- **Then** la tarifa extraída `pay` MUST ser `1.56`
- **And** la distancia `totalDistanceKm` MUST ser `3.0`
- **And** la duración `totalDurationMinutes` MUST ser `12`

### Scenario 3: Tarjeta con botón "Me interesa" reconocida como oferta válida
- **Given** un texto de pantalla que contiene `"Uber Priority"`, `$1.56`, `3.0 km`, `12 min` y el botón `"Me interesa"`
- **When** `OfferCardAnchorValidator.hasActionAnchor` valida el texto
- **Then** el resultado SHALL ser `true`
