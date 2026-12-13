# Verification — 2026-12-14

- Corrected the previous diagnosis: the app's unsolicited 8192 request cap could
  exhaust thinking-only responses. Changing the model's thinking setting should
  not be required to compensate for that client default.
- New connections default to zero/blank, meaning no output-limit field on the
  wire. The legacy unversioned 8192 default loads as zero without rewriting
  credentials. Versioned explicit 8192 remains explicit; other saved custom
  values survive. Positive explicit values no longer have the 32768 app ceiling.
- A final transport adapter reuses the pinned pi-ai OpenAI-compatible provider.
  After earlier payload hooks, it removes max_tokens/max_completion_tokens/
  max_output_tokens unless the user explicitly set a limit. This also handles
  child sessions and the direct completeSimple path used by SDK compaction,
  which bypasses the Agent extension hook. SDK model metadata is separate from
  the transmitted request. No engine fork, new dependency or payload was added.
- Seven settings host checks passed, including default/legacy/explicit behavior,
  negative input rejection and accepting five million as an explicit value.
- emulator-5554: four device checks passed in 17.914 s. Real parent and independent
  child HTTP requests omitted all three limit fields. Direct SDK completeSimple
  injected maxTokens=8192 and its payload hook injected 7000; the provider
  boundary removed both defaults. Explicit 5,000,000 was sent unchanged. Legacy
  encrypted settings migrated while retaining credentials. Thirteen existing
  OpenAI/Qwen/Qwen-local thinking mappings still sent the expected parameters.
- Initial device checks exposed import-only ESM package exports. Fixed-version
  runtime module paths replaced CommonJS resolution; the SDK remains unmodified.
- Xiaomi 11 updated and its configured provider passed a short, isolated Plan
  probe with tools disabled and no request output cap. Effective saved limit=0,
  request limit=0 (omitted, not max_tokens:0); activity at 14,260 ms, answer at
  15,302 ms, completion at 15,324 ms. Assistant returned STREAM_PROBE_OK without
  truncation. Original encrypted configuration bytes matched before/after;
  temporary test conversation was removed. No project or original chat was
  included in this probe.
- Normal phone UI confirmed the output-limit setting is blank/server-default.
  Cancelled the dialog without saving and confirmed settings hashes unchanged.
  No phone ActivityScenario, shared ADB/server restart or model-setting change.
- Offline arm64 local SDK assembly, existing signer, 16KiB alignment and payload
  equality passed. APK remains 46,866,682 bytes; hash recorded separately. JS
  syntax and git diff checks passed. Temporary duplicate APK removed after hash
  comparison. Changes are not committed/pushed.

Existing request/whole-turn/child time deadlines and concurrency/request-count
limits are unchanged. They are separate from output token limits. The service
now owns the default output policy; no unlimited server capacity is claimed.
