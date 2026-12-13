# Remove unsolicited Agent output caps

The app imposed 8192 output tokens by default, a 4096 child-session cap, and a
32768 settings ceiling. These client restrictions could exhaust a reasoning
response before any answer. Users should not have to compensate through model
thinking settings for an unrequested app default.

Default to the server's output policy. Strip output-limit fields at the final
transport boundary, including SDK-injected compaction limits. Send a limit only
when explicitly selected by the user. Migrate the legacy unversioned 8192
default without rewriting credentials; distinguish new explicit 8192 choices.
