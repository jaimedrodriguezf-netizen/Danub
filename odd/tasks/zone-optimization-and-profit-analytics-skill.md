# Feature: Zone Optimization and Profit Analytics Skill

## Context
Based on empirical analysis of 126 real-world trip offers in `public.trips` and 142 completed trips in `public.completed_trips`:
- 81.7% of offers in the South (Solanda, Chillogallo, Quitumbe, Guamaní) were blanket-flagged as `DANGER_ZONE` (POOR), locking the 3-pill HUD unnecessarily.
- Blanket inclusion of high-volume neighborhoods like `solanda` and `chillogallo` without distinguishing specific high-risk subsectors blinds the driver to viable rides.
- Return deadhead traps in the valleys (Conocoto, San Rafael, Puembo, Chillos) yield destructive net rates ($0.12 - $0.20/km) due to empty return distances.
- High-yield urban core zones (La Carolina, Iñaquito, La Floresta, González Suárez, Bellavista, Monteserrín) yield $0.55 - $1.20/km and $15 - $30/h.
- Need a reusable agent skill (`trip-profit-optimizer`) in `.agents/skills/trip-profit-optimizer/SKILL.md` to analyze daily offers vs completed trips from Supabase, spot emerging unclassified zones, and recommend tuning.

## Tasks
- [x] Task 1: Calibrate zone classification in `SafetySecurityGuard.kt` (refine Red danger zones to specific critical sectors, promote residential sectors to Orange, and enrich Green commercial high-yield zones).
- [x] Task 2: Add comprehensive unit tests in `SafetySecurityGuardTest.kt` for the refined zone definitions and verify zero regressions.
- [x] Task 3: Create the `.agents/skills/trip-profit-optimizer/SKILL.md` skill with runbooks, SQL queries, and calibration guidelines for daily driver profit analysis.
- [x] Task 4: Calibrate profitability thresholds for "Solo Verde" strategy (raise default hourly rate to $8.00/h and minimum rate to $0.35/km, update Pill 2 green threshold in OverlayManager, and clean up good zones filtering in MainActivity).
- [x] Task 5: Verify unit tests and build cleanly.
