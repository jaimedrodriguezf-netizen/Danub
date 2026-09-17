# Technical Design: Offer Card Anchor & Bonus Filtering

## Architecture Overview

```
[Accessibility Event / Screen OCR]
              │
              ▼
  [OfferCardAnchorValidator]  ◄── (Pure domain validator, zero Android dependencies)
        │            │
        │ Invalid    │ Valid Offer Card
        ▼            ▼
   [Drop Scan]  [OfferTextParser]
                     │
                     ├─ Strip HUD Signatures
                     ├─ Strip Status Bar / Battery
                     ├─ Strip Surge Bonus Lines (+X.XX por inicio de viaje)
                     ├─ Extract Primary Fare ($1.56)
                     └─ Extract Pick/Trip Distance & Duration
```

## Component Changes

### 1. Pure Domain Component: `OfferCardAnchorValidator.kt`
- Location: `com.uberprofit.calculator.domain.OfferCardAnchorValidator`
- Responsibilities:
  - Validates whether an extracted text block or accessibility node sequence represents a genuine offer card or an idle map/menu screen.
  - Checks for required anchors:
    - Action buttons: `aceptar`, `me interesa`, `accept`, `toca para aceptar`.
    - Vehicle categories: `uberx`, `priority`, `flash`, `comfort`, `moto`, `black`, `promo`, `entrega`.
    - Trip metrics presence: requires both distance (`km`/`mi`) and duration (`min`).
  - Rejection criteria:
    - Pure idle states without action buttons or trip metrics (e.g. "Estás conectado", points "882/1000", surge bubbles without a card).

### 2. Service Component: `UberAccessibilityService.kt`
- Remove `(card ?: root) to "VENTANA FLOTANTE"`.
- If `findOfferCard(root)` returns `null`, return `null` immediately. Do NOT pass the root window to the parser.
- Add `"me interesa"` and `"priority"` to `searchForOfferMarker`.

### 3. Domain Component: `OfferTextParser.kt`
- Add `surgeBonusRegex`:
  ```kotlin
  Regex("""\+[${'$'}€£¥]?\s*[0-9]+(?:[.,][0-9]+)?(?:\s*(?:por\s+[^\n·]+|incentivo|tarifa\s+de\s+inicio|extra))?""", RegexOption.IGNORE_CASE)
  ```
- Before extracting primary pay, extract and separate surge bonuses so they do not contaminate the primary fare search.
- When evaluating candidate numbers for pay, if a small explicit amount comes from a surge bonus line, promote the candidate primary fare.
