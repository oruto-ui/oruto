package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ThemeAppearance;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.widgets.ColorPickerWidget.PANEL_WIDTH;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.*;
import static org.glavo.oruto.widgets.ColorPickerChannelSliders.paintCheckerboard;

/// Popover trigger and preset color choices.
@NotNullByDefault
final class ColorPickerTriggerAndSwatches {
    /// No instances.
    private ColorPickerTriggerAndSwatches() {}

    /// Logical edge length of each preset color chip.
    private static final float SWATCH_SIZE = 20f;
    /// Logical spacing between preset swatches.
    private static final float SWATCH_GAP = 6f;

    /// Focusable swatch button that opens the popover color panel.
    @NotNullByDefault
    static final class Trigger extends ThemedControl<Trigger> {
        /// Owning picker state.
        private final ColorPickerWidget owner;

        /// Creates a popover trigger button.
        Trigger(ColorPickerWidget owner) {
            super(new TriggerBehavior(), new TriggerSkin());
            this.owner = owner;
            semanticName("Color");
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Watches active color and popover expansion.
        @Override protected void onMount() {
            super.onMount();
            watchLayout(() -> {
                owner.source.get();
                owner.format.get();
                owner.open.get();
            });
        }

        /// Exposes button semantics with expansion state.
        @Override public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Reports popover expansion for assistive technologies.
        @Override public int semanticFlags(@Nullable PartId part) {
            return owner.open.peek() ? SemanticFlag.EXPANDED.mask() : 0;
        }

        /// Reports the formatted active color as the semantic label.
        @Override public String semanticName() {
            @Nullable String explicit = super.semanticName();
            String value = formatColor(owner.value(), owner.format.peek(), owner.showsAlpha());
            return explicit != null && !explicit.isEmpty() ? explicit + " " + value : value;
        }

        /// Toggles the popover unless effectively disabled.
        private void toggle() {
            if (owner.isEffectivelyDisabled()) return;
            owner.open.set(!owner.open.peek());
        }

        /// Requests pointer focus on this trigger.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Shapes trigger readout text.
        @Nullable TextLayoutResult shapeReadout(String text, float fontSize) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize);
        }
    }

    /// Input behavior for the popover color trigger.
    @NotNullByDefault
    private static final class TriggerBehavior implements ControlBehavior<Trigger> {
        /// Toggles on primary press.
        @Override public void pointer(Trigger c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && !c.owner.isEffectivelyDisabled()) {
                c.focusSelf();
                c.toggle();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Supports Enter, Space, and Down arrow to open/toggle the picker.
        @Override public void key(Trigger c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            switch (cx.event().physicalKey()) {
                case ENTER, SPACE -> c.toggle();
                case DOWN -> { if (!c.owner.open.peek()) c.owner.open.set(true); }
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Supports assistive click activation.
        @Override public boolean perform(Trigger c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEffectivelyDisabled()) return false;
            c.toggle();
            return true;
        }
    }

    /// Draws the swatch preview, formatted readout, and chevron indicator.
    @NotNullByDefault
    private static final class TriggerSkin implements ControlSkin<Trigger> {
        /// Cached formatted readout layout.
        private @Nullable TextLayoutResult label;

        /// Computes trigger bounds aligned with sibling form controls.
        @Override public LayoutMetrics measure(Trigger c, LayoutContext cx, BoxConstraints limits) {
            var picker = c.owner;
            String text = formatColor(picker.value(), picker.format.peek(), picker.showsAlpha());
            boolean vertical = cx.writingMode().isVertical();
            label = c.shapeReadout(text, c.theme().fontSize(picker.triggerSize()));
            float textW = label == null ? text.length() * 7.5f : label.extent().width();
            float height = c.theme().height(picker.triggerSize());
            float width = Math.max(132f, 10f + 18f + 8f + textW + 28f);
            var size = limits.constrain(vertical ? new Size(height, width) : new Size(width, height));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders swatch checkerboard, fill, readout, and dropdown chevron.
        @Override public void paint(Trigger c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            boolean disabled = c.owner.isEffectivelyDisabled();
            boolean hover = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean expanded = c.owner.open.peek();
            var outline = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
            canvas.fillRoundedRect(outline, Brush.solid(disabled ? p.surfaceSubtle()
                    : hover ? p.surfaceHover() : p.surface()));
            canvas.strokeRoundedRect(outline, expanded ? 1.5f : 1f,
                    Brush.solid(expanded ? p.accent() : disabled ? p.borderSubtle()
                            : hover ? p.borderStrong() : p.border()));

            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float swatchEdge = Math.min(18f, Math.max(12f, box.height() - 10f));
            float sx = rtl ? box.maxX() - 8f - swatchEdge : box.x() + 8f;
            float sy = box.centerY() - swatchEdge * 0.5f;
            var swatchShape = RoundedRect.of(sx, sy, swatchEdge, swatchEdge, 4f);
            Color current = c.owner.value().toSRGB();
            if (c.owner.showsAlpha() || current.alpha() < 0.999f) {
                paintCheckerboard(canvas, swatchShape, 4f);
            }
            canvas.fillRoundedRect(swatchShape, Brush.solid(current));
            canvas.strokeRoundedRect(swatchShape, 1f, Brush.solid(p.border()));

            var chevron = new Rect(rtl ? box.x() + 8f : box.maxX() - 22f, box.centerY() - 7f, 14f, 14f);
            var ink = disabled ? p.textDisabled() : p.textPrimary();
            VectorIcons.paint(canvas, expanded ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    chevron, disabled ? p.textDisabled() : p.textSecondary(), 1.5f);

            if (label != null) {
                var clip = new Rect(box.x() + (rtl ? 24f : 16f + swatchEdge), box.y(),
                        Math.max(0f, box.width() - swatchEdge - 40f), box.height());
                float tx = rtl ? clip.maxX() - label.extent().width() : clip.x();
                float ty = box.centerY() - label.extent().height() * 0.5f;
                canvas.withClip(clip, cl -> cl.drawGlyphRuns(label.glyphRuns(), tx, ty, Brush.solid(ink)));
            }
            c.ring(canvas, box, 6f, null);
        }
    }

    /// Wrapping horizontal row of preset color chips.
    @NotNullByDefault
    static final class SwatchRow extends ContainerWidget {
        /// Builds one button chip per preset color.
        SwatchRow(ColorPickerWidget owner, @Unmodifiable List<Color> colors) {
            var nodes = new Widget[colors.size()];
            for (int i = 0; i < colors.size(); i++) {
                nodes[i] = new SwatchButton(owner, colors.get(i));
            }
            children(nodes);
        }

        /// Wraps fixed-size chips across lines cleanly.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : PANEL_WIDTH;
            var loose = BoxConstraints.loose(new Size(SWATCH_SIZE, SWATCH_SIZE));
            float x = 0f, y = 0f, maxUsed = 0f;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var kids = children();
            for (var kid : kids) {
                cx.layout(kid, loose, false);
                if (x > 0f && x + SWATCH_SIZE > maxW) {
                    x = 0f;
                    y += SWATCH_SIZE + SWATCH_GAP;
                }
                x += SWATCH_SIZE + SWATCH_GAP;
                maxUsed = Math.max(maxUsed, x - SWATCH_GAP);
            }
            float totalW = Math.clamp(maxUsed, limits.minWidth(), maxW);
            float totalH = kids.isEmpty() ? 0f : y + SWATCH_SIZE;
            x = 0f;
            y = 0f;
            for (var kid : kids) {
                if (x > 0f && x + SWATCH_SIZE > maxW) {
                    x = 0f;
                    y += SWATCH_SIZE + SWATCH_GAP;
                }
                cx.place(kid, rtl ? totalW - x - SWATCH_SIZE : x, y);
                x += SWATCH_SIZE + SWATCH_GAP;
            }
            return LayoutMetrics.of(totalW, Math.clamp(totalH, limits.minHeight(), limits.maxHeight()));
        }
    }

    /// Individual clickable preset color swatch chip.
    @NotNullByDefault
    private static final class SwatchButton extends ThemedControl<SwatchButton> {
        /// Owning picker state.
        private final ColorPickerWidget owner;
        /// Preset color represented by this chip.
        private final Color color;

        /// Creates one selectable swatch chip.
        SwatchButton(ColorPickerWidget owner, Color color) {
            super(new SwatchBehavior(), new SwatchSkin());
            this.owner = owner;
            this.color = color.toSRGB();
            semanticName(formatColor(this.color, ColorFormat.HEX, true));
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Repaints selection ring on external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Selects this preset swatch.
        private void select() {
            owner.commitColor(color, true);
            markDirty(DirtyDomain.PAINT);
        }

        /// Requests pointer focus on this swatch.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Exposes button semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

        /// Marks the matching swatch as pressed/selected.
        @Override public int semanticFlags(@Nullable PartId part) {
            return sameQuantized(owner.value(), color) ? SemanticFlag.CHECKED.mask() : 0;
        }
    }

    /// Pointer and keyboard behavior for a preset color swatch.
    @NotNullByDefault
    private static final class SwatchBehavior implements ControlBehavior<SwatchButton> {
        /// Selects on primary press.
        @Override public void pointer(SwatchButton c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1 && !c.owner.isEffectivelyDisabled()) {
                c.focusSelf();
                c.select();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Selects on Enter or Space.
        @Override public void key(SwatchButton c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.DOWN && !c.owner.isEffectivelyDisabled()
                    && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                c.select();
                cx.preventDefault();
            }
        }

        /// Supports assistive click activation.
        @Override public boolean perform(SwatchButton c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEffectivelyDisabled()) return false;
            c.select();
            return true;
        }
    }

    /// Renders a rounded preset color chip with selection ring and keyboard focus ring.
    @NotNullByDefault
    private static final class SwatchSkin implements ControlSkin<SwatchButton> {
        /// Fixed square chip bounds.
        @Override public LayoutMetrics measure(SwatchButton c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(SWATCH_SIZE, SWATCH_SIZE));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the checkerboard (if translucent), color fill, border, and selection ring.
        @Override public void paint(SwatchButton c, Canvas canvas, Rect box, float scale) {
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 5f);
            if (c.color.alpha() < 0.999f) paintCheckerboard(canvas, shape, 4f);
            canvas.fillRoundedRect(shape, Brush.solid(c.color));
            var p = c.theme().palette();
            boolean selected = sameQuantized(c.owner.value(), c.color);
            boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            canvas.strokeRoundedRect(shape, selected ? 2f : 1f,
                    Brush.solid(selected ? p.accent() : contrast ? p.border() : p.borderSubtle()));
            c.ring(canvas, box, 5f, null);
        }
    }
}
