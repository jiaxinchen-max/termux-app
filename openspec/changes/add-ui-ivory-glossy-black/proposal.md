# Additional Ivory and Glossy black UI palettes

Keep Auto, Light and Dark unchanged and add two explicit choices: Ivory (米白), a
warm off-white background, and Glossy black (亮黑), revised at the user’s request
to official Termux-style pure black (#000000), white foreground/cursor and original
ANSI colors. Normal page, panel, dialog, popup and composer fills are opaque black;
neutral outlines and interaction states keep controls visible. The existing UI theme menu
lists them and persists their own stable values. Neither becomes a new default.

Public color resource IDs resolve through standard theme-aware ColorStateLists.
The original day/night literals remain the default attribute palette; overlays
supply the two new palettes. Layouts, vector/shape drawables, dialogs, IDE chrome,
Agent composer and programmatically colored views all share this path. Wrapped
navigation contexts reapply the selected palette, and the UI terminal's drawer
and extra keys use the same colors without changing shared terminal emulators.

Changing palettes with the same night mode rebuilds the Activity; merely changing
MODE_NIGHT_* would leave already-inflated views stale. Cross-night changes retain
AppCompat's existing configuration handling. Explicit user editor schemes remain
independent; the default editor background follows the UI palette.

The library and host application themes provide fallback palette attributes for
application/service and layout-test contexts. No optional renderer, engine or
large image resources are added.
