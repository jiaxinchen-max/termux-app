# Agent runtime screenshot

Add `ide_screenshot` so the Agent can inspect the current project's actual X11
rendered output through a vision-capable model. Reuse the owned Android Surface
and PixelCopy rather than screen recording, ADB, root or a new compositor.

Limit scope to an active embedded graphical run and its presented viewport.
Return a bounded image tool result with job/request identity, dimensions and
capture time. Keep mode/tool selection enforcement and preserve model settings.

Also prevent late X11 connection/death callbacks from accessing a destroyed
embedded session, found during the real graphical close/capture test.
