# Verification — 2026-12-13

- Phone evidence: LinuxQtApp job fca582b8-5a05-4a82-b7ac-fd785e768db1 was stuck
  cancelling. Supervisor PID 15870/birth 259138790 was absent; no native result
  or cleanup phase existed. The only live same-UID process was the new Android
  app. The exact recorded X85 socket and lock inodes still existed. This is a
  stale task after app/process termination, consistent with APK update history.
- Added a fail-closed cold-start proof. Live original owner, same/older app,
  independent processes, older descendants and broken ancestry block recovery;
  a newer host and its verified child tree are preserved. Reused PIDs are not
  signalled. Native success semantics and supervisor.result remain unchanged.
- Ten host tests passed: process identity/ancestry/restart/reused-PID cases,
  X11 ownership/replacement preservation and existing close/retry/deadline tests.
- emulator-5554: one targeted /proc test passed (0.028 s). A live owner was
  rejected; a dead owner allowed deletion of only its recorded resource while
  a replacement remained. Recovery audit existed, but native success/result did
  not. No UI or user model configuration was changed by this test.
- SDK APK/test assembly passed offline with Corretto 17, Gradle 8.7, two workers,
  no daemon and arm64-v8a. Existing delivery signer, 16KiB alignment and payload
  equality were verified. APK 46,866,682 bytes (+4,096); no component payloads
  changed. Hash is recorded separately.
- Updated Xiaomi 11; normal UI opened LinuxQtApp and confirmed Close project.
  The welcome screen returned in 3.29 seconds including UI dump/transport time.
  The actual old job is interrupted, with a distinct recovery audit; old X11
  files are absent, and no supervisor.result was manufactured. Nine project
  files have identical aggregate SHA256 before/after (build/cache directories
  excluded). The project itself was not deleted. No phone ActivityScenario,
  ADB restart, emulator restart or real model request was used.
- `git diff --check` passed. Temporary duplicate APK was removed after hash
  comparison. Changes are not committed/pushed in this task.

Recovery deliberately remains blocked if independent old same-UID processes
survive, process inspection is unavailable, or a newer host cannot be proved.
Their identities/resources are preserved; errors identify the blocking condition.
