# IDE project Agent

Add a project-level coding Agent to Android, Linux and Algorithm workspaces using
an OpenAI-compatible endpoint and model configured by each user. Reuse an existing open-source engine
for the model/tool loop and keep it outside the host APK.

The tool window supports streamed multi-turn conversation, selected-code context,
project file reading/searching/editing, confirmed shell commands, stop and new
conversation. API settings are device-local. Sending saves open buffers; editing
is locked during execution and modified files refresh when the turn ends.

The first version retains a conversation across Activity rotation, but does not
persist conversation history after closing the project or Android process death.
Shell commands run with Termux permissions after explicit user confirmation.

Implementation/provenance: `tools/ide/agent/README.md` and `upstream.json`.
Validation and APK delivery: `evidence/verification.json`.
