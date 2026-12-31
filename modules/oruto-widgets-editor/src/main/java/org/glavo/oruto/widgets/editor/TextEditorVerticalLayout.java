package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Vertical writing-mode column layout, navigation, caret reveal, and painting helpers for {@link TextEditorWidget}.
@NotNullByDefault
final class TextEditorVerticalLayout {
    /// Utility class.
    private TextEditorVerticalLayout() {}

    /// Keeps short right-to-left documents pinned to the right edge.
    static float columnOrigin(TextEditorWidget editor, @Nullable TextLayoutResult columns, float width) {
        float left = columns != null && columns.writingMode() == WritingMode.VERTICAL_RL
                ? Math.max(0, width - 2 * TextEditorWidget.TEXT_INSET - columns.extent().width()) : 0;
        return TextEditorWidget.TEXT_INSET + left - editor.scrollX();
    }

    /// Computes the horizontal caret/insertion bar geometry in vertical writing mode.
    static Rect insertion(TextEditorWidget editor, TextLayoutResult layout, float x, float y, float width) {
        int offset = editor.hasPreedit() ? editor.document().preeditStart() + editor.preeditCursor() : editor.caretOffset();
        var bar = layout.caretFor(new TextPosition(offset, editor.caretAffinity()));
        return new Rect(x + columnOrigin(editor, layout, width) + bar.start().x(),
                y + TextEditorWidget.TEXT_INSET + bar.start().y(),
                Math.max(1, bar.end().x() - bar.start().x()), 1);
    }

    /// Navigates visual columns, preserving the preferred inline position across short lines.
    static boolean columnKey(TextEditorWidget editor, TextLayoutResult layout,
                             PhysicalKey key, boolean shift, int mods) {
        if (layout.lines().isEmpty()) return false;
        boolean primary = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
        var bar = layout.caretFor(new TextPosition(editor.caretOffset(), editor.caretAffinity()));
        int index = bar.lineIndex();
        var line = layout.lines().get(index);
        int target;
        float goal = Float.NaN;
        switch (key) {
            case HOME -> target = primary ? 0 : line.startUTF16();
            case END -> target = primary ? editor.document().snapshot().length() : line.endUTF16();
            case UP, DOWN -> {
                if (!primary) return false;
                target = key == PhysicalKey.UP
                        ? TextEditorBehavior.wordLeft(editor.document().snapshot(), editor.caretOffset())
                        : TextEditorBehavior.wordRight(editor.document().snapshot(), editor.caretOffset(),
                                editor.environment().get(org.glavo.oruto.core.environment.Environment.PLATFORM_BEHAVIOR)
                                        .wordBoundaryStyle());
            }
            case LEFT, RIGHT, PAGE_UP, PAGE_DOWN -> {
                int page = Math.max(1, (int) (editor.viewportWidth() / Math.max(1, line.bounds().width())));
                int step = key == PhysicalKey.PAGE_DOWN ? page : key == PhysicalKey.PAGE_UP ? -page
                        : (key == PhysicalKey.RIGHT) == (layout.writingMode() == WritingMode.VERTICAL_LR) ? 1 : -1;
                line = layout.lines().get(Math.clamp(index + step, 0, layout.lines().size() - 1));
                goal = Float.isNaN(editor.preferredInline()) ? bar.start().y() : editor.preferredInline();
                target = layout.hitTest(line.bounds().centerX(), goal).utf16Offset();
            }
            default -> { return false; }
        }
        editor.select(shift ? editor.anchorOffset() : target, target);
        if (target == line.endUTF16() && target > line.startUTF16()) {
            editor.setCaretAffinity(CaretAffinity.UPSTREAM);
            revealColumn(editor, layout);
        }
        editor.setPreferredInline(goal);
        return true;
    }

    /// Projects selection, composition, and caret using the vertical layout's physical geometry.
    static void paintColumns(TextEditorWidget editor, Canvas canvas, TextLayoutResult layout,
                             boolean focused, @Nullable Color caretColor) {
        var palette = Theme.from(editor.environment()).palette();
        float x = columnOrigin(editor, layout, editor.viewportWidth());
        if (!editor.hasPreedit() && editor.anchorOffset() != editor.caretOffset()) {
            for (var r : layout.selectionRects(editor.selectionStartUTF16(), editor.selectionEndUTF16())) {
                canvas.fillRect(new Rect(x + r.x(), TextEditorWidget.TEXT_INSET + r.y(), r.width(), r.height()),
                        Brush.solid(palette.selectionFill()));
            }
        }
        var ink = Brush.solid(palette.textPrimary());
        canvas.drawGlyphRuns(layout.glyphRuns(), x, TextEditorWidget.TEXT_INSET, ink);
        if (editor.hasPreedit()) {
            var doc = editor.document();
            int start = doc.preeditStart();
            for (var r : layout.selectionRects(start, start + doc.preeditText().length())) {
                float edge = layout.writingMode() == WritingMode.VERTICAL_LR ? r.maxX() - 1.5f : r.x();
                canvas.fillRect(new Rect(x + edge, TextEditorWidget.TEXT_INSET + r.y(), 1.5f, r.height()),
                        Brush.solid(palette.accent()));
            }
        }
        if (focused) {
            canvas.fillRect(insertion(editor, layout, 0, 0, editor.viewportWidth()),
                    caretColor != null ? Brush.solid(caretColor) : ink);
        }
    }

    /// Keeps the vertical-mode caret visible inside the horizontal viewport.
    static void revealColumn(TextEditorWidget editor, TextLayoutResult layout) {
        var bar = insertion(editor, layout, 0, 0, editor.viewportWidth());
        float change = Math.min(bar.x() - TextEditorWidget.TEXT_INSET,
                Math.max(0, bar.maxX() + TextEditorWidget.TEXT_INSET - editor.viewportWidth()));
        editor.setScrollX(Math.clamp(editor.scrollX() + change, 0, editor.maxScrollX()));
        editor.clearReveal();
    }
}
