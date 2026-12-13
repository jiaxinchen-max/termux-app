# IDE Agent adapter

The Android project tool window hosts a small JSONL adapter around the MIT-licensed
pi coding agent SDK. The upstream engine is executed unmodified in Termux Node;
it is neither embedded in the APK nor loaded as an ART/JVM plugin.

- Upstream provenance: `upstream.json`. The npm tarball is pinned by size and
  SHA256, with its published SHA512 integrity independently checked during audit.
- The APK contains `ide/agent/bridge.mjs`, `policy.mjs`, the MIT license, a pin,
  and npm manifests. `package-lock.json` fixes the dependency closure; its SHA256
  is in `component.properties`. Dependencies retain their npm integrity hashes.
- Installation uses the existing component downloader, private component storage,
  `npm ci --ignore-scripts --omit=optional`, and a separate engine directory for
  each dependency lock. No npm lifecycle scripts or ambient project extensions,
  skills, prompt templates, or context files run automatically.
- Node/npm, ripgrep and fd are Termux packages installed only when needed. The
  installer checks Node startup, updates OpenSSL if required, preserves existing
  conffiles and the legacy apt/lz4 ABI link, and never runs a full package upgrade.
- Android Keystore encrypts the API key in the app's no-backup directory.
  Credentials travel to the engine through stdin and remain in `AuthStorage` in
  memory. They are not placed in argv, child-process environments, project files,
  assets, transcripts, or source control. No built-in key is distributed.
- The provider uses OpenAI Chat Completions with streaming, temperature 0, and
  configurable output limit (8192 by default). No endpoint, model or credential
  is preconfigured: users supply their own service in Preferences → Agent.
  The endpoint/model/key given during development were test fixtures only;
  the alert-parser prompt from the example is not used.
- The input card contains context attachment, tool selection, a model picker and a
  shared send/stop button. Connection settings automatically read the configured service’s `/models` after
  credentials are complete or the model field is opened; Fetch models retries explicitly.
  A dropdown selects discovered IDs, with manual IDs retained if discovery is unavailable.
  No service or model is bundled. Switching models preserves the conversation and
  restarts its engine before the next request, so the actual API model changes.
- Individual tools can be enabled/disabled, including an empty tool set for chat.
  Selections persist on device, are passed into pi's allowed tool list and checked
  again by the tool-call hook. Write/edit/shell/memory mutations still require
  confirmation. Enabling shell allows commands to perform other file operations;
  tool selection is not an OS permission sandbox.
- Read/list/find/grep tools operate inside the canonical project root. The adapter
  rejects traversal and outward/dangling symlinks, blocks common credential files
  and Git internals (including aliases), and excludes those files from recursive
  grep. Search scope is narrowed through `path`; the adapter reserves grep's
  `glob` for these exclusions.
- Write/edit and every shell command require a user confirmation. Shell commands
  retain Termux permissions: this is a visible approval boundary, not an OS
  sandbox. No automatic approval mode is enabled.
- Sending saves open buffers; the editor is read-only during a turn. On completion
  clean project buffers and the tree refresh; SDK source tabs and unsaved changes
  are preserved.
- Upstream `SessionManager` persists the actual model/tool conversation as JSONL,
  including its compaction state. A fresh client/engine restores it before the next
  request; history is not merely a transcript display. A per-conversation file lock
  prevents concurrent model writers. The UI checkpoint is atomically saved with
  metadata, last prompt, plan, title and interruption state.
- History supports resume, rename, delete and new conversations. An interrupted
  task is restored as interrupted and waits for another user message; it is never
  automatically replayed. Deleting a chat preserves project files and memories.
- Long-term project facts and cross-project user preferences are separate Markdown
  files under `no_backup/ide-agent`, outside the replaceable engine directory.
  Both have view/edit/clear dialogs in the Agent menu. The `memory` tool can read,
  remember or forget exact entries; every model-initiated change requires approval.
  Memories are included in subsequent requests to the user's configured service.
- Opening Agent creates a project-root `AGENTS.md` only if absent, from the bundled
  Termux/Bionic build/run guide. Existing instructions are never replaced. The guide
  covers Android/Gradle/aapt2/adapted NDK, JVM console, native CMake/X11 and Algorithm
  judge workflows; it does not contain a developer machine address or credentials.
- Each engine launch attaches an explicit, credential-free snapshot of the selected
  JDK/SDK/Gradle, process ABI, inherited build environment and installed tool/SDK
  directory presence. The default guide is included once even for projects with
  custom instructions. Presence is not reported as successful compilation. Linux
  projects receive the same SDK-free environment as IDE project capabilities.
- Root and applicable nested `AGENTS.md` files are loaded through the existing
  project path policy. Newly discovered child instructions block a pending edit
  until the next model request has received those instructions. User requests and
  tool authorization take precedence over remembered facts/project text.
- The `update_plan` tool maintains up to eight steps with one in progress. Plans
  persist in SDK entries and UI metadata and are visible from the plan strip/menu.
- Known API credentials are redacted from outbound message bodies, SDK journal
  messages/compaction summaries, UI checkpoints and plans; auth remains in memory.
  Conversation and memory data stay in app-private no-backup storage. Clearing
  model connection settings does not silently delete conversation data.
- Bounds: displayed transcripts retain the latest 160,000 characters; the SDK
  journal retains model context/compaction and is limited to 32 MiB per file on
  restore. Each memory has a 16,000-character budget. Automatic context compaction
  is handled by pi. This is bounded local memory, without a separate vector index.
- The existing native process supervisor owns the engine/install process trees.
  Closing, stopping, process death and deadlines do not terminate shared IDE or
  terminal processes. A turn is bounded to 15 minutes; commands to 300 seconds.

This is a project coding agent, not inline completion. Android, Linux and
Algorithm projects use the same tool window. Users can pin it within the existing
eight-tool limit or open it from More. Connection settings are also under
Preferences → Agent.

Updating the engine requires auditing the npm package/revision/license, regenerating
the dependency lock on the device or remote builder, updating pins, and rerunning
the targeted settings/toolbar, device policy, tool-loop and UI approval tests.
Standalone JVM component builds and local containers are not involved.

Model discovery reuses the basic toolchain's Termux curl without installing pi/Node
or relaxing the app-wide Android cleartext policy. It sends only GET /models to
the supplied API base, allows HTTP/HTTPS with normal TLS verification, disables
user curlrc and redirects, bounds time/body/list size, and reaps its supervised
process on dismissal or input changes. Keys travel through stdin, are not placed
in argv/logs, and are reused from encrypted settings only for the same normalized
service URL. Lookup does not save configuration or send chat/project content.
The returned list advertises model IDs; it is not a chat/tool capability probe.

During a turn, Send queues an additional instruction using pi's public `steer()`
API. It joins the next model step after the current response/tool calls; typing
alone remains a draft. Send and Stop are separate controls. Up to eight pending
messages (64,000 characters total) are accepted, including while the engine starts.
The transcript records an instruction when pi consumes it; Stop records any
unconsumed messages as cancelled. Messages arriving at the final-turn boundary
are started through pi rather than left stranded in its queue.

Text deltas refresh at most once every 60 ms without postponing the next refresh.
The transcript follows new text without moving input focus; scrolling up pauses
following, and returning to the bottom resumes it. The Agent composer uses the
IDE's existing IME translation controller: the workspace keeps its measured size
and moves upwards to reveal the entire composer, then returns when the IME hides.

Agent transcripts are rendered with the already packaged Markwon 4.6.2
(Apache-2.0), using CommonMark core and the existing strikethrough extension.
Headings, emphasis, lists, quotes, links, inline code and fenced code blocks
render during streaming and when restoring history. Soft line breaks remain
visible, code colors use the IDE palette, and selectable text remains available.
Markdown parsing runs on one panel-owned worker with one coalesced pending
snapshot; completed streaming snapshots are displayed even while newer tokens
arrive. Replaced history invalidates older results, and detaching cancels work.
No WebView, image network loader, extra parser payload or dependency version is
introduced; transcripts and pi's actual model context retain their original data.
