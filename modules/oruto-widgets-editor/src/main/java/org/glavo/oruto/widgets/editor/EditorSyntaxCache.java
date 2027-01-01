package org.glavo.oruto.widgets.editor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retains syntax spans for visible lines and discards superseded worker results.
@NotNullByDefault
final class EditorSyntaxCache {
    /// Synchronous or asynchronous decoration source.
    private @Nullable LineHighlighter highlighter;
    /// Optional worker for highlighter calls.
    private @Nullable Executor worker;
    /// Invalidates outstanding background work.
    private long generation;
    /// Completed decorations for the current viewport.
    private final Map<Integer, @Unmodifiable List<HighlightSpan>> colors = new HashMap<>();
    /// One pending worker per visible line.
    private final Map<Integer, Object> pending = new HashMap<>();

    /// Replaces the highlighter and retires any work from the previous one.
    void configure(@Nullable LineHighlighter value, @Nullable Executor executor) {
        highlighter = value;
        worker = executor;
        invalidate();
    }

    /// Discards offscreen decorations and their pending requests.
    void retain(int first, int end) {
        colors.keySet().removeIf(i -> i < first || i >= end);
        pending.keySet().removeIf(i -> i < first || i >= end);
    }

    /// Invalidates the previous generation independently of document identity.
    void invalidate() {
        generation++;
        pending.clear();
        colors.clear();
    }

    /// Visible line decorations. Empty while pending or offscreen.
    @Unmodifiable List<HighlightSpan> highlights(int line) {
        return colors.getOrDefault(line, List.of());
    }

    /// Filters invalid spans and sorts valid spans by starting offset once before painting.
    private static @Unmodifiable List<HighlightSpan> normalizeSpans(List<HighlightSpan> raw) {
        if (raw.isEmpty()) return List.of();
        var filtered = new ArrayList<HighlightSpan>(raw.size());
        for (var span : raw) {
            if (span.startUTF16InLine() < span.endUTF16InLine()) filtered.add(span);
        }
        if (filtered.isEmpty()) return List.of();
        if (filtered.size() > 1) filtered.sort(Comparator.comparingInt(HighlightSpan::startUTF16InLine));
        return List.copyOf(filtered);
    }

    /// Requests a decoration at most once per visible row and generation.
    void highlight(TextEditorWidget editor, DocumentSnapshot snapshot, int line) {
        @Nullable var fn = highlighter;
        if (fn == null || pending.containsKey(line) || colors.containsKey(line)) return;
        if (worker == null) {
            colors.put(line, normalizeSpans(fn.highlight(snapshot, line)));
            return;
        }
        var ui = editor.environment().get(Environment.UI_EXECUTOR);
        long ticket = generation;
        Object request = new Object();
        pending.put(line, request);
        worker.execute(() -> {
            @Nullable @Unmodifiable List<HighlightSpan> spans = null;
            try {
                spans = normalizeSpans(fn.highlight(snapshot, line));
            } finally {
                @Nullable var result = spans;
                ui.execute(() -> {
                    if (ticket != generation || snapshot.editRevision() != editor.editRevision()
                            || !pending.remove(line, request)) return;
                    if (result != null) {
                        colors.put(line, result);
                        editor.markEditorDirty(DirtyDomain.PAINT);
                    }
                });
            }
        });
    }
}
