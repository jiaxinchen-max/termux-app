# IDE Agent adapter

The Android project tool window hosts a small JSONL adapter around the MIT-licensed
pi coding agent SDK. The upstream engine is executed unmodified in Termux Node;
it is neither embedded in the APK nor loaded as an ART/JVM plugin.

- Upstream provenance: `upstream.json`. The npm tarball is pinned by size and
  SHA256, with its published SHA512 integrity independently checked during audit.
- The APK contains `ide/agent/bridge.mjs`, `policy.mjs`, `ide-tools.mjs`, the MIT license, a pin,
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
  optional user-selected output limit (blank/server default by default). No endpoint, model or credential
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
  again by the tool-call hook and host IDE dispatcher. The selected execution mode
  controls confirmation. Enabling shell allows commands to perform other file operations;
  tool selection is not an OS permission sandbox.
- Read/list/find/grep tools operate inside the canonical project root. The adapter
  rejects traversal and outward/dangling symlinks, blocks common credential files
  and Git internals (including aliases), and excludes those files from recursive
  grep. Search scope is narrowed through `path`; the adapter reserves grep's
  `glob` for these exclusions.
- Manual is the default: reads run directly; edits, shell, IDE control and memory
  changes require confirmation. Accept edits also permits write/edit directly,
  while execution still requires confirmation. Auto permits edits, shell, IDE
  control and memory changes directly. Plan prohibits mutations, shell, building
  and debugger control; it permits reading, planning and read-only delegation.
  APK installation always requires confirmation and uses Android's system installer.
  Shell commands retain Termux permissions; the working directory is not an OS
  sandbox. Mode changes are disabled while a turn is running and take effect on
  the next engine launch. Legacy settings migrate to Manual.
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
  remember or forget exact entries; changes follow the selected mode's policy.
  Memories are included in subsequent requests to the user's configured service.
- Outside Plan mode, opening Agent creates a project-root `AGENTS.md` if absent, from the bundled
  Termux/Bionic build/run guide. Only recognized pristine shipped templates are
  upgraded; customized project instructions are preserved. The guide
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
  terminal processes. Task and API response budgets default to unlimited; per-connection positive seconds enable limits. Shell commands have no injected default timeout. Explicit command timeouts remain supported.

This is a project coding agent, not inline completion. Android, Linux and
Algorithm projects use the same tool window. Users can pin it within the existing
eight-tool limit or open it from More. Model service connections are managed only
under Termux UI Settings → Agent → Model connections. Add/edit/delete named services
and select one global active connection there. Chats can choose models from that
connection, but cannot add or switch service connections. Switching stops old
clients and preserves page/project histories and memories. The original encrypted
settings file stores the active connection plus encrypted inactive profiles;
legacy single-service settings migrate on the first write. Stale option saves
carry a connection ID and cannot overwrite a newly activated service.

Updating the engine requires auditing the npm package/revision/license, regenerating
the dependency lock on the device or remote builder, updating pins, and rerunning
the targeted settings/toolbar, device policy, tool-loop and UI approval tests.
Standalone JVM component builds and local containers are not involved.

IDE tools reuse the existing Android foreground build service and synchronized
project model rather than synthesizing shell build commands:

- `ide_status` reports the current project, job, Gradle tasks/application variants,
  Linux targets and debugger snapshot. Android projects must sync before selecting
  a model task or launch target.
- `ide_build` starts sync/build/make/clean/rebuild or a task present in the Android
  model. Linux supports build/clean/configure/prepare/check; prepare installs only
  that profile's missing tools, including native debugger dependencies.
- `ide_wait` waits at most 60 seconds and returns the real job state. Submission
  is not completion. `ide_logs` reads bounded build/console output, or Android
  runtime output received through the existing project application log bridge.
- `ide_run` uses the embedded Program pane for Linux/Java/GTK/Qt and the selected
  solution file for Algorithm projects. Android start launches an installed model
  application; install opens the system installer and reports that user action is
  required. Stop is scoped to the current project's IDE job.
- `ide_debug` reuses Linux Java JDI/native GDB: breakpoints, pause/continue,
  stepping, thread/frame selection and local-variable/child inspection. Snapshots
  include pause IDs and job state; callers must query after submitted commands.
  Android application debugging is not connected.
- `ide_screenshot` copies the current project's active embedded X11 Surface via
  Android PixelCopy, including GPU-rendered contents. It expands the Program
  pane and returns the presented viewport, not the IDE, system display, other
  applications or off-viewport content in native-size scrolling mode. Console
  projects use `ide_logs`; external Android app capture is not supported.
  Project/job/request identities are checked before and after capture. An
  unready, changed or ended surface fails explicitly. There is no ADB, root,
  MediaProjection permission or new native capture engine.
  The image is sent as a pi image tool result, converted by the existing SDK
  to an OpenAI-compatible `image_url`, with timestamp, dimensions and job ID as
  text metadata. The user's model service must support visual input; unsupported
  services retain their API error rather than silently substituting a text path.
  Capture is read-only in all four modes, can be disabled in tool selection and
  is not exposed to child agents. The maximum output edge is 256–1600 pixels
  (1280 default), JPEG is bounded to 240 KiB, startup is bounded, and temporary
  bitmaps are recycled. Images remain in the private SDK conversation for model
  context/history; only text metadata enters the displayed tool transcript.
  Binary image payloads are preserved during credential redaction; normal text
  still redacts configured credentials. No screenshot is written into a project
  or published automatically.

IDE requests carry unique ownership IDs. Closing/stopping the Agent cancels its
pending and active jobs and closes its worker; unrelated IDE jobs are preserved.
The Android host verifies project ownership, tool selection, Plan/child read-only
permissions and matching manual approvals in addition to the JavaScript gate.
The Agent can therefore read a failed compilation, edit the source, rebuild,
run and inspect/debug it through the same IDE paths used by the user.

`subagent` creates a real independent pi SDK session with the same model and
thinking settings, separate in-memory context and shared read-only project files.
It has no edit/shell/build/control or nested delegation tools. Spawn returns an
ID; wait/list/cancel collect and control it. Limits are two concurrent sessions,
eight retained results and eight model requests per child, with
the same optional user-selected output limit as the parent. Parent completion/stop cancels outstanding
children; sessions are aborted and disposed. The UI shows the active count and
offers a child-status list. Child conclusions are reports, not verified edits.

Model discovery reuses the basic toolchain's Termux curl without installing pi/Node
or relaxing the app-wide Android cleartext policy. It sends only GET /models to
the supplied API base, allows HTTP/HTTPS with normal TLS verification, disables
user curlrc and redirects, bounds time/body/list size, and reaps its supervised
process on dismissal or input changes. Keys travel through stdin, are not placed
in argv/logs, and are reused from encrypted settings only for the same normalized
service URL. Lookup does not save configuration or send chat/project content.
The returned list advertises model IDs; it is not a chat/tool capability probe.

By default no `max_tokens`, `max_completion_tokens` or `max_output_tokens` is
sent. The final transport adapter reuses the pinned OpenAI-compatible provider
and removes SDK-injected limits after payload hooks, covering parent, child and
SDK compaction requests. Positive values explicitly entered in connection
settings are sent without the former 32768 ceiling. Zero/blank means server
default; it does not send zero. Legacy unversioned 8192 defaults migrate to zero
without rewriting credentials; new explicit 8192 values remain explicit. The
model metadata used by SDK bookkeeping is not a wire-output cap. Provider
constraints and explicitly configured whole-turn/child time deadlines remain separate.

During a turn, Send queues an additional instruction using pi's public `steer()`
API. It joins the next model step after the current response/tool calls; typing
alone remains a draft. Send and Stop are separate controls. Up to eight pending
messages (64,000 characters total) are accepted, including while the engine starts.
The transcript records an instruction when pi consumes it; Stop records any
unconsumed messages as cancelled. Messages arriving at the final-turn boundary
are started through pi rather than left stranded in its queue.

Model and reasoning share one compact pill. It opens an anchored rounded card
with a blue discrete Material Slider, a model-switch row and a reset-to-server-
default icon. Releasing the slider commits the selection; its current level is
previewed while dragging. The model name truncates before the level so the level
remains visible on narrow screens. Its protocol is configured in Agent settings. OpenAI-compatible effort levels are server default, off, minimal,
low, medium, high and extra high; off maps to `reasoning_effort: "none"`. Qwen
uses the pinned SDK's `enable_thinking` format, or `chat_template_kwargs` for
local Qwen endpoints, and exposes only default/off/on. Server default sends no
thinking override, preserving existing connections. Unsupported levels/formats
remain service errors rather than silently falling back. Model and tool changes
preserve the selection. The provider session receives the selected thinking
level; reasoning requests retain the SDK/server temperature instead of forcing
zero. These controls do not replace the configured output-token limit.

Text and thinking deltas refresh at most once every 60 ms without postponing
the next refresh. Thinking content has its own collapsible row: expanded while
first streaming, collapsed when restoring history. It is not mixed into answer
text. The header reports the current phase without replacing content with
character counts. Unfinished tool arguments remain a status indicator.
A provider `length` finish reason produces an explicit incomplete-output notice,
including after restoring an old thinking-only journal entry. It is not reported
as a successful empty reply or network timeout. The adapter does not change saved
thinking settings, retry exhausted responses or extend the whole-turn deadline.
The transcript follows new text without moving input focus; scrolling up pauses
following, and returning to the bottom resumes it. The Agent composer uses the
IDE's existing IME translation controller: the workspace keeps its measured size
and moves upwards to reveal the composer above the system IME and virtual keys.
Virtual keys reserve baseline space inside the Agent pane; they do not keep the
whole workbench translated. Hiding the system IME always restores the workbench
and sidebar to their original position, including after conversation swipes.
A changed IME boundary releases the temporary navigation freeze.

Appearance > Virtual keyboard contains the shared editor/Agent visibility switch
and keyboard schemes. Agent keys remain usable when the system IME is hidden;
disabling the setting removes the keys and their reserved space immediately.
Schemes, swipe paging and sticky Ctrl/Shift/Alt modifiers reuse the editor widget,
with an independent Agent page selection. Enter inserts a newline without sending;
file-only Save keys are inactive. Unmodified Up/Down scroll the conversation,
Home/End jump to its beginning/end, and PageUp/PageDown move a page. Browsing older
output pauses following; returning to the bottom resumes it. Modified navigation
retains native draft editing behavior.

Agent transcripts are rendered with the already packaged Markwon 4.6.2
(Apache-2.0), using CommonMark core, strikethrough and GFM table extensions. Code highlighting
uses Markwon's syntax-highlight plugin and Prism4j 2.0.0 (Apache-2.0), bundling
Java/Kotlin/Groovy/C/C++/JSON/markup/Python/JavaScript and their clike dependency;
unknown or unlabelled languages retain plain monospace code blocks.
Headings, emphasis, lists, quotes, links, inline code and fenced code blocks
render during streaming and when restoring history. Prose displays immediately;
fenced code waits for its closing line, tables wait for a terminating blank or
non-table line, and images wait for complete Markdown syntax. Message completion
or interruption releases any remaining tail. Soft line breaks remain
visible, code colors use the IDE palette, and selectable text remains available.
Markdown parsing runs on one panel-owned worker with one coalesced pending
snapshot; completed streaming snapshots are displayed even while newer tokens
arrive. Replaced history invalidates older results, and detaching cancels work.
Image spans are retained across appended snapshots, so later text cannot cancel
an image that is still loading. Removed spans and closed panels cancel loading.
Images reuse Markwon image 4.6.2 (Apache-2.0), with data URI, bounded HTTP(S)
and project-local file handlers. Local Markdown images accept project-relative
paths, absolute paths and `file:` URIs, including encoded spaces. Canonical paths
must stay inside the current project or the current conversation's private image
cache; protected credential paths and symlink escapes are rejected. Arbitrary
`content:` URIs and URLs embedding credentials are unsupported. HTTP follows the
existing Android network policy. Network images have 10-second
connect/read deadlines, a 4 MiB response limit and a 4 MiB byte cache; decoded
images use Markwon's downsampling decoder with a 1024 × 1024 target. Two panel-owned image workers and
drawable callbacks are released when the panel closes. No WebView is introduced.
Local files are limited to 4 MiB. Chat thumbnails fit the available width and a
240 dp height; tapping a loaded image opens a larger, opaque viewer. Live
`ide_screenshot` and `ui_screenshot` results display thumbnails even while tool
text is collapsed. Typed PNG/JPEG images (up to four per result, 4 MiB each) are
stored in a SHA-256-deduplicated private conversation cache. History rebuilds
missing previews from the original SDK journal without modifying it; deleting
the conversation also deletes its previews. Image bytes are never appended to
the displayed transcript text.
Code and table colors use the IDE palette. Raw transcripts and pi's actual model
context retain their data.

Tool output is literal text rather than assistant Markdown. A small presentation
adapter uses exact tool-result text from the pinned pi SDK journal and current
JSONL events to fence it, including safe fences longer than embedded backticks.
It never guesses a tool result's end from role-looking text, so a subsequent
assistant table remains Markdown. Journal reads are bounded and occur on the
Markdown worker; no SDK process is started and no stored history is rewritten.

UI validation must use injected IdeAgentSettings rather than overwrite a user's
service. Tests that intentionally edit UI settings use IdeAgentUiStateRule outside
JUnit's timed test thread; encrypted settings have an app-private durable recovery
copy until successful restoration, and the Keystore alias is preserved. On real
phones where ActivityScenario cannot launch the activity, use read-only rendering
checks and the normal app UI rather than repeating a hanging launch.

ADB inventory is available through adb-run.py devices -l without --serial;
all device actions still require a selected serial. A remote server is selected
with the standard ADB_SERVER_SOCKET environment variable. Inventory and remote
calls keep the runner's client deadlines/reaping and do not reset shared servers.

Chat presentation uses pi's typed user/assistant/toolResult journal entries and
live message snapshots, with stable per-message IDs. It follows the selected SDK
branch and captures the journal length before new prompts can append to it, so
restored and live messages do not duplicate. Reads are bounded, run off the main
thread, and never rewrite stored transcripts or SDK context. User bubbles align
right with literal text; assistant bubbles align left with Markdown. Tool results
are separate, initially collapsed rows and become fenced code when expanded.
All message bodies share one coalescing Markdown worker; streaming updates retain
the existing row and focus. Unknown legacy history remains readable as raw text.

The built-in guide and per-launch environment snapshot explicitly identify the
embedded IDE bottom Program pane as the GTK/Qt presentation target. Existing
AGENTS.md is upgraded only when its full SHA256 matches a known untouched shipped
template; custom/unknown files are preserved. The current runtime snapshot takes
precedence over outdated project environment descriptions in model context.


## Page-local Termux UI assistants

Settings > Agent > Floating assistant enables the app-local draggable robot (off by default).
Only the model connection/credentials and optional pi engine are common. Every
page has its own conversation history, plan, persistent memories, selected model,
reasoning choice, tools and permission mode. New page profiles start in Manual.
A page-specific option change does not overwrite the common connection or IDE
settings. The robot in an open IDE project opens its existing project Agent pane,
retaining the project's build/run/debug context and history.

UI page identity uses the functional page and its entity: Terminal sessions are
separate by session handle, Wine/desktop entity pages by game/distribution, and
Settings and Wine library remain distinct despite sharing LocalGamesActivity.
File-browser navigation stays within the file page; stale directory requests
still require a fresh binding. View recreation preserves the stable page key.
On a page switch the old floating client is stopped; returning loads that page's
saved history, not the previous page's messages. Agent-triggered navigation never
moves an active conversation into a different page.

State lives at `no_backup/ui-agent/pages/<scope-sha256>/`: each page has its own
SDK journals, memories and non-secret options. Earlier mixed global records stay
at their original paths for preservation and are not automatically loaded into
any page. UI sessions do not automatically inject HOME/other projects' AGENTS.md;
IDE project instruction discovery is unchanged. Memory's `project`/`user` labels
mean page facts/page preferences within a UI scope, and never cross pages.

Native tool profiles are explicit: Terminal offers its terminal context/read/send;
Files offers bounded file lookup and opening a directory; Wine offers its own
inventory/logs/start/stop/configuration/X11 capture; Desktop offers its equivalent
desktop functions. Settings/help only offer their context, plan and page memory.
Provider schemas and the Android host both reject controls belonging to other
pages. Wine/desktop inventories do not appear in File or Settings context.

The shared renderer/composer retains streaming Markdown, history, automatic
compaction and reasoning/model selection. The robot requests focus for its input;
Back minimizes it before the underlying page handles navigation. No system
overlay/accessibility permission or OS-wide screenshot/tap tool is introduced.
Terminal send targets the same existing user session and acknowledges submission,
not completion; it never creates or terminates that session. Wine configuration
exposes resolution; desktop configuration exposes resolution, refresh and host/
guest GL modes. Other authorized changes use existing file/Shell tools. Shell
still has normal Termux privileges; page isolation is not an OS sandbox, and
stopping the Agent cannot undo already-submitted terminal input.

Hiding an idle floating client closes it after 30 seconds. Disabling the feature
stops its floating client. SDK supervisor cleanup and optional whole-turn deadlines are
unchanged. `node --test tools/ide/agent/test-ui-tools.mjs` covers permissions and
page-specific action lists.

## Optional timeouts and screen-on preference

Settings → Agent → Model connections → Edit contains task and API response limits
in seconds. Blank/zero means unlimited, including legacy configurations. Task
limits stop the whole turn and its children; API limits cover the whole response,
including streamed bodies and compaction requests. Unset approval waits and child
jobs have no implicit timer. IDE tool polling and cleanup deadlines remain bounded.

The pinned OpenAI client uses a ten-minute header timer and treats zero as an
immediate timeout. request-policy.mjs adapts only its fetchWithTimeout zero branch,
retains upstream streaming/retry handling and request AbortSignals, and uses the
already installed Undici dispatcher with connect/header/body deadlines disabled.
No upstream files or engine package were modified. Configured API deadlines use an
abort controller until the response stream completes; large durations are chunked
to avoid Node timer overflow. Stop/cancellation remains available without budgets.

Settings → Keep screen on reuses the original Termux screen_always_on preference.
Foreground UI activities apply its window flag on resume and when changed; the
terminal menu and UI Settings therefore share one value. Terminal resume also
refreshes its view flag. This uses no CPU wake lock or background screen service.

## Approval presentation

File write/edit approvals show only the operation and project-relative target;
source bodies, replacement texts and raw JSON are excluded. Shell previews show a
bounded first line and its actual context (project working directory or current
terminal). Multiline/long commands offer a separate read-only details dialog;
opening/closing details does not resolve the pending permission. Execution and
native grant matching continue to use the unchanged original arguments.

Agent connection management/editing and tool approvals opt into a fully opaque
theme-colored dialog surface. The shared frosted builder remains unchanged for
other dialogs unless opaque() is explicitly selected.
