# Compact Agent composer

Replace the underlined input and separate action row with a rounded input card.
Keep context attachment, individual tool selection, model switching and a shared
send/stop action inside it. Fit long model names with ellipsis and retain a tooltip.

Users supply their own compatible endpoint, key and model IDs. Available model IDs
are maintained in connection settings; the composer switches between those IDs.
Selection is device-local and preserves existing encrypted credentials, histories,
project memories and old settings files. Switching closes the previous idle engine;
the next message resumes its conversation with the selected model and tool allowlist.
Configuration controls are disabled during a running turn.

The tool list is passed into pi's allowed tool names and independently checked at
the tool-call hook. An empty selection is valid. Existing write/edit/shell/memory
mutation approval stays in place. Shell commands retain Termux permissions, so the
picker is a tool-availability control rather than an operating-system sandbox.

Only Android host UI, configuration and the existing small Node adapter change.
The optional pi engine stays outside the APK; no standalone JVM component build
or model service default is introduced.
