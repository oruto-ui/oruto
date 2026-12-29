package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.theme.ThemePalette;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared helpers for chart widgets and vector painters, including 3D chart extensions.
@NotNullByDefault
public final class ChartChrome {
    /// Per-thread reusable text shaper shared by all chart renderers.
    private static final ThreadLocal<TextLayoutEngine> TEXT_ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);

    /// Utility container only.
    private ChartChrome() {}

    /// Returns the shared thread-local {@link TextLayoutEngine}.
    public static TextLayoutEngine textEngine() {
        return TEXT_ENGINE.get();
    }

    /// Returns {@code color} converted to sRGB with alpha replaced by {@code alpha} clamped to {@code [0, 1]}.
    public static Color withAlpha(Color color, float alpha) {
        Color s = color.toSrgb();
        return Color.srgb(s.c0(), s.c1(), s.c2(), Math.clamp(alpha, 0f, 1f));
    }

    /// Looks up {@code widget}'s committed world bounds in O(1) via {@link HitTestSnapshot#entry}.
    public static @Nullable Rect worldBounds(Widget widget, @Nullable HitTestSnapshot snapshot) {
        var entry = snapshot == null ? null : snapshot.entry(widget, null);
        return entry == null ? null : entry.worldBounds();
    }

    /// Draws the shared PDF export button in the top-right corner and returns its local hit rectangle.
    static Rect paintExportPdfButton(Canvas canvas, float chartWidth, float pad, ThemePalette palette) {
        Rect btn = new Rect(chartWidth - pad - 24f, pad - 2f, 24f, 24f);
        var box = RoundedRect.of(btn.x(), btn.y(), 24f, 24f, 5f);
        canvas.fillRoundedRect(box, Brush.solid(palette.surfaceElevated()));
        canvas.strokeRoundedRect(box, 1f, Brush.solid(palette.borderSubtle()));
        paintExportPdfIcon(canvas, btn, palette.textSecondary());
        return btn;
    }

    /// Strokes the crisp document-download PDF icon centered inside {@code bounds}.
    static void paintExportPdfIcon(Canvas canvas, Rect bounds, Color color) {
        float cx = bounds.centerX();
        float cy = bounds.centerY();
        var p = Path.builder();
        p.moveTo(cx - 4f, cy - 5f);
        p.lineTo(cx + 1.5f, cy - 5f);
        p.lineTo(cx + 4f, cy - 2.5f);
        p.lineTo(cx + 4f, cy + 5f);
        p.lineTo(cx - 4f, cy + 5f);
        p.closePath();
        p.moveTo(cx, cy - 1.5f);
        p.lineTo(cx, cy + 3f);
        p.moveTo(cx - 2f, cy + 1f);
        p.lineTo(cx, cy + 3f);
        p.lineTo(cx + 2f, cy + 1f);
        canvas.strokePath(p.build(), Stroke.width(1.3f).capRound().joinRound(), Brush.solid(color));
    }

    /// Draws the elevated shadow, surface fill, and border shared by chart hover tooltip cards.
    public static void paintTooltipBox(Canvas canvas, RoundedRect box, ThemePalette palette) {
        canvas.drawShadow(box, Shadow.outer(0f, 3f, 8f, Color.srgb(0f, 0f, 0f, 0.16f)));
        canvas.fillRoundedRect(box, Brush.solid(withAlpha(palette.surfaceElevated(), 0.96f)));
        canvas.strokeRoundedRect(box, 1f, Brush.solid(palette.border()));
    }

    /// Tracks single-click visibility toggling and double-click isolation across legend items.
    @NotNullByDefault
    public static final class LegendClickState {
        /// Creates an empty legend click tracker.
        public LegendClickState() {}

        /// Consecutive clicks on the same legend item.
        private final ClickSequenceTracker clicks = new ClickSequenceTracker(Duration.ofMillis(350), 6f, 16f);
        /// Hidden-ID set recorded immediately before the previous single click.
        private @Unmodifiable Set<String> hiddenBeforeClick = Set.of();

        /// Discards a partial double click when the chart leaves the tree.
        public void reset() {
            clicks.reset();
            hiddenBeforeClick = Set.of();
        }

        /// Applies a legend click on {@code itemId} and returns the next hidden set.
        public @Unmodifiable Set<String> onClick(String itemId, PointerEvent event,
                                          @Unmodifiable Set<String> currentHidden,
                                          Iterable<String> allIds) {
            if (clicks.record(itemId, event) == 2) {
                clicks.reset();
                var allOther = new LinkedHashSet<String>();
                for (String id : allIds) {
                    if (!id.equals(itemId)) allOther.add(id);
                }
                @Unmodifiable Set<String> next = hiddenBeforeClick.equals(allOther)
                        ? Set.of()
                        : Set.copyOf(allOther);
                hiddenBeforeClick = next;
                return next;
            }
            hiddenBeforeClick = currentHidden;
            var next = new LinkedHashSet<>(currentHidden);
            if (!next.add(itemId)) next.remove(itemId);
            return Set.copyOf(next);
        }
    }
}
