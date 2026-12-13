# Surface provider stream activity and truncated output

The phone provider completed two responses with only thinking blocks and a
`length` stop reason. The bridge forwarded only text deltas and ignored this
finish reason, leaving the UI blank and then ready without a useful explanation.

Reuse pi's existing thinking/toolcall deltas for bounded character-count progress
in the live assistant row/header. Keep reasoning separate from answer text.
Report truncated/empty output explicitly and restore truncation notices from old
journals. Verify real text streaming and a bounded, opt-in probe through the
phone's configured provider, preserving credentials, settings and user history.
