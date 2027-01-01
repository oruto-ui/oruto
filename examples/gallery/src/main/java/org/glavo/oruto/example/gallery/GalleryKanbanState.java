package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Kanban drag-and-drop board state slice extracted from {@link GalleryState}.
@NotNullByDefault
final class GalleryKanbanState {
    /// Initial Backlog cards for the Kanban drag-and-drop showcase.
    static final @Unmodifiable List<GalleryState.TaskCard> DEFAULT_BACKLOG = List.of(
            new GalleryState.TaskCard("t1", "Audit focus ring tokens", "Design"),
            new GalleryState.TaskCard("t2", "Profile sparse strip batching", "GPU"),
            new GalleryState.TaskCard("t3", "Document DragManager invariants", "Docs"));
    /// Initial In Progress cards for the Kanban drag-and-drop showcase.
    static final @Unmodifiable List<GalleryState.TaskCard> DEFAULT_IN_PROGRESS = List.of(
            new GalleryState.TaskCard("t4", "In-app drag & drop engine", "Core"),
            new GalleryState.TaskCard("t5", "Auto-scroll edge hot-zones", "Input"));
    /// Initial Done cards for the Kanban drag-and-drop showcase.
    static final @Unmodifiable List<GalleryState.TaskCard> DEFAULT_DONE = List.of(
            new GalleryState.TaskCard("t6", "ColorPicker OKLCH support", "Widgets"));

    /// Backlog column items.
    final Signal<List<GalleryState.TaskCard>> backlog = Signal.of(DEFAULT_BACKLOG);
    /// In Progress column items.
    final Signal<List<GalleryState.TaskCard>> inProgress = Signal.of(DEFAULT_IN_PROGRESS);
    /// Done column items.
    final Signal<List<GalleryState.TaskCard>> done = Signal.of(DEFAULT_DONE);

    /// Returns the column signal for a stable board column index (0 = Backlog, 1 = In Progress, 2 = Done).
    Signal<List<GalleryState.TaskCard>> column(int index) {
        return switch (index) {
            case 0 -> backlog;
            case 1 -> inProgress;
            default -> done;
        };
    }

    /// Moves a task card to {@code targetColumn} at optional {@code beforeId} insertion point (or tail if null).
    void moveTask(String taskId, int targetColumn, @Nullable String beforeId) {
        if (taskId.equals(beforeId)) return;
        @Nullable GalleryState.TaskCard found = null;
        var columns = List.of(backlog, inProgress, done);
        for (var col : columns) {
            var current = col.peek();
            for (var card : current) {
                if (card.id().equals(taskId)) {
                    found = card;
                    var next = new ArrayList<>(current);
                    next.remove(card);
                    col.set(List.copyOf(next));
                    break;
                }
            }
            if (found != null) break;
        }
        if (found == null) return;
        var dest = column(targetColumn);
        var next = new ArrayList<>(dest.peek());
        int insertAt = next.size();
        if (beforeId != null) {
            for (int i = 0; i < next.size(); i++) {
                if (next.get(i).id().equals(beforeId)) {
                    insertAt = i;
                    break;
                }
            }
        }
        next.add(insertAt, found);
        dest.set(List.copyOf(next));
    }

    /// Restores the default Kanban board task distribution.
    void reset() {
        backlog.set(DEFAULT_BACKLOG);
        inProgress.set(DEFAULT_IN_PROGRESS);
        done.set(DEFAULT_DONE);
    }
}
