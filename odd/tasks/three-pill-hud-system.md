# Feature: Three-Pill HUD System and Safety Lock Circuit Breaker

## Context
Refactor the floating window (HUD) into a dedicated 3-Pill ergonomic visual system for driving:
- **Pill 1 (Zone/Geography):** Evaluates destination zone classified as Commercial/Bars (Green), Residential (Orange), or Danger (Red).
- **Pill 2 (Time Efficiency):** Evaluates trip time feasibility and shows effective hourly rate ($/h).
- **Pill 3 (Gross Profit):** Shows gross trip earnings ($) and profitability.
- **Safety Lock (Circuit Breaker):** When safety conditions are not met (low rating, low trip count, cash payment, multiple stops, or danger zone), no calculations are displayed and all 3 pills turn into a Red Lock (`🔒`) indicating the reason.
- **Feedback Button:** `btnVoteNegative` (👎) remains untouched in its original position.
- **In-App Driver Documentation:** Adds a clear informative section in `MainActivity` explaining the 3 pills and the safety lock.

## Tasks
- [x] Task 1: Create driver documentation and in-app informative section in `MainActivity` explaining the 3-Pill system and safety lock.
- [x] Task 2: Refactor zone classification in `SafetySecurityGuard` into 3 explicit categories (Commercial/Bars, Residential, Danger) and structure safety lock states.
- [x] Task 3: Update `overlay_unified_hud.xml` layout to house the 3 dedicated pills while keeping `btnVoteNegative` intact.
- [x] Task 4: Update `OverlayManager` to render the 3 pills, trigger the Red Lock on safety violation (suppressing calculations), and display zone/time/profit.
- [x] Task 5: Add and run unit tests for the 3-pill logic and safety lock circuit breaker, verifying zero regressions.
