package org.glavo.oruto.widgets.editor;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Built-in viewport skin for {@link TextEditorWidget}, including gutter/line numbers, syntax spans, and scrollbars.
@NotNullByDefault
final class TextEditorSkin implements ControlSkin<TextEditorWidget> {
    /// Chooses a bounded default size in scrollable parents.
    @Override
    public LayoutMetrics measure(TextEditorWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureEditorContent(cx, limits);
    }

    /// Keeps line numbers fixed during horizontal scrolling.
    @Override
    public void paint(TextEditorWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var palette = theme.palette();
        boolean focused = (c.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        if (c.isChromeless()) {
            canvas.withClip(box, clip -> paintBody(c, clip, box, scale, palette, focused, null, null));
            return;
        }
        float radius = theme.metrics().fieldRadius();
        var outer = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
        canvas.fillRoundedRect(outer, Brush.solid(palette.surface()));
        canvas.withClip(outer, clip -> paintBody(c, clip, box, scale, palette, focused, null, null));
        boolean disabled = c.effectivelyDisabled();
        float stroke = focused && !disabled ? 2f : 1f;
        var border = focused && !disabled ? palette.accent() : palette.border();
        var inset = box.inset(stroke / 2, stroke / 2);
        canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0, radius - stroke / 2))),
                stroke, Brush.solid(border));
    }

    /// Paints columns or horizontal lines, line-number gutter, and scrollbar thumb inside {@code clip}.
    static void paintBody(TextEditorWidget c, Canvas clip, Rect box, float scale,
                          ThemePalette palette, boolean focused,
                          @Nullable Color caretColor, @Nullable Color placeholderColor) {
        var prompt = c.promptLayout();
        var columns = c.columns();
        if (prompt != null) {
            var fg = palette.textPrimary();
            var ink = placeholderColor != null ? Brush.solid(placeholderColor)
                    : Brush.solid(Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * .45f));
            float x = columns == null ? c.gutter() + TextEditorWidget.TEXT_INSET
                    : columns.writingMode() == WritingMode.VERTICAL_RL
                    ? box.width() - TextEditorWidget.TEXT_INSET - prompt.extent().width()
                    : TextEditorWidget.TEXT_INSET;
            float y = columns == null ? (c.lineHeight() - prompt.extent().height()) / 2 : TextEditorWidget.TEXT_INSET;
            clip.drawGlyphRuns(prompt.glyphRuns(), x, y, ink);
        }
        if (columns != null) {
            TextEditorVerticalLayout.paintColumns(c, clip, columns, focused, caretColor);
            return;
        }
        if (c.showLineNumbers()) {
            clip.fillRect(new Rect(0, 0, c.gutter(), box.height()), Brush.solid(palette.surfaceSubtle()));
            clip.fillRect(new Rect(c.gutter() - 1, 0, 1, box.height()), Brush.solid(palette.borderSubtle()));
            c.forEachRow((line, row) -> {
                @Nullable var num = row.number();
                if (num != null) {
                    float nx = Math.max(2, c.gutter() - 6 - num.extent().width());
                    float ny = c.yAt(line) + (c.lineHeight() - num.extent().height()) / 2;
                    clip.drawGlyphRuns(num.glyphRuns(), nx, ny, Brush.solid(palette.textSecondary()));
                }
            });
        }
        if (box.width() > c.gutter()) {
            clip.withClip(new Rect(c.gutter(), 0, box.width() - c.gutter(), box.height()),
                    body -> c.forEachRow((line, row) -> paintLine(c, body, line, row.text(), scale, caretColor)));
        }
        double contentH = c.document().snapshot().lineCount() * (double) c.lineHeight();
        if (contentH > box.height() && box.height() > 0 && box.width() > 6) {
            double maxOffset = contentH - box.height();
            float thumbH = Math.max(20f, (float) (box.height() * box.height() / contentH));
            float thumbY = (float) ((c.scrollY() / maxOffset) * Math.max(0, box.height() - thumbH));
            clip.fillRoundedRect(RoundedRect.of(box.width() - 5, thumbY, 4, thumbH, 2),
                    Brush.solid(palette.borderStrong()));
        }
    }

    /// Paints decorations in a single non-overlapping pass against the hit-test layout.
    private static void paintLine(TextEditorWidget c, Canvas canvas, int line,
                                  @Nullable TextLayoutResult layout, float scale, @Nullable Color caretColor) {
        var s = c.document().snapshot();
        var palette = Theme.from(c.environment()).palette();
        int start = s.lineStartOffset(line), end = s.lineEndOffset(line);
        int len = end - start;
        float lineHeight = c.lineHeight();
        float x = c.gutter() + TextEditorWidget.TEXT_INSET - c.scrollX(), y = c.yAt(line);
        float textY = layout == null ? y : y + (lineHeight - layout.extent().height()) / 2;
        var pos = c.position();
        if (!c.hasPreedit()) {
            int selA = c.selectionStartUTF16(), selB = c.selectionEndUTF16();
            if (len == 0 && selA <= start && selB > start) {
                canvas.fillRect(new Rect(x, y, 6, lineHeight), Brush.solid(palette.selectionFill()));
            } else if (layout != null) {
                int a = Math.max(selA, start), b = Math.min(selB, end);
                if (a < b) {
                    for (var rect : layout.selectionRects(a - start, b - start)) {
                        canvas.fillRect(new Rect(x + rect.x(), y + rect.y(), rect.width(), lineHeight),
                                Brush.solid(palette.selectionFill()));
                    }
                }
            }
        }
        if (layout != null) {
            boolean disabled = c.effectivelyDisabled();
            var baseInk = Brush.solid(disabled ? palette.textDisabled() : palette.textPrimary());
            var spans = !c.hasPreedit() && !disabled ? c.highlights(line) : List.<HighlightSpan>of();
            if (spans.isEmpty()) {
                canvas.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk);
            } else {
                int cursor = 0;
                for (var span : spans) {
                    if (span.endUTF16InLine() > len) continue;
                    int spanStart = Math.max(cursor, span.startUTF16InLine());
                    int spanEnd = span.endUTF16InLine();
                    if (spanStart >= spanEnd) continue;
                    if (spanStart > cursor) {
                        for (var rect : layout.selectionRects(cursor, spanStart)) {
                            canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight),
                                    clip -> clip.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk));
                        }
                    }
                    var ink = Brush.solid(span.color());
                    float shear = span.italic() ? -0.16f : 0;
                    for (var rect : layout.selectionRects(spanStart, spanEnd)) {
                        canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight), clip -> {
                            if (shear != 0) {
                                clip.withTransform(new Affine(1, shear, -shear * (textY + layout.firstBaseline()), 0, 1, 0),
                                        transformed -> {
                                            transformed.drawGlyphRuns(layout.glyphRuns(), x, textY, ink);
                                            if (span.bold()) transformed.drawGlyphRuns(layout.glyphRuns(), x + 0.55f, textY, ink);
                                        });
                            } else {
                                clip.drawGlyphRuns(layout.glyphRuns(), x, textY, ink);
                                if (span.bold()) clip.drawGlyphRuns(layout.glyphRuns(), x + 0.55f, textY, ink);
                            }
                        });
                    }
                    cursor = spanEnd;
                }
                if (cursor < len) {
                    for (var rect : layout.selectionRects(cursor, len)) {
                        canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight),
                                clip -> clip.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk));
                    }
                }
            }
        }
        if (line != pos.line()) return;
        if (c.hasPreedit()) {
            float a = c.xAt(line, pos.columnUTF16()), b = c.xAt(line, pos.columnUTF16() + c.document().preeditText().length());
            canvas.fillRect(new Rect(x + Math.min(a, b), y + lineHeight - 2, Math.abs(a - b), 1.5f),
                    Brush.solid(palette.accent()));
        }
        if ((c.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0) {
            canvas.fillRect(new Rect(x + c.caretX(pos), y + 1, Math.max(1.5f, 1 / scale), Math.max(0, lineHeight - 2)),
                    Brush.solid(caretColor != null ? caretColor : palette.textPrimary()));
        }
    }
}
