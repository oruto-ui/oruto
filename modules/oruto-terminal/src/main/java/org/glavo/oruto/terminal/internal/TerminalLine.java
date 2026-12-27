package org.glavo.oruto.terminal.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.Arrays;

/// One reusable physical row. Multi-scalar clusters alone require side storage.
@NotNullByDefault
public final class TerminalLine {
    /// Scalar, zero for an erased cell, -1 for a continuation, or -(column + 2) for a cluster.
    public final int[] codepoints;
    /// Rendition flags, underline style, color tags and link identity.
    public final long[] attrs;
    /// Palette indices or RGB triples for each paint channel.
    public final int[] fg, bg, ul;
    /// Optional clusters indexed by their leading column.
    private @Nullable String @Nullable [] clusters;
    /// Whether this row continues into the next one.
    public boolean softWrapped;
    /// Last copied version, safe to share across successive viewport snapshots.
    private @Nullable TerminalLine frozen;

    /// Creates an erased row.
    public TerminalLine(int columns) {
        codepoints = new int[columns];
        attrs = new long[columns];
        fg = new int[columns];
        bg = new int[columns];
        ul = new int[columns];
    }

    /// Whether the renderer has yet to observe this revision.
    public boolean dirty() { return frozen == null; }

    /// Freezes the primitive channels only on the first read after a mutation.
    public TerminalLine snapshot() {
        if (frozen == null) {
            var copy = new TerminalLine(codepoints.length);
            copy.copy(this, 0, 0, codepoints.length);
            copy.softWrapped = softWrapped;
            frozen = copy;
        }
        return frozen;
    }

    /// Marks a soft wrap and invalidates the snapshot.
    void wrap() { softWrapped = true; frozen = null; }

    /// Returns the cluster, a blank for an erased column, or empty text for a continuation.
    public String text(int x) {
        int cp = codepoints[x];
        if (cp < -1 && clusters != null) return java.util.Objects.requireNonNull(clusters[x]);
        return cp == -1 ? "" : cp == 0 ? " " : Character.toString(cp);
    }

    /// Appends a combining scalar, bounding pathological clusters.
    void combine(int x, int cp) {
        String prior = text(x);
        if (prior.length() >= 256) return;
        if (clusters == null) clusters = new @Nullable String[codepoints.length];
        clusters[x] = prior + Character.toString(cp);
        codepoints[x] = -2 - x;
        frozen = null;
    }

    /// Clears a range, including either half of a wide cell crossing an edge.
    void erase(int start, int end, long flags, int background) {
        if (start >= end) return;
        if (codepoints[start] == -1) start--;
        if (end < codepoints.length && codepoints[end] == -1) end++;
        Arrays.fill(codepoints, start, end, 0);
        Arrays.fill(attrs, start, end, flags & (3L << 12));
        Arrays.fill(fg, start, end, 0);
        Arrays.fill(bg, start, end, background);
        Arrays.fill(ul, start, end, 0);
        if (clusters != null) Arrays.fill(clusters, start, end, null);
        if (end == codepoints.length) softWrapped = false;
        frozen = null;
    }

    /// Writes one scalar or wide-cell continuation.
    void set(int x, int cp, long flags, int foreground, int background, int underline) {
        codepoints[x] = cp;
        attrs[x] = flags;
        fg[x] = foreground;
        bg[x] = background;
        ul[x] = underline;
        if (clusters != null) clusters[x] = null;
        frozen = null;
    }

    /// Copies a run, including overlapping insertions and deletions.
    void copy(TerminalLine src, int from, int to, int count) {
        System.arraycopy(src.codepoints, from, codepoints, to, count);
        System.arraycopy(src.attrs, from, attrs, to, count);
        System.arraycopy(src.fg, from, fg, to, count);
        System.arraycopy(src.bg, from, bg, to, count);
        System.arraycopy(src.ul, from, ul, to, count);
        if (src.clusters != null) {
            if (clusters == null) clusters = new @Nullable String[codepoints.length];
            System.arraycopy(src.clusters, from, clusters, to, count);
            for (int x = to; x < to + count; x++) if (codepoints[x] < -1) codepoints[x] = -2 - x;
        } else if (clusters != null) Arrays.fill(clusters, to, to + count, null);
        frozen = null;
    }

    /// Exclusive end of occupied content, including colored blanks.
    int end() {
        int end = codepoints.length;
        while (end > 0 && codepoints[end - 1] == 0 && attrs[end - 1] == 0) end--;
        return end;
    }
}
