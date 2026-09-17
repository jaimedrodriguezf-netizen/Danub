---
name: feedback-triage
description: >-
  Systematic runbook and tool workflow for triaging mobile driver feedback reports
  from Supabase in uber-profit-analyzer. Use when investigating user bug reports,
  analyzing OCR discrepancies, validating calculations against screenshots,
  and updating report statuses in Supabase.
---

# Feedback Triage Runbook (Uber Profit Analyzer)

This skill defines the standardized architecture and procedure for inspecting, triaging, classifying, and resolving real-world mobile driver feedback reports stored in Supabase.

## Database Schema Reference (`public.feedback_reports`)

| Column | Type | Description |
| :--- | :--- | :--- |
| `id` | `uuid` | Unique report identifier |
| `created_at` | `timestamptz` | Timestamp when report was submitted |
| `app_version` | `text` | APK version and build code (e.g. `v1.0.61 (Build 62)`) |
| `driver_notes` | `text` | Reason for report (e.g. `VOTE_NEGATIVE`, dispute) |
| `ocr_raw_text` | `text` | Raw text captured by ML Kit OCR at vote time |
| `calculated_pay` | `numeric` | Trip pay parsed by the analyzer |
| `calculated_distance_km` | `numeric` | Total distance parsed (pickup + trip) |
| `calculated_duration_min` | `integer` | Total duration parsed (pickup + trip) |
| `verdict` | `text` | Profitability verdict (`GREAT`, `GOOD`, `ACCEPTABLE`, `POOR`) |
| `screenshot_url` | `text` | Public URL to JPEG snapshot captured at vote time |
| `device_info` | `text` | Device model and Android OS version |
| `is_bug` | `boolean` | `true` if genuine defect, `false` if expected behavior, `null` if pending |
| `status` | `text` | `'pending'`, `'in_review'`, `'confirmed_bug'`, `'not_a_bug'`, `'resolved'` |
| `resolution_notes` | `text` | Detailed technical notes and explanation of the resolution |
| `screen_state` | `text` | HUD/App screen context (`'OFFER_ACTIVE'`, `'IN_TRIP'`, `'WAITING'`, `'OFFLINE'`, `'MANUAL_APP_FORM'`) |
| `error_category` | `text` | Driver error tag (`'FARE_MISREAD'`, `'ROUTE_MISREAD'`, `'FROZEN_HUD'`, `'GENERAL_BUG'`, `'NONE'`) |
| `fixed_in_version` | `text` | App version where the bug was resolved (e.g. `v1.0.63`) |
| `duplicate_of` | `uuid` | Reference to parent report if this feedback is a duplicate submission |
| `resolved_at` | `timestamptz` | Timestamp when the feedback was resolved |

---

## Standard Triage Procedure (One-by-One)

When triaging feedback reports, follow these sequential steps without skipping:

### 1. Fetch Next Pending Report
Query Supabase using `supabase_supabase:execute_sql`:
```sql
SELECT id, created_at, app_version, calculated_pay, calculated_distance_km, 
       calculated_duration_min, verdict, driver_notes, screenshot_url, ocr_raw_text
FROM feedback_reports
WHERE status = 'pending' OR is_bug IS NULL
ORDER BY created_at ASC
LIMIT 1;
```

### 2. Download and Visually Inspect Screenshot
Download the screenshot to the agent's scratch directory:
```bash
curl -s "<screenshot_url>" -o scratch/triage_<id>.jpg
```
Use `view_file` to inspect the image and establish the **Ground Truth**:
- Actual Fare shown in Uber (currency, amount).
- Actual Distance (pickup distance, trip distance).
- Actual Duration (pickup time, trip time).
- Addresses and Pickup/Dropoff Sectors.
- Passenger Rating, Trip Count, and Payment Method (Cash vs Card).

### 3. Compare Ground Truth vs. Parsed Values
Analyze discrepancies between visual Ground Truth, `ocr_raw_text`, and parsed metrics:
- **Case A: OCR Misreading / Regex Bug**:
  - Example: `$l.77` parsed as `$77.0`, `Oe2-113` parsed as `$113`, street code `E2H` parsed as `2h`.
  - Classification: `is_bug = true`, `status = 'confirmed_bug'`.
- **Case B: Correct Calculation / Unpopular Truth**:
  - Example: Trip pays $1.82 for 9.1 km ($0.20/km). The app correctly flagged it as `🔴 PÉRDIDA`. The driver voted negative because they disliked the low offer, but the analyzer calculation was 100% accurate.
  - Classification: `is_bug = false`, `status = 'not_a_bug'`.
- **Case C: HUD / Service Lifecycle Bug**:
  - Example: Offer frozen on screen after disappearing, premature dismissal, duplicate windows.
  - Classification: `is_bug = true`, `status = 'confirmed_bug'`.

### 4. Record Triage Verdict in Supabase
Update the report record in Supabase:
```sql
UPDATE feedback_reports
SET is_bug = <true|false>,
    status = '<not_a_bug|confirmed_bug|resolved>',
    resolution_notes = '<Detailed explanation of findings and fix>'
WHERE id = '<report_id>';
```

### 5. Reproduce with Regression Test
If `is_bug = true`:
1. Add a test case in `RealWorldOfferSimulationTest.kt` or `OfferTextParserTest.kt` with the raw OCR text.
2. Verify that the test fails before the fix and passes after the fix.
3. Keep the 100% unit test pass rate intact.

### 6. Implement Fix & Bump APK
1. Fix domain parser or UI overlay logic.
2. Run `./gradlew test --quiet`.
3. Assemble updated APK `./gradlew assembleDebug` and copy to `dist/uber-profit-analyzer.apk`.
4. Mark report as `status = 'resolved'`.
