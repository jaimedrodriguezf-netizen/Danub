# Feature: Smart Profit Optimization Filters

## Context
Empirical analysis of 178 driver offers in Quito revealed:
1. Deadhead Valley Trap: Destinations in valleys (Los Chillos, Puembo, Cumbayá, etc.) paying <$0.45/km net result in zero or negative profit after empty return.
2. Congestion Trap: Rides with speed <16 km/h (e.g. 2.6 km in 18 min = 8.6 km/h) trap drivers in 1st/2nd gear traffic, destroying hourly velocity below $4.00/h unless paid at premium rates.
3. Short Gold Trips: Trips <=3.5 km with pickup <=4 min paying >=$0.50/km net yield the highest hourly velocity ($9-$11/h net) with minimal wear.
4. Time-of-Day Dynamics: Tactical guidance based on Quito's traffic rhythm (morning gridlock vs afternoon gold rush vs nocturnal speed).

## Tasks
- [x] Task 1: Update `CalculationMetrics.kt` and `MetricsEngine.kt` to compute `estimatedSpeedKmH`, `isSevereTraffic` (<16 km/h), and `isShortGoldTrip` (<=3.5 km, pickup <=4m, >=$0.50/km).
- [x] Task 2: Update `ProfitabilityCategorizer.kt` with strict deadhead valley veto (POOR when >=10 km & <$0.45/km net), traffic congestion penalty, and short gold trip promotion.
- [x] Task 3: Update `OverlayManager.kt` HUD to alert "🚫 RETORNO VACÍO (-20 km)", "🔴 TRÁFICO SEVERO (X km/h)", and badge "💎 CORTO ORO ($X.XX/k)".
- [x] Task 4: Add tactical time-of-day positioning advice in `MainActivity.kt` and `activity_main.xml`.
- [x] Task 5: Add unit tests in `ProfitabilityCategorizerTest.kt` and `MetricsEngineTest.kt`, run `./gradlew testDebugUnitTest`, and record evidence.

## Evidence & Verification
- Commit: `13d7e13` on branch `feat/smart-profit-optimization-filters`
- Unit Tests: 226/226 passed in `:app:testDebugUnitTest`.
  - Added `testStrictDeadheadValleyVetoWhenNoSurge`
  - Added `testTrafficCongestionPenaltyDegradesCategory`
  - Added `testShortGoldTripPromotesGoodToGreat`
- APK Build: Successfully assembled `v1.0.131 (Build 132)` in `dist/danub.apk`.
