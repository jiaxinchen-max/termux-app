package com.termux.ui.ide;

import java.util.ArrayDeque;

/** Session-owned navigation locations; no views or mutable editor buffers retained. Dependency locations keep bounded immutable source snapshots. */
public final class IdeNavigationHistory {
    public static final int LIMIT = 50;
    public static final class Location {
        public final String path;
        public final int cursor, scroll, scrollX;
        public final IdeDependencySource dependencySource;
        public Location(String path, int cursor, int scroll) {
            this(path, cursor, scroll, null);
        }
        public Location(String path, int cursor, int scroll, IdeDependencySource source) {
            this(path, cursor, 0, scroll, source);
        }
        public Location(String path, int cursor, int scrollX, int scroll, IdeDependencySource source) {
            dependencySource = source;
            this.path = path; this.cursor = Math.max(0, cursor); this.scroll = Math.max(0, scroll);
            this.scrollX = Math.max(0, scrollX);
        }
        private boolean samePosition(Location other) {
            return other != null && path.equals(other.path) && cursor == other.cursor;
        }
    }
    private final ArrayDeque<Location> backward = new ArrayDeque<>(), forward = new ArrayDeque<>();
    public Location peekBack() { return backward.peekLast(); }
    public Location peekForward() { return forward.peekLast(); }
    public void recordJump(Location origin, Location destination) {
        if (origin == null || origin.samePosition(destination)) return;
        push(backward, origin); forward.clear();
    }
    /** Commit only after a target was successfully opened; failed opens leave both stacks intact. */
    public boolean commitBack(Location expected, Location origin) { return move(backward, forward, expected, origin); }
    public boolean commitForward(Location expected, Location origin) { return move(forward, backward, expected, origin); }
    public void clear() { backward.clear(); forward.clear(); }
    public void applyFileMutation(IdeFileActions.Result result) { rewrite(backward, result); rewrite(forward, result); }
    private static void rewrite(ArrayDeque<Location> stack, IdeFileActions.Result result) {
        ArrayDeque<Location> changed = new ArrayDeque<>();
        for (Location old : stack) {
            String path = result.map(old.path);
            if (path != null) changed.addLast(path.equals(old.path) ? old
                : new Location(path, old.cursor, old.scrollX, old.scroll, old.dependencySource));
        }
        stack.clear(); stack.addAll(changed);
    }
    private static boolean move(ArrayDeque<Location> from, ArrayDeque<Location> to, Location expected, Location origin) {
        if (expected == null || from.peekLast() != expected) return false;
        from.removeLast();
        if (origin != null && !origin.samePosition(expected)) push(to, origin);
        return true;
    }
    private static void push(ArrayDeque<Location> stack, Location value) {
        if (!value.samePosition(stack.peekLast())) stack.addLast(value);
        while (stack.size() > LIMIT) stack.removeFirst();
    }
}
