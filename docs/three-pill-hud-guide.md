# Three-Pill HUD System & Safety Circuit Breaker Guide

## Overview

The floating HUD (Heads-Up Display) is designed for automotive ergonomics and rapid driver decision-making in Quito. To minimize cognitive load while driving, offer evaluation is distilled into three distinct visual pills accompanied by a Master Safety Circuit Breaker.

---

## 1. Master Safety Circuit Breaker (Candado de Seguridad 🔒)

Safety takes absolute precedence over financial profitability. The safety guard monitors critical risk conditions on every incoming offer:

- **Passenger Rating:** Below configured threshold (e.g. `< 4.80★`).
- **Trip History:** Account with fewer than minimum required trips (e.g. `< 25 viajes`).
- **Payment Method:** Cash payment detected when cash trips are disabled.
- **Multiple Stops:** Route includes intermediate stops (hijack/delay hazard).
- **Danger Zone:** Destination or route traverses known high-risk sectors (Red Zones).

### Circuit Breaker Behavior
When any safety condition is violated:
- **Financial calculations are suppressed:** The system will not calculate or display $/hour or profit metrics to prevent drivers from accepting hazardous trips for money.
- **Visual Alert:** All three pills turn into a high-visibility **Red Lock (`🔒`)** displaying the exact rejection reason:
  - `Pill 1`: `🔒` with zone risk warning (`PELIGRO` / `ZONA ROJA`).
  - `Pill 2`: `🔒` with passenger/trip flag (`BAJA NOTA` / `EFECTIVO` / `PARADAS`).
  - `Pill 3`: `🔒` rejection indicator (`BLOQUEADO`).

---

## 2. The 3-Pill Architecture

When all safety criteria pass, the HUD displays three specialized pills:

### Pill 1: Destination Zone & Return Demand (Geografía / Zonas)
Categorizes the destination into three strategic operating tiers:
1. **🟢 Green (Commercial / Bars / High Demand):**
   - High customer rotation areas (La Carolina, Iñaquito, González Suárez, La Mariscal / Plaza Foch, Cumbayá commercial sector, shopping malls).
   - Driver can immediately chain another trip without unpaid deadhead driving.
2. **🟠 Orange (Residential / Moderate or Slow Return):**
   - Safe residential neighborhoods and suburban corridors (Monteserrín, Ponceano, San Carlos, El Bosque, Conocoto, valley sectors).
   - Driver will likely wait longer or drive 2–5 km empty to reconnect with high-demand trips.
3. **🔴 Red (High Risk / Danger Zone):**
   - High-crime sectors in Quito (La Libertad, San Roque, Carcelén Bajo, Guamaní, Comité del Pueblo periferia, etc.).
   - Triggers the Master Safety Circuit Breaker.

### Pill 2: Time Feasibility & Hourly Rate (Tiempo — $/h)
Evaluates whether the trip justifies the driver's invested time:
- Calculates **effective hourly rate ($/h)**: `(Fare / Total Trip Time in hours)`.
- Includes both **pickup time** and **trip duration**.
- Color thresholds based on driver's hourly target (e.g., Target: $6.00/h):
  - 🟢 **Green:** $\ge \$6.00/h$ (Profitable time use).
  - 🟠 **Orange:** Between $\$4.50/h$ and $\$5.99/h$ (Acceptable / marginal).
  - 🔴 **Red:** $< \$4.50/h$ (Time-sink trip).

### Pill 3: Net Profit (Ganancia Neta Limpia en Mano — $ NETO)
Evaluates real take-home earnings:
- Displays take-home net profit in dollars (e.g., `+$2.8 NETO`), subtracting fuel consumption (Extra gasoline at $2.40/gal in Quito) and vehicle maintenance/depreciation per kilometer.
- Color coding based on profitability benchmarks:
  - 🟢 **Green:** Excellent net profit margin.
  - 🟠 **Orange:** Acceptable fare.
  - 🔴 **Red:** Zero/negative net profit or below operational floor.

---

## 3. Quick Feedback Button (Reportar Error 👎)
- Lives **inside the single floating bubble** that shows Danub is active and reading data: the **green outline** around the bubble is the active-mode/reading indicator, and the bubble **keeps its docked floating position during offers** — it never moves into the offer card, because the OCR pipeline excludes the bubble's rectangle from recognition and a bubble on the card would swallow the card's own text.
- The bubble is split into two touch zones inside the same green-outlined capsule:
  - **Left drag handle (≡):** drag it to move the HUD; a tap shows the monitoring status toast and triggers an immediate scan.
  - **Right report control (👎):** always visible, whether an offer is on screen or not.
- Tapping the report control captures the current screen and creates the Supabase feedback immediately, with no category prompt or extra panel; the screenshot is the evidence analyzed afterwards. The button is disabled while the request is in flight so a repeated tap cannot duplicate the report.
- While the report is in flight the control shows ⏳. It shows ✓ only after Supabase confirms the feedback row was stored, then returns to 👎. If the device is offline or the send fails, it shows 💾 and queues the report locally instead of claiming it was sent.
- Long-pressing the report control opens the manual feedback form in Ajustes.
- Each sent report carries the fresh screenshot, the stabilized OCR evaluation and the raw OCR text to Supabase for analysis.

> Conflicting double readings inside the OCR service are stabilized locally and are **not** filed to Supabase: `feedback_reports` contains human reports only.

## 4. Stopping and Closing Everything (Cerrar todo)

- The floating HUD only exists while the OCR bot is active. Pressing **Detener bot** stops the OCR reader and removes the bubble; accessibility reconnects, Uber foreground changes, or reopening Danub never bring it back on their own.
- The **Ajustes → 🧹 Cierre completo** card shows **Cerrar todo (quitar botón)** whenever OCR or accessibility is active. After a confirmation it stops the OCR reader, removes the HUD and offer overlays, disables the Danub accessibility service, and closes the app task.
- After a full close, reactivating the assistant requires enabling accessibility again through the permission prompt.
