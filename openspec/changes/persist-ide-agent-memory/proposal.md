# Persistent project Agent

Retain real model/tool context across project close and engine restart. Reuse pi's
existing JSONL SessionManager and compaction support; keep the service/model/key
user-supplied. Add private project facts, shared user preferences, controlled
AGENTS.md loading, a persistent task plan and local history management.

The Agent restores state without starting model work. Users explicitly send the
next message after an interrupted run. Model memory changes and shell/file
mutations require confirmation. History deletion preserves sources and memories.

Implementation: `tools/ide/agent/README.md`. Host/engine validation and measured
delivery are recorded under `evidence/`.
