package org.glavo.oruto.core.control;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Default stateless skin for {@link TextInput} providing clipped text, inline scrolling, selection, and IME styling.
@NotNullByDefault
final class TextInputSkin implements ControlSkin<TextInput> {
    /// Horizontal/inline padding shared by hit testing and drawing.
    static final float INSET = 8;

    /// Natural dimensions so shrinkable flex layouts preserve the text field.
    @Override
    public float intrinsic(TextInput c, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean chromeless = c.isChromeless();
        return inline != c.environment().get(Environment.WRITING_MODE).isVertical()
                ? (chromeless ? 48 : 180)
                : (chromeless ? 20 : 32);
    }

    /// Shapes only display text, never raw password content.
    @Override
    public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
        var mode = c.environment().get(Environment.WRITING_MODE);
        float effectiveSize = c.presented(StyleKey.FONT_SIZE) * c.environment().get(Environment.TEXT_SCALE);
        var layout = c.shape(c.displayText(), c.editRevision(), mode, effectiveSize);
        c.setLayout(layout);
        c.setHint(c.text().isEmpty() && !c.hasPreedit() && !c.placeholder().isEmpty()
                ? c.shape(c.placeholder(), 0, mode, effectiveSize) : null);
        if (mode.isVertical()) {
            float line = layout == null ? effectiveSize : layout.extent().width();
            var size = limits.constrain(new Size(c.isChromeless() ? line + 4 : Math.max(32, line + 12), 180));
            c.ensureCaretVisible(size.height());
            return LayoutMetrics.of(size.width(), size.height());
        }
        float line = layout == null ? effectiveSize : layout.extent().height();
        var size = limits.constrain(new Size(180, c.isChromeless() ? line + 4 : Math.max(32, line + 12)));
        c.ensureCaretVisible(size.width());
        float base = layout == null ? Float.NaN : layout.firstBaseline() + (size.height() - line) / 2;
        return new LayoutMetrics(size.width(), size.height(), base, Float.NaN);
    }

    /// Draws the field chrome and delegates clipped text content rendering.
    @Override
    public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var radii = c.presented(StyleKey.CORNER_RADII);
        float radius = radii.isZero() ? 5f : radii.topLeft();
        var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focus = (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = (mask & PseudoState.HOVERED.mask()) != 0;
        boolean hc = c.environment().get(Environment.HIGH_CONTRAST);
        boolean dark = c.environment().get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK;
        var background = c.presented(StyleKey.BACKGROUND);
        var defaultBg = hc ? Color.BLACK : dark ? Color.srgb(0.14f, 0.15f, 0.18f) : Color.WHITE;
        if (!c.isChromeless()) {
            canvas.fillRoundedRect(shape, background.equals(StyleKey.BACKGROUND.defaultValue())
                    ? Brush.solid(defaultBg) : background);
        }
        var configuredBorder = c.presented(StyleKey.BORDER_COLOR);
        var fg = c.presented(StyleKey.FOREGROUND);
        var accent = hc ? (configuredBorder.alpha() > 0f ? configuredBorder : fg)
                : Color.srgb(0.14f, 0.44f, 0.90f);
        var textColor = disabled ? Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * 0.45f) : fg;
        var placeholderColor = Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * 0.45f);
        var selColor = hc ? Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.35f)
                : Color.srgb(0.18f, 0.45f, 0.92f, 0.28f);
        paintTextContent(c, canvas, box, scale, textColor, placeholderColor, selColor, textColor, accent);
        if (c.isChromeless()) return;
        float strokeWidth = focus && !disabled ? 2f : 1f;
        Color borderColor = focus && !disabled ? accent
                : disabled ? Color.srgb(0.55f, 0.55f, 0.55f, 0.45f)
                : configuredBorder.alpha() > 0 ? configuredBorder
                : hovered ? Color.srgb(0.32f, 0.36f, 0.44f) : Color.srgb(0.5f, 0.5f, 0.5f);
        var inset = box.inset(strokeWidth / 2, strokeWidth / 2);
        var borderShape = RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - strokeWidth / 2)));
        canvas.strokeRoundedRect(borderShape, strokeWidth, Brush.solid(borderColor));
    }

    /// Paints clipped text, placeholder, selection, IME underlines, and caret using the supplied colors.
    static void paintTextContent(TextInput c, Canvas canvas, Rect box, float scale, Color textColor,
                                 Color placeholderColor, Color selectionColor, Color caretColor, Color preeditAccent) {
        if (box.isEmpty()) return;
        @Nullable TextLayoutResult current = c.lastLayoutResult();
        if (current == null) return;
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focus = (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean vertical = current.writingMode().isVertical();
        c.ensureCaretVisible(c.inlineExtent(box));
        float top = vertical ? INSET - c.inlineScroll() : (box.height() - current.extent().height()) / 2;
        float textX = vertical ? (box.width() - current.extent().width()) / 2 : INSET - c.inlineScroll();
        var ink = Brush.solid(textColor);
        var inner = vertical ? new Rect(box.x() + 2, box.y() + INSET,
                Math.max(0, box.width() - 4), Math.max(0, box.height() - 2 * INSET))
                : new Rect(box.x() + INSET, box.y() + 2,
                Math.max(0, box.width() - 2 * INSET), Math.max(0, box.height() - 4));
        canvas.withClip(inner, clip -> {
            @Nullable RedactionReason redaction = null;
            if (!c.isUnredacted()) {
                RedactionReasons reasons = c.environment().get(Environment.REDACTION_REASONS);
                if (reasons.contains(RedactionReason.PRIVACY) && c.isSensitive()) {
                    redaction = RedactionReason.PRIVACY;
                } else if (reasons.contains(RedactionReason.PLACEHOLDER)) {
                    redaction = RedactionReason.PLACEHOLDER;
                }
            }
            if (redaction != null) {
                float alpha = redaction == RedactionReason.PRIVACY ? 0.38f : 0.22f;
                float barH = Math.max(4f, Math.min(inner.height() * 0.65f, current.extent().height() * 0.7f));
                float barW = Math.max(0f, inner.width() * 0.8f);
                var bar = vertical
                        ? new Rect(inner.centerX() - barH / 2, inner.y() + 2, barH, Math.max(0f, inner.height() * 0.8f))
                        : new Rect(inner.x(), inner.centerY() - barH / 2, barW, barH);
                float radius = Math.min(4f, Math.min(bar.width(), bar.height()) * 0.5f);
                var maskColor = Color.of(textColor.space(), textColor.c0(), textColor.c1(), textColor.c2(),
                        textColor.alpha() * alpha);
                if (!bar.isEmpty()) clip.fillRoundedRect(RoundedRect.of(bar, CornerRadii.all(radius)), Brush.solid(maskColor));
                return;
            }
            int start = c.selectionStartUTF16();
            int end = c.selectionEndUTF16();
            if (!c.hasPreedit() && start < end) {
                String doc = c.text();
                int visA = c.isPassword() ? TextInputEditing.clusters(doc, start) : start;
                int visB = c.isPassword() ? TextInputEditing.clusters(doc, end) : end;
                var selBrush = Brush.solid(selectionColor);
                for (var r : TextInputEditing.clampedSelectionRects(current, visA, visB)) {
                    clip.fillRect(new Rect(textX + r.x(), top + r.y(), r.width(), r.height()), selBrush);
                }
            }
            @Nullable TextLayoutResult hint = c.hintLayout();
            if (hint != null) {
                var extent = hint.extent();
                clip.drawGlyphRuns(hint.glyphRuns(), vertical ? (box.width() - extent.width()) / 2 : INSET,
                        vertical ? INSET : (box.height() - extent.height()) / 2,
                        Brush.solid(placeholderColor));
            } else {
                clip.drawGlyphRuns(current.glyphRuns(), textX, top, ink);
            }
            if (c.hasPreedit() && !c.isPassword()) {
                var preBrush = Brush.solid(Color.of(textColor.space(), textColor.c0(), textColor.c1(),
                        textColor.c2(), textColor.alpha() * 0.7f));
                int anchor = c.preeditAnchor();
                for (var r : TextInputEditing.clampedSelectionRects(current, anchor, anchor + c.preeditLength())) {
                    clip.fillRect(underline(current, r, textX, top, 1), preBrush);
                }
                int clauseStart = c.clauseStart();
                int clauseEnd = c.clauseEnd();
                if (clauseStart < clauseEnd) {
                    var clauseBrush = Brush.solid(preeditAccent);
                    for (var r : TextInputEditing.clampedSelectionRects(current, anchor + clauseStart, anchor + clauseEnd)) {
                        clip.fillRect(underline(current, r, textX, top, 2), clauseBrush);
                    }
                }
            }
            if (focus && !disabled) {
                var caret = c.caretRect(current, textX, top, Math.max(1.5f, 1 / scale));
                c.setLastCaretRect(caret);
                // Always emit the same FILL_RECT opcode so diffDamage isolates only the caret rect.
                clip.fillRect(caret, Brush.solid(c.isCaretVisible() ? caretColor : Color.TRANSPARENT));
            } else {
                c.setLastCaretRect(Rect.EMPTY);
            }
        });
    }

    /// Places composition feedback on the line-under edge.
    static Rect underline(TextLayoutResult layout, Rect r, float x, float y, float thickness) {
        return switch (layout.writingMode()) {
            case VERTICAL_LR -> new Rect(x + r.maxX() - thickness, y + r.y(), thickness, r.height());
            case VERTICAL_RL -> new Rect(x + r.x(), y + r.y(), thickness, r.height());
            case HORIZONTAL_TB -> new Rect(x + r.x(), y + r.maxY() - thickness, r.width(), thickness);
        };
    }
}
