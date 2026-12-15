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
| `resolved_at` | `timestamptz` | Timestamp when the feedback was closed (resolved or not_a_bug) |
| `is_resolved` | `boolean` | `true` when the report is closed (fixed or dismissed as not a bug) |
| `symptom` | `text` | Short legacy symptom/tag summary; prefer `resolution_notes` for full detail |
| `reviewed_at` | `timestamptz` | Timestamp when a report was reviewed/triaged; `NULL` means unreviewed |

---

## Mandatory Tracking Rules (do not skip)

1. **Never re-read already reviewed or closed reports.** Unless the user explicitly asks to re-audit them, default queries must exclude `reviewed_at IS NOT NULL` and `status IN ('not_a_bug', 'resolved')`.
2. **Mark every fetched report as reviewed immediately.** Claim it with `status = 'in_review'` and `reviewed_at = now()` before inspecting screenshots. This prevents re-reading it if the session is interrupted.
3. **Separate "reviewed" from "fixed"**:
   - Reviewed but not fixed: `reviewed_at IS NOT NULL`, `status IN ('in_review', 'confirmed_bug')`, `is_resolved = false`.
   - Fixed: `status = 'resolved'`, `is_resolved = true`, `resolved_at = now()`, `fixed_in_version = 'vX.Y.Z'`.
   - Dismissed as expected behavior: `status = 'not_a_bug'`, `is_bug = false`, `is_resolved = true`, `resolved_at = now()`.
4. **Never mark a bug as fixed without the version where the fix shipped/verified.** When a fix covers multiple reports, update all matching reviewed-but-open reports in one statement with the same `fixed_in_version` and `resolution_notes`.
5. **Do not auto-process the whole backlog.** Fetch one report at a time (or the specific report the user asks about). Only batch-update when closing a known fix.

## Standard Triage Procedure (One-by-One)

### 1. Fetch the Next Unreviewed Pending Report
Query Supabase using `supabase_supabase:execute_sql`:
```sql
SELECT id, created_at, app_version, calculated_pay, calculated_distance_km,
       calculated_duration_min, verdict, driver_notes, screenshot_url, ocr_raw_text,
       screen_state, error_category
FROM feedback_reports
WHERE status = 'pending' AND reviewed_at IS NULL
ORDER BY created_at DESC
LIMIT 1;
```

If the user asks about a specific report, query that `id` instead and skip the queue selection. Never query all rows or refetch reports with `reviewed_at IS NOT NULL` unless asked.

### 2. Claim the Report as Reviewed
Mark it before spending time on it:
```sql
UPDATE feedback_reports
SET status = 'in_review',
    reviewed_at = now()
WHERE id = '<report_id>'
  AND reviewed_at IS NULL
RETURNING id, status, reviewed_at;
```

### 3. Download and Visually Inspect Screenshot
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

Compare the screenshot with `ocr_raw_text` and the parsed values. Watch for temporal mismatches between the screenshot, OCR text, and stored metrics; report that limitation instead of inventing ground truth when they disagree.

### 4. Compare Ground Truth vs. Parsed Values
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
- **Case D: Already fixed in a newer version**:
  - The report came from an older `app_version` and the defect was already corrected in a later version.
  - Classification: `is_bug = true`, `status = 'resolved'`, `fixed_in_version = '<that version>'`, `resolved_at = now()`.

### 5. Record Triage Verdict in Supabase
For an open bug:
```sql
UPDATE feedback_reports
SET is_bug = true,
    status = 'confirmed_bug',
    is_resolved = false,
    reviewed_at = coalesce(reviewed_at, now()),
    resolution_notes = '<Detailed technical explanation and expected fix>'
WHERE id = '<report_id>';
```
For expected behavior / not a bug:
```sql
UPDATE feedback_reports
SET is_bug = false,
    status = 'not_a_bug',
    is_resolved = true,
    resolved_at = now(),
    reviewed_at = coalesce(reviewed_at, now()),
    resolution_notes = '<Detailed explanation of why the calculation was correct>'
WHERE id = '<report_id>';
```
For a fix already shipped:
```sql
UPDATE feedback_reports
SET is_bug = true,
    status = 'resolved',
    is_resolved = true,
    fixed_in_version = '<version>',
    resolved_at = now(),
    reviewed_at = coalesce(reviewed_at, now()),
    resolution_notes = '<What was fixed and in which commit/version>'
WHERE id = '<report_id>';
```

### Useful queues
- New unreviewed work: `WHERE status = 'pending' AND reviewed_at IS NULL`.
- Reviewed bugs still pending a fix: `WHERE reviewed_at IS NOT NULL AND status IN ('in_review', 'confirmed_bug') AND is_resolved = false`.
- Closed reports (exclude from normal triage): `WHERE status IN ('not_a_bug', 'resolved') OR is_resolved = true`.

### 6. Reproduce with Regression Test
If `is_bug = true`:
1. Add a test case in `RealWorldOfferSimulationTest.kt` or `OfferTextParserTest.kt` with the raw OCR text.
2. Verify that the test fails before the fix and passes after the fix.
3. Keep the 100% unit test pass rate intact.

### 7. Implement Fix & Bump APK
1. Fix domain parser or UI overlay logic.
2. Run `./gradlew test --quiet`.
3. Assemble updated APK `./gradlew assembleDebug` and copy to `dist/uber-profit-analyzer.apk`.
4. Mark all reports covered by the fix as `status = 'resolved'`, `is_resolved = true`, `resolved_at = now()`, `fixed_in_version = '<version>'`.
