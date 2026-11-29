package gg.texturepacks.mod.core.install;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Undo for stack changes (apply, remove): each change records the stack before it. Undo gives the
 * stack to restore and forgets the change. Kept in memory for the game session. Main thread only.
 */
public final class ApplyHistory {
    public static final int MAX = 10;

    /** One change: the stack before it and what to call it in the UI. */
    public static final class Change {
        public final List<String> before;
        public final List<String> after;
        /** Pack title the change was about. */
        public final String title;
        /** True for an apply, false for a remove. */
        public final boolean applied;
        public final long at;

        Change(List<String> before, List<String> after, String title, boolean applied, long at) {
            this.before = PackStack.copy(before);
            this.after = PackStack.copy(after);
            this.title = title;
            this.applied = applied;
            this.at = at;
        }
    }

    private final Deque<Change> changes = new ArrayDeque<Change>();

    /** Records a change; a no-op change (same stack) is not recorded. */
    public Change record(List<String> before, List<String> after, String title, boolean applied, long at) {
        if (PackStack.same(before, after)) return null;
        Change c = new Change(before, after, title, applied, at);
        changes.push(c);
        while (changes.size() > MAX) changes.removeLast();
        return c;
    }

    /** The last change, or null. */
    public Change last() {
        return changes.peek();
    }

    /**
     * Takes back the last change: returns it (its {@code before} is the stack to restore), or null
     * when there is nothing to undo. A change whose result is no longer what the game shows (the
     * player changed packs elsewhere) is dropped instead of undone over their change.
     */
    public Change undo(List<String> current) {
        while (!changes.isEmpty()) {
            Change c = changes.pop();
            if (PackStack.same(c.after, current)) return c;
            changes.clear();
            return null;
        }
        return null;
    }

    public boolean canUndo(List<String> current) {
        Change c = changes.peek();
        return c != null && PackStack.same(c.after, current);
    }

    public List<Change> all() {
        return new ArrayList<Change>(changes);
    }

    public void clear() {
        changes.clear();
    }
}
