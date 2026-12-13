# Verification — 2026-12-13

- Reuse: unmodified MIT pi coding agent 0.73.1 SDK, upstream revision
  `781152fc24841dc54b22284514604048ebe5e2c9`. The first-party code is an Android
  tool window and JSONL adapter; upstream handles context, tool execution and the
  model loop. The APK contains no upstream engine or node_modules payload.
- Test service: user-supplied OpenAI Chat Completions endpoint/model. Identifiers
  are omitted because this was a development fixture only. Real SSE responses and
  actual tool/function calls worked.
  The alert-parser system prompt in the example was not used.
- The root npm tarball's SHA512 matches published integrity; SHA256/size are pinned
  for the shared component downloader. The dependency lock has 197 entries and
  its own SHA256 pin. Device `npm ci` installed 183 packages with optional native
  packages and lifecycle scripts disabled. Node 24.23.0 is a device Termux package.
- On the existing bootstrap, Node required OpenSSL 3.6.5 and the new lz4 package
  removed the old apt `.so.1` alias. Only the necessary packages/ABI compatibility
  were repaired; the user's openssl.cnf was preserved. No full system upgrade ran.
  The final `dpkg --audit` output was empty.
- Six host checks passed: configuration endpoint/output validation (2), existing
  workspace toolbar behaviors (4). APK/androidTest SDK builds passed locally.
- Five bounded device checks on emulator-5554 passed: encrypted credential import
  (0.027s), locked optional runtime install (12.626s), real model read/edit/bash
  (15.324s), file path/secret/alias policy (5.326s), and actual UI send/approve,
  read-only editor, open-buffer refresh and rotation (27.333s). The UI case used
  the positive confirmation button rather than bypassing the production dialog.
- The real-model fixture changed `value=41` to `value=42`, ran `cat input.txt`, and
  returned `AGENT_TEST_PASSED`. The UI fixture independently confirmed an edit,
  refreshed the opened document and retained the conversation after recreation.
  Both fixtures were deleted; existing user projects/settings were preserved.
- Settings are encrypted via Android Keystore in app no-backup storage. The
  temporary device/host plaintext import files were deleted. Secrets are absent
  from sources/assets, argv and tool environments; log output is redacted.
- Final host APK: 46,677,639 bytes, +53,781 bytes over the prior delivery. SHA256
  `4871abbde1e58d7230f400f168a96579aec005a62cef030d0a27b120e30bfd12`.
  Baseline signing certificate, 16KiB alignment, non-signature ZIP payload equality
  and final adapter/policy/pin asset equality all passed. Preserve-data installation
  of this final APK succeeded.
- The optional engine occupies 262,220 KiB on the device. An earlier prototype
  directory was removed only after proving the active engine used the separate
  `pi-0.73.1-c53ba427e180` directory. No Agent processes remained after verification.
  One broad recursive size scan exceeded its deadline; the ADB client was reaped.
  The bounded scan of the single retained engine completed. No ADB server or
  emulator restart was used.
- Screenshot: `panel.png`. The final screenshot was visually inspected. Detailed
  structured record: `verification.json`. Local build/install diagnostics remain
  in `/private/tmp/ide-agent.ryjs0y`; no local containers or standalone JVM component
  compilation were used. This change is not committed/pushed yet.

Limits: conversations are in memory (rotation survives; project close/process
death ends them). Every mutation and shell command requires confirmation. Shell
commands have Termux permissions, not an OS sandbox; a turn is limited to 15
minutes and a command to 300 seconds. Inline completion remains a separate IDE
language-service feature.

Follow-up correction: the supplied service was for testing only. Product defaults
are now empty and the device test credentials are cleared; see
`user-provided-configuration.json` for the replacement APK and configuration UI checks.
