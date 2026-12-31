package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Full-screen 8x8 ButtonMatrix toggling 1-2 cells per frame plus a small caret region
/// to verify Slice 118 partial damage and PartDisplayListCache efficiency.
@NotNullByDefault
public final class PartialDamageMatrixScene implements BenchmarkScene {
    private static final int GRID = 8;

    private @Nullable Signal<@Unmodifiable Set<String>> checkedSignal;
    private @Nullable Signal<Boolean> caretVisible;
    private int lastToggleA = -1;

    @Override public String id() { return "partial_damage_matrix"; }
    @Override public String title() { return "Partial Damage 8x8 Matrix"; }
    @Override public String category() { return "Damage"; }
    @Override public float weight() { return 1.25f; }
    @Override public String description() { return "Full-screen 8x8 ButtonMatrix toggling 1-2 cells per frame with caret blink"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var rows = new ArrayList<ButtonMatrixRow>(GRID);
        for (int r = 0; r < GRID; r++) {
            var cells = new ArrayList<ButtonMatrixCell>(GRID);
            for (int c = 0; c < GRID; c++) {
                String id = "c-" + r + "-" + c;
                cells.add(ButtonMatrixCell.of(id, r + "," + c));
            }
            rows.add(ButtonMatrixRow.of(cells));
        }
        var checked = Signal.<@Unmodifiable Set<String>>of(Set.of("c-0-0"));
        var caret = Signal.of(Boolean.TRUE);
        checkedSignal = checked;
        caretVisible = caret;
        lastToggleA = 0;

        var matrix = ButtonMatrix.multiSelect(rows, checked, checked::set)
                .style(ButtonMatrixStyle.SEPARATED)
                .gap(6f);
        var caretColor = Signal.<Brush>computed(() -> Brush.solid(Boolean.TRUE.equals(caret.get())
                ? Color.argb8(0xFF38BDF8) : Color.argb8(0xFF1E293B)));
        var caretStrip = Box.empty().width(3f).height(20f).background(caretColor);
        return Box.of(
                Flex.column(
                        Box.of(caretStrip).padding(8f, 4f),
                        Box.of(matrix).padding(12f, 8f)
                ).gap(6f)
        ).background(Color.argb8(0xFF0F172A));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        @Nullable var checked = checkedSignal;
        @Nullable var caret = caretVisible;
        if (checked == null || caret == null) return;

        int nextIdx = (frameIndex * 7) % (GRID * GRID);
        var set = new LinkedHashSet<String>();
        set.add("c-" + (nextIdx / GRID) + "-" + (nextIdx % GRID));
        if (lastToggleA >= 0 && lastToggleA != nextIdx) {
            set.add("c-" + (lastToggleA / GRID) + "-" + (lastToggleA % GRID));
        }
        lastToggleA = nextIdx;
        checked.set(Set.copyOf(set));
        if (frameIndex % 4 == 0) {
            caret.set(!Boolean.TRUE.equals(caret.peek()));
        }
    }

    @Override
    public void reset() {
        checkedSignal = null;
        caretVisible = null;
        lastToggleA = -1;
    }
}
