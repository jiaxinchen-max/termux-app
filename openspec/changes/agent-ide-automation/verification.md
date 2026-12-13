# Verification — 2026-12-13

- Local Android SDK, Corretto 17, Gradle 8.7 offline, no daemon, two workers,
  arm64-v8a: `:app:assembleDebug :app:assembleDebugAndroidTest` passed.
- Six `IdeAgentSettingsTest` checks passed: modes/defaults, serialization,
  preserved choices/reasoning, legacy schema migration and invalid configuration.
- emulator-5554: three targeted UI/policy/lifecycle tests passed in 19.019 s.
  Manual required edit/control confirmation; Accept edits bypassed only file-edit
  confirmation; Plan blocked writes and control. Mock session tests verified two
  concurrent children, refusal of a third, cancellation and disposal of all three
  created sessions. Composer test covered mode selection and Activity recreation.
- Explicit version-2 tool selection and legacy tool migration passed in the
  initial device run. Tests use injected/isolated model settings or the existing
  durable UI-state recovery rule; no real model service was called.
- Real installed pi SDK → host IDE bridge → foreground build/run/GDB loop passed
  in 45.687 s: prepare missing tools, fail C compilation, read the compiler error,
  edit the faulty statement, rebuild successfully, run in the embedded console
  and read `AGENT_IDE_OK`, complete an independent read-only child (`AUDIT_OK`),
  set a source breakpoint, launch GDB, stop, step, read local value 42, continue
  and verify successful job completion. Auto required zero approvals in this
  non-installing workflow. Temporary projects and owned processes were cleaned.
- Both bridge modules pass `node --check`; `git diff --check` passes.
- Delivery is zip-aligned for 16KiB pages, signed with the existing delivery
  certificate and checked for payload equality with Gradle output. APK growth
  is 16,460 bytes over the previous IME-fix delivery; the optional pi engine was
  not changed or embedded. Hash and size are in `evidence/delivery.json`.
- Updated Xiaomi 11 through its configured ADB server. Normal UI inspection
  confirmed all four modes and the IDE/subagent tool entries. Dialogs were
  cancelled without selecting or saving anything; the encrypted model settings
  file's SHA256 remained unchanged. No ActivityScenario or real model request
  ran on the phone. A normal system wake/dismiss request cleared its nonsecure
  lockscreen before inspection; no unlock credential was used.

Failures found and corrected during the real loop:

- Replaced unsupported Android `ConcurrentHashMap.newKeySet()` usage.
- Changed an overly short fixture API key which correctly triggered credential
  redaction in a similarly named build target; retained production redaction.
- Added missing native GDB dependencies to profile-specific tool preparation.
  Old readline satisfied an unversioned package dependency but lacked
  `rl_eof_found`; preparation now updates readline with an unusable/missing GDB
  and verifies debugger startup. No full Termux upgrade was performed.
- Debug status now includes failed job state. Startup failures include bounded
  debugger stderr instead of only reporting that the process ended.

Boundaries: actual new loop coverage is C console/native GDB. Android build,
install and launch use existing IDE paths; Android application debugging is not
connected. Child sessions are independent read-only analysis, not concurrent
source editors. Shell Auto retains Termux process permissions, not an OS sandbox.
