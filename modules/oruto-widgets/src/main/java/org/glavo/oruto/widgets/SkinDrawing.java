package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared logical-axis layout, icon/label painting, rounded borders, tones, and focus-ring helpers for control skins.
@NotNullByDefault
public final class SkinDrawing {
    /// Static skin drawing helpers only.
    private SkinDrawing() {}

    /// Constrains preferred inline and block dimensions in the control's active writing mode.
    public static LayoutMetrics measureBox(ThemedControl<?> c, BoxConstraints limits, float inline, float block) {
        var size = limits.constrain(c.isVerticalWriting() ? new Size(block, inline) : new Size(inline, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Measures and centers a hybrid {@link ActionButtonWidget} content slot inside logical padding.
    public static LayoutMetrics measureContentButton(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits,
                                                     float padInline, float padBlock, float minHeight) {
        return measureContentButton(c, cx, limits, padInline, padBlock, minHeight, minHeight);
    }

    /// Measures and centers a hybrid {@link ActionButtonWidget} content slot inside logical padding with distinct minimum inline and block extents.
    public static LayoutMetrics measureContentButton(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits,
                                                     float padInline, float padBlock, float minInline, float minBlock) {
        return measureContentSlot(c, cx, limits, padInline, padBlock, minInline, minBlock);
    }

    /// Measures and centers a hybrid control content slot inside logical padding with distinct minimum inline and block extents.
    public static LayoutMetrics measureContentSlot(ThemedControl<?> c, LayoutContext cx, BoxConstraints limits,
                                                   float padInline, float padBlock, float minInline, float minBlock) {
        @Nullable Widget slot = c.contentSlot();
        if (slot == null) {
            return measureBox(c, limits, minInline, minBlock);
        }
        boolean vertical = c.isVerticalWriting();
        float padX = vertical ? padBlock : padInline;
        float padY = vertical ? padInline : padBlock;
        var inner = limits.deflate(2f * padX, 2f * padY);
        var childMetrics = cx.layout(slot, inner);
        float minW = vertical ? minBlock : minInline;
        float minH = vertical ? minInline : minBlock;
        var size = limits.constrain(new Size(
                Math.max(minW, childMetrics.width() + 2f * padX),
                Math.max(minH, childMetrics.height() + 2f * padY)));
        cx.place(slot, (size.width() - childMetrics.width()) * 0.5f, (size.height() - childMetrics.height()) * 0.5f);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Returns the logical inline extent of a physical rectangle.
    public static float length(ThemedControl<?> c, Rect b) {
        return c.isVerticalWriting() ? b.height() : b.width();
    }

    /// Returns the logical block extent of a physical rectangle.
    public static float thickness(ThemedControl<?> c, Rect b) {
        return c.isVerticalWriting() ? b.width() : b.height();
    }

    /// Centers a slot on the block axis at the requested logical inline offset, mirroring RTL horizontally.
    public static Rect slot(ThemedControl<?> c, Rect b, float start, float span, float block) {
        if (c.isVerticalWriting()) {
            return new Rect(b.centerX() - block * 0.5f, b.y() + start, block, span);
        }
        return new Rect(c.isRtlHorizontal() ? b.maxX() - start - span : b.x() + start,
                b.centerY() - block * 0.5f, span, block);
    }

    /// Shapes a single line at the control's density font size and requested weight.
    public static @Nullable TextLayoutResult label(ThemedControl<?> c, String text, ControlSize size, int weight) {
        return text.isEmpty() ? null
                : c.shapeText(text, weight, c.environment().get(Environment.WRITING_MODE), c.theme().fontSize(size));
    }

    /// Returns the inline advance of a shaped label, falling back to an estimate when no font chain is installed.
    public static float advance(ThemedControl<?> c, @Nullable TextLayoutResult text, String fallback) {
        if (text == null) return 7f * fallback.length();
        return c.isVerticalWriting() ? text.extent().height() : text.extent().width();
    }

    /// Paints a shaped label centered on both axes.
    public static void centered(Canvas canvas, Rect b, @Nullable TextLayoutResult text, Color ink) {
        if (text != null) {
            canvas.drawGlyphRuns(text.glyphRuns(),
                    b.centerX() - text.extent().width() * 0.5f,
                    b.centerY() - text.extent().height() * 0.5f,
                    Brush.solid(ink));
        }
    }

    /// Paints a shaped label starting at its logical inline offset.
    public static void text(ThemedControl<?> c, Canvas canvas, Rect b, float start,
                            @Nullable TextLayoutResult text, Color ink) {
        if (text != null) {
            centered(canvas, slot(c, b, start, advance(c, text, ""), thickness(c, b)), text, ink);
        }
    }

    /// Computes combined inline span for a label plus optional leading and trailing icons.
    public static float span(float labelAdvance, @Nullable StandardIcon leading,
                             @Nullable StandardIcon trailing, float edge, float iconGap) {
        int icons = (leading == null ? 0 : 1) + (trailing == null ? 0 : 1);
        return labelAdvance + icons * edge + iconGap * Math.max(0, icons - (labelAdvance == 0f ? 1 : 0));
    }

    /// Centers and clips a command label alongside optional leading and trailing vector icons.
    public static void content(ThemedControl<?> c, Canvas canvas, Rect box, @Nullable TextLayoutResult label,
                               @Nullable StandardIcon leading, @Nullable StandardIcon trailing,
                               float edge, float iconGap, float strokeWeight, Color ink) {
        if (box.isEmpty()) return;
        float total = span(advance(c, label, ""), leading, trailing, edge, iconGap);
        float start = (length(c, box) - total) * 0.5f;
        canvas.withClip(box, clip -> {
            if (leading != null) {
                VectorIcons.paint(clip, leading, slot(c, box, start, edge, edge), ink, strokeWeight);
            }
            text(c, clip, box, start + (leading == null ? 0f : edge + iconGap), label, ink);
            if (trailing != null) {
                VectorIcons.paint(clip, trailing, slot(c, box, start + total - edge, edge, edge), ink, strokeWeight);
            }
        });
    }

    /// Returns a rounded rectangle whose uniform corner radius is capped to half the shorter side.
    public static RoundedRect rounded(Rect b, float radius) {
        return RoundedRect.of(b, CornerRadii.all(Math.max(0f, Math.min(radius, Math.min(b.width(), b.height()) * 0.5f))));
    }

    /// Strokes entirely inside {@code b} with a uniform corner radius.
    public static void border(Canvas canvas, Rect b, float radius, float width, Color color) {
        border(canvas, b, CornerRadii.all(radius), width, color);
    }

    /// Strokes entirely inside {@code b} while preserving per-corner radii.
    public static void border(Canvas canvas, Rect b, CornerRadii radii, float width, Color color) {
        if (width <= 0f) return;
        var inset = b.inset(width * 0.5f, width * 0.5f);
        if (!inset.isEmpty()) {
            float half = width * 0.5f;
            float maxR = Math.min(inset.width(), inset.height()) * 0.5f;
            var inner = new CornerRadii(
                    Math.min(maxR, Math.max(0f, radii.topLeft() - half)),
                    Math.min(maxR, Math.max(0f, radii.topRight() - half)),
                    Math.min(maxR, Math.max(0f, radii.bottomRight() - half)),
                    Math.min(maxR, Math.max(0f, radii.bottomLeft() - half)));
            canvas.strokeRoundedRect(RoundedRect.of(inset, inner), width, Brush.solid(color));
        }
    }

    /// Clamps each corner radius to half the shorter dimension of {@code bounds}.
    public static CornerRadii clampRadii(Rect bounds, CornerRadii raw) {
        float maxR = Math.min(bounds.width(), bounds.height()) * 0.5f;
        return new CornerRadii(
                Math.min(maxR, Math.max(0f, raw.topLeft())),
                Math.min(maxR, Math.max(0f, raw.topRight())),
                Math.min(maxR, Math.max(0f, raw.bottomRight())),
                Math.min(maxR, Math.max(0f, raw.bottomLeft())));
    }

    /// Maps semantic widget tone onto {@link ThemePalette} colors.
    public static Color tone(Tone tone, ThemePalette palette) {
        return switch (tone) {
            case NEUTRAL -> palette.textSecondary();
            case ACCENT -> palette.accent();
            case INFORMATIVE -> palette.informative();
            case POSITIVE -> palette.positive();
            case WARNING -> palette.notice();
            case NEGATIVE -> palette.negative();
        };
    }

    /// Reports whether {@code widget} or any ancestor widget is disabled.
    public static boolean isEffectivelyDisabled(Widget widget) {
        for (@Nullable Widget node = widget; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return false;
    }

    /// Paints an outer focus ring clamped inside {@code clip}, preserving sharp `0f` and per-corner radii.
    public static void outerFocusRing(Widget owner, Canvas canvas, Rect clip, Rect box,
                                      CornerRadii radii, @Nullable PartId part,
                                      float ringWidth, float gap, Color color) {
        if (isEffectivelyDisabled(owner)) return;
        if (part != null && owner instanceof Control<?, ?> control && control.isPartDisabled(part)) return;
        int mask = part != null && owner instanceof Control<?, ?> control
                ? control.partPseudoStateMask(part) : owner.pseudoStateMask();
        if ((mask & PseudoState.FOCUS_VISIBLE.mask()) == 0) return;
        float room = Math.min(Math.min(box.x() - clip.x(), clip.maxX() - box.maxX()),
                Math.min(box.y() - clip.y(), clip.maxY() - box.maxY()));
        float expansion = Math.clamp(room, 0f, ringWidth + gap);
        var outer = box.outset(expansion, expansion).intersect(clip);
        if (outer.isEmpty()) return;
        float maxR = Math.min(outer.width(), outer.height()) * 0.5f;
        var outerRadii = new CornerRadii(
                radii.topLeft() > 0f ? Math.min(maxR, radii.topLeft() + expansion) : 0f,
                radii.topRight() > 0f ? Math.min(maxR, radii.topRight() + expansion) : 0f,
                radii.bottomRight() > 0f ? Math.min(maxR, radii.bottomRight() + expansion) : 0f,
                radii.bottomLeft() > 0f ? Math.min(maxR, radii.bottomLeft() + expansion) : 0f);
        border(canvas, outer, outerRadii, ringWidth, color);
    }

    /// Paints an inner focus ring inside {@code box}, preserving per-corner radii.
    public static void innerFocusRing(Widget owner, Canvas canvas, Rect box,
                                      CornerRadii radii, @Nullable PartId part, float ringWidth, Color color) {
        if (isEffectivelyDisabled(owner)) return;
        if (part != null && owner instanceof Control<?, ?> control && control.isPartDisabled(part)) return;
        int mask = part != null && owner instanceof Control<?, ?> control
                ? control.partPseudoStateMask(part) : owner.pseudoStateMask();
        if ((mask & PseudoState.FOCUS_VISIBLE.mask()) == 0) return;
        border(canvas, box, radii, ringWidth, color);
    }
}
