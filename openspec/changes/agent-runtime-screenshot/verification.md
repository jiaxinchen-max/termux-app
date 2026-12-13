# Verification — 2026-12-13

- Local SDK/Corretto 17/Gradle 8.7, offline, no daemon, two workers, arm64-v8a:
  APK and Android test APK assembly passed. Six settings unit checks passed.
  All three bridge modules pass Node syntax checks; `git diff --check` passes.
- emulator-5554, three targeted device tests passed in 9.704 seconds:
  tool-schema migration retains explicit disabled screenshot selection;
  all four modes allow read-only capture while existing mutation rules remain;
  typed JPEG/base64 and image URLs survive short-key credential redaction while
  normal text is still redacted; child limits/cancellation/disposal still pass.
- The actual installed pi 0.73.1 SDK called IDE prepare/run on a temporary GTK
  project, launched its real X11 window, requested `ide_screenshot`, and sent a
  real JPEG `image_url` to the loopback model provider. The provider decoded
  640×376 pixels, 6,271 bytes, and sampled red/green/blue counts 3,872/3,784/3,872.
  The fixture image was visually inspected: the RGB window and black X11 area
  are present; IDE/chat/system UI is excluded. No external model was called.
- Closing the graphical test now finishes normally; the final owned task is
  cancelled with a finished timestamp, and the temporary project/session is
  removed. The earlier close crash was a late X11 callback into a detached
  toolbar. Destroyed runtime callbacks are ignored; Binder death recipients are
  unlinked and queued callbacks validate connection/lifetime before disconnecting.
- The initial test also incorrectly waited for a console-only program-started
  flag; it now waits for graphical run phase and then verifies actual pixels.
  After that failed run's Android process crash, its exact owner PID/birth,
  session descendants and task paths were checked absent; only its recorded
  socket/lock inode was removed and its status marked interrupted. Original
  state is preserved, and no successful cleanup result was fabricated.
- Packaging verifies the existing signing certificate, 16KiB alignment and
  payload equality with Gradle output. Host APK is 46,862,586 bytes, +4,096 over
  the preceding automation delivery. Engine/plugin payloads were unchanged.
- Updated Xiaomi 11, then used normal UI to inspect the selectable screenshot
  entry. Existing encrypted model configuration hashes matched before/after;
  no real model request or ActivityScenario was run on the phone. Failed-run
  fixture sources were removed after matching their exact SHA256; original task
  logs and recovery audit remain. Duplicate temporary host APK was removed after
  matching the delivery hash.

Scope: only the current embedded X11 viewport. Native-size scrolling captures
the visible area. No console, external Android app, whole-display screenshot,
click/input automation or child-agent capture is claimed. Model services must
accept image input; API failures remain visible. Images are retained in private
SDK conversation history, with only metadata in the visible tool transcript.
