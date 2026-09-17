# Proposal: Anclaje Estricto de Tarjetas de Oferta y Filtrado de Bonos/Incentivos

## Problem Statement
A través de capturas reales (`1000218587.jpg` y `1000218588.jpg`) del usuario en Xiaomi HyperOS (Android 16), se evidenciaron dos problemas críticos:
1. **Falso Positivo en Mapa ("VENTANA FLOTANTE"):** Estando en espera en el mapa de Uber ("Estás conectado"), la aplicación tiene burbujas de tarifa dinámica (`+$1.10`) y pines de tráfico (`1-8 min`). El servicio de accesibilidad (`UberAccessibilityService`) utiliza un fallback `card ?: root`, lo que ocasiona que cuando no hay tarjeta de viaje, vuelque todo el árbol de vistas del mapa. El parser encuentra un monto (`+$1.10`), distancia y tiempo del mapa, generando una oferta falsa que confunde al conductor.
2. **Contaminación de Tarifa por Bonos/Incentivos:** En ofertas reales con incentivos adicionales (ej. `+$0.34 por inicio de viaje` en Uber Priority con botón "Me interesa"), el monto del bono tiene formato estándar con signo `$`, mientras que la tarifa principal `$1.56` en ocasiones es leída por OCR sin el signo o con menor precedencia, causando que el parser seleccione el bono menor ($0.34) como si fuera la tarifa total del viaje ($1.56).

## Proposed Solution
1. **Anclaje Estricto de Tarjeta en Accesibilidad:**
   - Eliminar el fallback `card ?: root` en `UberAccessibilityService`. Si no existe un contenedor con anclas explícitas de viaje (`findOfferCard()` == null), se descarta de raíz y jamás se analiza la pantalla completa del mapa.
   - Expandir las anclas de acción para incluir botones modernos como `"Me interesa"` (usado en Uber Priority) además de `"Aceptar"` y `"Accept"`.
2. **Filtrado Quirúrgico de Bonos e Incentivos en `OfferTextParser`:**
   - Detectar e ignorar líneas de bono/recargo con prefijo positivo (`+`) y descriptores como `por inicio de viaje`, `incentivo`, `tarifa de inicio`, `por viaje` antes de resolver la tarifa principal.
   - En caso de existir montos explícitos menores acompañados de candidatos numéricos principales mayores en la tarjeta, priorizar la tarifa total de la oferta.
3. **Decoupled Anchor Validator:**
   - Extraer la lógica de validación de anclas de oferta a un componente de dominio puro `OfferCardAnchorValidator` testeable con TDD estricto sin dependencias de Android framework.
