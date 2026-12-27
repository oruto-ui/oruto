package org.glavo.oruto.terminal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/// Records only visible rows. Terminal graphics snap to shared physical boundaries,
/// and the compositor can animate the cursor without republishing the grid.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalViewSkin implements ControlSkin<TerminalView> {
    /// Creates the default terminal presentation.
    public TerminalViewSkin() {}

    /// Sizes a conventional 80 by 24 grid subject to the host's constraints.
    @Override public LayoutMetrics measure(TerminalView c, LayoutContext cx, BoxConstraints constraints) {
        var size = c.measureGrid(constraints);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Gives screen readers the current visible text and scrollback range.
    @Override public @Unmodifiable List<SubPart> subParts(TerminalView c, Rect bounds) {
        var canvas = new SubPart(TerminalView.CANVAS, bounds, false, false,
                SemanticRole.LIVE_REGION, c.visibleText(), null, null, null);
        var axis = c.verticalScrollPosition();
        if (axis.maxScrollExtent() == 0) return List.of(canvas);
        var thumb = c.thumb();
        var track = new Rect(thumb.x(), 0, thumb.width(), bounds.height());
        return List.of(canvas, new SubPart(TerminalView.SCROLLBAR, track, false, false,
                SemanticRole.SLIDER, "Scrollback", 0d, axis.maxScrollExtent(), axis.offset()));
    }

    /// Paints a single consistent buffer generation beneath the cursor.
    @Override public void paint(TerminalView c, Canvas canvas, Rect bounds, float scale) {
        var palette = c.colorScheme();
        c.session().colorScheme(palette);
        var grid = c.drain();
        if (bounds.isEmpty()) return;
        canvas.fillRect(bounds, Brush.solid(palette.background()));
        canvas.withClip(bounds, clip -> {
            for (int row = 0; row < grid.rows(); row++) {
                backgrounds(c, clip, palette, grid, row, scale);
                foregrounds(c, clip, palette, grid, row, scale);
            }
            for (var marker : grid.commandMarkers()) {
                long row = marker.absoluteRow() - grid.firstRow();
                if (row < 0 || row >= grid.rows() || marker.state() != TerminalCommandMarker.State.FINISHED) continue;
                var color = marker.exitCode() != null && marker.exitCode() != 0 ? 0xfff05851 : 0xff26bd84;
                clip.fillRect(new Rect(0, row * c.cellHeight(), 2, c.cellHeight()), Brush.solid(Color.argb8(color)));
            }
            if (c.hasPreedit() && grid.cursorRow() >= 0) {
                var cell = c.caret();
                @Nullable var text = c.glyph(c.preedit(), false);
                float width = text == null ? cell.width() : Math.max(cell.width(), text.extent().width());
                clip.fillRect(new Rect(cell.x(), cell.y(), width, cell.height()), Brush.solid(palette.background()));
                var ink = Brush.solid(palette.foreground());
                if (text != null) clip.drawGlyphRuns(text.glyphRuns(), cell.x(), cell.y(), ink);
                clip.fillRect(new Rect(cell.x(), cell.maxY() - 2, width, 2), ink);
            }
            if (c.verticalScrollPosition().maxScrollExtent() > 0) {
                clip.fillRect(c.thumb(), Brush.solid(fade(palette.foreground(), .45f)));
            }
        });
    }

    /// Combines contiguous backgrounds, including selected ranges, before recording commands.
    private static void backgrounds(TerminalView c, Canvas canvas, TerminalColorScheme palette,
                                    TerminalSnapshot grid, int row, float scale) {
        float y = TerminalGlyphs.snap(row * c.cellHeight(), scale);
        float h = TerminalGlyphs.snap((row + 1) * c.cellHeight(), scale) - y;
        Color last = palette.background();
        int start = 0;
        for (int col = 0; col <= grid.columns(); col++) {
            Color next = col == grid.columns() ? palette.background()
                    : grid.inverse(col, row) ? grid.foreground(col, row, palette) : grid.background(col, row, palette);
            if (last.equals(next)) continue;
            if (!last.equals(palette.background())) fill(c, canvas, last, start, col, y, h, scale);
            start = col;
            last = next;
        }
        for (int col = 0; col < grid.columns();) {
            if (!c.selected(col, row)) {
                col++;
                continue;
            }
            start = col++;
            while (col < grid.columns() && c.selected(col, row)) col++;
            fill(c, canvas, palette.selectionBackground(), start, col, y, h, scale);
        }
    }

    /// Adjacent runs use exactly the same snapped edge.
    private static void fill(TerminalView c, Canvas canvas, Color color, int start, int end, float y, float h, float scale) {
        float x = TerminalGlyphs.snap(start * c.cellWidth(), scale);
        float right = TerminalGlyphs.snap(end * c.cellWidth(), scale);
        canvas.fillRect(new Rect(x, y, right - x, h), Brush.solid(color));
    }

    /// Adjusts coverage without changing the destination color space.
    private static Color fade(Color color, float factor) {
        return Color.of(color.space(), color.c0(), color.c1(), color.c2(), color.alpha() * factor);
    }

    /// Honors the cell grid even when fallback glyphs have proportional advances.
    private static void foregrounds(TerminalView c, Canvas canvas, TerminalColorScheme palette,
                                    TerminalSnapshot grid, int row, float scale) {
        float y = row * c.cellHeight(), bottom = (row + 1) * c.cellHeight();
        float px = 1 / scale;
        for (int col = 0; col < grid.columns(); col++) {
            int code = grid.codepoint(col, row);
            if (code == -1 || grid.hidden(col, row)) continue;
            boolean wide = col + 1 < grid.columns() && grid.codepoint(col + 1, row) == -1;
            float x = col * c.cellWidth(), right = (col + (wide ? 2 : 1)) * c.cellWidth();
            var style = grid.underline(col, row);
            if ((code == 0 || code == ' ') && style == TerminalUnderlineStyle.NONE && !grid.strikethrough(col, row)) {
                continue;
            }
            var color = grid.inverse(col, row) ? grid.background(col, row, palette) : grid.foreground(col, row, palette);
            var ink = Brush.solid(grid.dim(col, row) ? fade(color, .55f) : color);
            if (code >= 0x2500 && code <= 0x259F) {
                TerminalGlyphs.draw(canvas, ink, code, x, y, right, bottom, scale);
            } else if (code != 0 && code != ' ') {
                @Nullable var shape = c.glyph(grid.grapheme(col, row), grid.bold(col, row));
                if (shape != null) {
                    float left = x + (right - x - shape.extent().width()) / 2;
                    float top = y + (c.cellHeight() - shape.extent().height()) / 2;
                    if (grid.italic(col, row)) {
                        canvas.withTransform(new Affine(1, -.18f, bottom * .18f, 0, 1, 0),
                                it -> it.drawGlyphRuns(shape.glyphRuns(), left, top, ink));
                    } else canvas.drawGlyphRuns(shape.glyphRuns(), left, top, ink);
                }
            }
            if (grid.strikethrough(col, row)) {
                canvas.fillRect(new Rect(x, TerminalGlyphs.snap((y + bottom) / 2, scale), right - x, px), ink);
            }
            if (style != TerminalUnderlineStyle.NONE) {
                underline(canvas, Brush.solid(grid.underlineColor(col, row, palette)), style,
                        x, right, TerminalGlyphs.snap(bottom, scale) - 2 * px, px);
            }
        }
    }

    /// Draws each SGR underline separately from the foreground ink.
    private static void underline(Canvas canvas, Brush ink, TerminalUnderlineStyle style,
                                  float x, float end, float y, float px) {
        float width = end - x;
        switch (style) {
            case NONE -> {}
            case SINGLE, DOUBLE -> {
                canvas.fillRect(new Rect(x, y, width, px), ink);
                if (style == TerminalUnderlineStyle.DOUBLE) canvas.fillRect(new Rect(x, y - 2 * px, width, px), ink);
            }
            case CURLY -> {
                var path = Path.builder();
                path.moveTo(x, y);
                path.quadTo(x + width / 4, y - 2 * px, x + width / 2, y);
                path.quadTo(end - width / 4, y + 2 * px, end, y);
                canvas.strokePath(path.build(), Stroke.width(px), ink);
            }
            case DOTTED, DASHED -> {
                float w = style == TerminalUnderlineStyle.DOTTED ? px : width * .35f;
                for (float left = x; left < end; left += w + px) {
                    canvas.fillRect(new Rect(left, y, Math.min(w, end - left), px), ink);
                }
            }
        }
    }

    /// Keeps a focused blinking cursor entirely on the compositor, including the hidden phase.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(TerminalView c, Rect bounds,
                                                                                float scale, long nowNanos) {
        var grid = c.snapshot();
        if (!grid.cursorVisible() || grid.cursorRow() < 0 || c.hasPreedit()
                || (c.pseudoStateMask() & PseudoState.FOCUSED.mask()) == 0
                || !c.environment().get(Environment.WINDOW_FOCUSED)) return List.of();
        var style = grid.cursorStyle();
        boolean blinks = switch (style) {
            case BLINKING_BLOCK, BLINKING_BAR, BLINKING_UNDERLINE -> true;
            default -> false;
        };
        var cell = c.caret();
        float edge = Math.min(2 / scale, Math.min(cell.width(), cell.height()));
        var cursor = switch (style) {
            case BLINKING_BLOCK, STEADY_BLOCK -> cell;
            case BLINKING_BAR, STEADY_BAR -> new Rect(cell.x(), cell.y(), edge, cell.height());
            case BLINKING_UNDERLINE, STEADY_UNDERLINE -> new Rect(cell.x(), cell.maxY() - edge, cell.width(), edge);
        };
        var local = cursor.intersect(new Rect(0, 0, bounds.width(), bounds.height()));
        if (local.isEmpty()) return List.of();
        var ink = Brush.solid(fade(c.colorScheme().cursor(), cursor == cell ? .68f : 1f));
        @Nullable MotionOpacityTrack opacity = null;
        if (blinks && !c.environment().get(Environment.REDUCED_MOTION)) {
            // A narrow transition at mid-cycle provides equal on and off times in ping-pong mode.
            var curve = new CompositionCurve.CubicBezier(.99f, 0, .01f, 1);
            opacity = new MotionOpacityTrack(c.cursorSlot, new ScalarMotion.Tween(1, 0, nowNanos, c.blinkNanos(),
                    curve, CompositionRepeat.PING_PONG));
        }
        return List.of(new CompositionSubLayer(1, canvas -> canvas.fillRect(local, ink),
                new CompositionBinding(null, opacity)));
    }
}
