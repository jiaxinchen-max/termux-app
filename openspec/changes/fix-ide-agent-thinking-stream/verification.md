# Verification — 2026-12-13

- Read the actual Xiaomi 11 UI and only structural SDK journal information.
  Its last two blank responses ended with `length`, containing 25,035 and
  25,480 thinking characters and no answer text. Configured output limit was
  8192. This was output-budget exhaustion, not an observed network timeout.
  Original prompts, reasoning, screenshots and connection details remain private.
- Bridge now forwards thinking and tool-argument character-count activity at
  most every 200 ms. Placeholder state is transient and never prefixes answers
  or becomes model context. `length`/empty responses show explicit incomplete
  notices; earlier truncated SDK history also renders a notice. The UI keeps
  reasoning separate from answer text and no longer reports a blank result as
  a normally completed answer. Retried responses reset their outcome state.
- Five chat/history host tests passed, covering source branching, tool/answer
  separation, placeholder replacement and restored thinking-only truncation.
- Two emulator-5554 SDK/UI tests passed in 27.093 s: normal continuous text and
  steering; delayed reasoning-only SSE with `length`, live progress in the
  actual assistant row, explicit final notice and restored notice. The first
  reasoning UI attempt accidentally replaced the panel's listener with a test
  listener; retaining the real UI listener resolved the test setup failure.
- Xiaomi 11 opt-in configured-provider probe passed in 15.994 s. Used the
  existing endpoint/model/reasoning configuration in memory, limited this short
  diagnostic request to 512 output tokens, disabled tools and used a temporary
  isolated Plan conversation. Live activity arrived after 14,780 ms, live answer
  text after 15,811 ms, and completion after 15,848 ms. The assistant returned
  STREAM_PROBE_OK without output exhaustion. Encrypted settings matched exactly
  before/after; the temporary conversation was removed. No original conversation,
  source file or tool operation was sent to the service by this probe.
- Returned to the original phone Agent through normal UI without sending a
  prompt; both old thinking-only truncations now have a visible output-limit
  notice. No ActivityScenario ran on the phone. No model settings were changed.
- Offline local SDK arm64-v8a build and test APK assembly passed (Corretto 17,
  Gradle 8.7, no daemon, two workers). Existing signer, 16KiB alignment and payload
  equality verified. APK size remains 46,866,682 bytes; optional payloads unchanged.
  JavaScript syntax and `git diff --check` passed. Delivery hash is recorded.

The adapter does not force thinking off, increase the user's output allowance,
silently replay an exhausted request, or relax the existing whole-turn timeout.
Long thinking may still consume the entire provider output budget; the user can
reduce/disable thinking or adjust the configured output limit. Only the bounded
probe validates the actual service; completion of the user's coding task is not
claimed by that probe. Changes are not committed or pushed.
