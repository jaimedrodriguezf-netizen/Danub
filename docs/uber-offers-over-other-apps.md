# Detect Uber offers while using other apps

Danub requests whole-screen capture so its existing OCR scanner can see visible Uber offers over Maps, Waze, or another foreground app. This does not add support for inDrive or other ride platforms.

## Quick path

1. Enable Danub's accessibility and floating-window permissions.
2. Activate the OCR reader and accept Android's screen-sharing confirmation. On Android 14 and later, Danub requests the entire default display rather than a single app. Older Android versions retain their existing capture flow.
3. Keep Uber online and allow Uber to show floating offers or notifications over other apps.
4. Open another app. A visible Uber offer can be inspected by the existing background scanner; an offer hidden inside Uber cannot be read from the screen.

## Privacy and limits

- Whole-screen capture can include private content from other apps. Stop the OCR reader before opening sensitive content or when monitoring is no longer needed.
- Android consent remains mandatory; this change does not silently start capture or bypass protected screens.
- Device manufacturers may override the full-display request. If the system still offers a capture scope selector, choose the entire screen.
- If the current capture session shares only Uber, stop and reactivate the OCR reader to request a new session.
- Background scanning and floating-window detection already exist; this change adjusts capture scope, not offer parsing or scan timing.

## Device verification

With Uber online, check a visible Uber offer both inside Uber and above another foreground app. Confirm that canceling Android's permission dialog does not start OCR, that stopping the reader ends capture, and that pre-Android-14 devices keep their previous consent flow. These checks require a device or emulator and are not established by JVM unit tests.

Reference: [Android media projection and app screen sharing](https://developer.android.com/media/grow/media-projection#opt_out).
