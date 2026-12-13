# Tasks

- [x] Audit and pin the MIT pi coding agent SDK and dependency closure.
- [x] Reuse the shared component downloader and private optional-engine storage.
- [x] Install dependencies on the device with npm integrity checks and lifecycle scripts disabled.
- [x] Add the project toolbar/overflow tool window and Preferences → Agent settings.
- [x] Accept user-provided endpoint/model/key; do not ship a default model service.
- [x] Encrypt device credentials with Android Keystore; use stdin/in-memory runtime auth.
- [x] Stream model and tool results, support new conversation and stop, retain across rotation.
- [x] Check project paths, symlinks and common credential files, including recursive grep.
- [x] Confirm every edit/write and shell command through the IDE UI.
- [x] Save/lock open buffers during work and refresh clean files on completion.
- [x] Supervise installation/engine process trees and preserve existing project/device data.
- [x] Verify real model read → edit → bash and real panel send → approve → editor refresh → rotate.
- [x] Verify APK/signature/alignment, measure host/engine sizes and remove the superseded prototype.
- [x] Remove development service defaults, clear device test credentials and verify empty configuration opens setup without a model request.

Out of scope for this delivery: persisted chat history, a shell OS sandbox and inline AI completion.
