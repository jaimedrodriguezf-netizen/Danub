# Detect Uber offers while using other apps

Danub requests whole-screen capture so its existing OCR scanner can see visible Uber offers over Maps, Waze, or another foreground app. This does not add support for inDrive or other ride platforms.

## Quick path

1. Enable Danub's accessibility and floating-window permissions.
2. Activate the OCR reader and accept Android's screen-sharing confirmation. On Android 14 and later, Danub requests the entire default display rather than a single app. Older Android versions retain their existing capture flow.
3. Keep Uber online and allow Uber to show floating offers or notifications over other apps.
4. Open another app. A visible Uber offer can be inspected by the existing background scanner; an offer hidden inside Uber cannot be read from the screen.

## Offer persistence while using another app

When a Uber offer appears as a floating card over Maps, Waze, or any other foreground app, the offer result now stays visible until the card is confirmed absent across **all** visible windows. Prior to this fix, the accessibility watchdog only checked the active foreground window; because that window was the third-party app, the card was never found and the overlay was cleared after roughly half a second.

Furthermore, incomplete scans do not count as proof of absence: if the active third-party window is scanned successfully without a card, but the subsequent floating-window query fails or is unavailable, the overlay is retained rather than dismissed.

| Scenario | Before fix | After fix |
|---|---|---|
| Uber offer floating over Maps | Result clears in ~0.5 s | Result persists until card is gone or accepted |
| Uber offer in foreground Uber app | Correct | Unchanged |
| Offer dismissed by driver (tap X / Decline) | Cleared correctly | Cleared correctly |
| Active non-Uber window checked, floating window query throws/fails | Cleared prematurely | Held conservatively as unknown, overlay retained |
| Accessibility API temporarily unavailable | May clear prematurely | Held conservatively, retried next cycle |

Timing is unchanged: the watchdog still checks every 400 ms and requires two consecutive absent checks (~800 ms) before clearing the overlay.

## Floating card layout and viewport safety

When an offer appears as a floating bottom card over another app (or inside Uber), Danub draws an inset-safe rounded border and two indicator lines directly above the card:
- **Line 1 (Top)**: Zone badge and sector name (e.g. `[ 🚲 CICLOPASEO · CORREDOR CERRADO ]` or `[ 🔴 PELIGRO · LA MENA ]`).
- **Line 2 (Bottom)**: 3 metric chips: Pickup (`1.3k 6m`), Gross rate (`$0.35/km`), and Effective hourly rate (`$4.37/h`).

### Safe boundaries and truncation

The overlay enforces strict viewport and display-inset constraints:
- **Horizontal containment**: Both ends of the border, the zone pill, and the metric chips are clamped within `safeLeft` and `safeRight`. Labels that exceed available width (e.g. long sector names or large font scale) are cleanly truncated with an ellipsis (`…`) rather than spilling off-screen.
- **Vertical safety**: Line 1 and Line 2 are guaranteed to stay above the card top and separated without vertical collision, even when the card is positioned near the top of the screen.
- **Inset-safe bottom border**: The border rectangle is clamped against `safeBottom` (accounting for the navigation bar or gesture pill), preventing the border from protruding below the floating card or off-screen.
- **Unobstructed native actions**: Native Uber controls (**“Me interesa”** and the **X** button) remain completely uncovered and directly tappable.

### Moved identical offer refresh

If an active offer card moves or resizes (or when authoritative accessibility coordinates arrive after initial OCR), Danub updates the overlay layout without resetting the 10-second auto-dismiss watchdog or queuing duplicate timers. Stale updates queued before an offer dismissal are dropped to prevent resurrecting cleared cards.

| Event | Layout update | Auto-dismiss timer | Watchdog request | Stacking reorder |
|---|---|---|---|---|
| New offer detected | Yes | Reset (10s) | Requested | Safe re-attach |
| Same offer moved / resized | Yes | Kept running | Not requested | No-op (no churn) |
| Same offer identical position | No-op | Kept running | Not requested | No-op |
| Stale update after dismissal | Ignored | Ignored | Ignored | Ignored |

## Window stacking and OEM z-order

Android manages floating windows (`TYPE_APPLICATION_OVERLAY`) in window-addition order. Because simple canvas invalidation redraws only within an existing window surface without raising its layer, Danub reattaches its non-touchable overlay on new offers so it renders above previously attached windows without requiring privileged APIs or accessibility overlay workarounds.

> **Note on OEM z-order**: While re-adding raises the window under standard Android WindowManager, proprietary OEM window managers (e.g. MIUI/HyperOS, One UI, ColorOS) handle floating multi-window stacking with vendor-specific policies. Verifying that the overlay remains strictly on top of floating Uber cards requires testing on an actual physical device.

## Privacy and limits

- Whole-screen capture can include private content from other apps. Stop the OCR reader before opening sensitive content or when monitoring is no longer needed.
- Android consent remains mandatory; this change does not silently start capture or bypass protected screens.
- Device manufacturers may override the full-display request. If the system still offers a capture scope selector, choose the entire screen.
- If the current capture session shares only Uber, stop and reactivate the OCR reader to request a new session.
- Background scanning and floating-window detection already exist; this change adjusts the dismissal check, not offer parsing or scan timing.

## Device verification

With Uber online, check a visible Uber offer both inside Uber and above another foreground app. Confirm that canceling Android's permission dialog does not start OCR, that stopping the reader ends capture, and that pre-Android-14 devices keep their previous consent flow. These checks require a device or emulator and are not established by JVM unit tests.

Reference: [Android media projection and app screen sharing](https://developer.android.com/media/grow/media-projection#opt_out).
