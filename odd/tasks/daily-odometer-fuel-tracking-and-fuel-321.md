# Feature: Fuel Price Update ($3.21/gal) and Daily Odometer & Gas Log

## Context
- The user reports Ecuador gasoline price is currently at $3.21/gallon (Extra/Ecopaís band system).
- Fuel cost rises from ~$0.044/km to ~$0.059/km at 7.0 L/100km, raising total operating costs to ~$0.119/km.
- Driver requests in-app ability to record daily vehicle odometer readings (km start/end) and fuel refills ($ loaded), to measure real deadhead km and actual fuel cost per km.

## Tasks
- [x] Task 1: Update baseline fuel price to $3.21/gal in `CostConfiguration.kt`, `MainActivity.kt`, and update default derived cost calculations.
- [x] Task 2: Add Daily Odometer & Fuel Log UI card in `activity_main.xml` (Odometer Start/End, Gas Refill $, calculated day km and actual cost/km).
- [x] Task 3: Implement logic and persistence in `MainActivity.kt` for live odometer difference, refill calculations, and SharedPreferences storage.
- [x] Task 4: Add unit tests in `CostConfigurationTest.kt` verifying $3.21 fuel price calculations and ensure all tests pass.
- [x] Task 5: Build and release updated APK.
