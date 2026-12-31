package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.spi.surface.CursorShape;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.widgets.ColorPickerWidget.PANEL_WIDTH;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.*;

/// Hue and opacity controls with shared transparency preview.
@NotNullByDefault
final class ColorPickerChannelSliders {
    /// No instances.
    private ColorPickerChannelSliders() {}

    /// Logical height of the horizontal hue and alpha sliders.
    private static final float SLIDER_HEIGHT = 14f;
    /// Seven-stop HSV hue spectrum sweeping 0 through 360 degrees.
    private static final @Unmodifiable List<ColorStop> HUE_STOPS = List.of(
            new ColorStop(0f / 6f, Color.srgb(1f, 0f, 0f)),
            new ColorStop(1f / 6f, Color.srgb(1f, 1f, 0f)),
            new ColorStop(2f / 6f, Color.srgb(0f, 1f, 0f)),
            new ColorStop(3f / 6f, Color.srgb(0f, 1f, 1f)),
            new ColorStop(4f / 6f, Color.srgb(0f, 0f, 1f)),
            new ColorStop(5f / 6f, Color.srgb(1f, 0f, 1f)),
            new ColorStop(6f / 6f, Color.srgb(1f, 0f, 0f)));
    /// Light square color for alpha checkerboards.
    private static final Color CHECKER_LIGHT = Color.argb8(0xffffffff);
    /// Neutral square color for alpha checkerboards.
    private static final Color CHECKER_DARK = Color.argb8(0xffd1d5db);

    /// Draws an alternating checkerboard grid clipped inside `shape`.
    static void paintCheckerboard(Canvas canvas, RoundedRect shape, float cellSize) {
        var box = shape.bounds();
        canvas.withClip(shape, clip -> {
            clip.fillRect(box, Brush.solid(CHECKER_LIGHT));
            int cols = (int) Math.ceil(box.width() / cellSize);
            int rows = (int) Math.ceil(box.height() / cellSize);
            var dark = Brush.solid(CHECKER_DARK);
            for (int row = 0; row < rows; row++) {
                for (int col = (row & 1); col < cols; col += 2) {
                    clip.fillRect(new Rect(box.x() + col * cellSize, box.y() + row * cellSize, cellSize, cellSize), dark);
                }
            }
        });
    }

    /// Horizontal 7-stop HSV hue bar.
    @NotNullByDefault
    static final class HueSlider extends ThemedControl<HueSlider> implements FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId part) {
            return part == null && !owner.isEffectivelyDisabled();
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            if (!supportsEditMode(part)) return false;
            float next = Math.clamp(owner.hue() + delta * 5f, 0f, 359.99f);
            owner.commitHsv(next, owner.saturation(), owner.brightness(), owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
            return true;
        }
        /// Owning picker state.
        private final ColorPickerWidget owner;
        /// Active pointer capture id or -1.
        private int pointer = -1;

        /// Creates the hue spectrum bar.
        HueSlider(ColorPickerWidget owner) {
            super(new HueBehavior(), new HueSkin());
            this.owner = owner;
            semanticName("Hue");
            style(s -> s.cursor(CursorShape.GRAB).pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)));
        }

        /// Repaints when external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Clears active capture state on unmount.
        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Updates hue from pointer position while retaining saturation, value, and alpha.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float t = clamp01(cx.localX() / Math.max(1f, b.width()));
            float degrees = t >= 1f ? 359.99f : t * 360f;
            owner.commitHsv(degrees, owner.saturation(), owner.brightness(), owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes hue slider semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
        @Override public Double semanticValueMin() { return 0d; }
        @Override public Double semanticValueMax() { return 360d; }
        @Override public Double semanticValueNow() { return (double) owner.hue(); }

        /// Begins pointer capture on the hue bar.
        void beginCapture(RoutedEventContext<PointerEvent> cx) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
            pointer = cx.event().pointerId();
            runtime().inputDispatcher().setPointerCapture(pointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            pick(cx);
        }

        /// Releases active pointer capture.
        void endCapture() {
            runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = -1;
            setPseudoState(PseudoState.PRESSED, false);
        }
    }

    /// Pointer and keyboard behavior for the hue bar.
    @NotNullByDefault
    private static final class HueBehavior implements ControlBehavior<HueSlider> {
        /// Captures primary pointer drags along the hue track.
        @Override public void pointer(HueSlider c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && !c.owner.isEffectivelyDisabled()) {
                c.beginCapture(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.pick(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                c.endCapture();
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Steps hue with Left/Right (±1° / ±15° with Shift) and jumps with Home/End.
        @Override public void key(HueSlider c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 15f : 1f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT -> c.owner.hue() - step;
                case RIGHT -> c.owner.hue() + step;
                case HOME -> 0f;
                case END -> 360f;
                default -> Float.NaN;
            };
            if (Float.isNaN(next)) return;
            c.owner.commitHsv(next >= 360f ? 359.99f : Math.max(0f, next), c.owner.saturation(), c.owner.brightness(), c.owner.alphaValue());
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Paints the 7-stop linear hue gradient pill and draggable thumb.
    @NotNullByDefault
    private static final class HueSkin implements ControlSkin<HueSlider> {
        /// Reserves pill slider bounds.
        @Override public LayoutMetrics measure(HueSlider c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SLIDER_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the rainbow track and thumb indicator.
        @Override public void paint(HueSlider c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float r = box.height() * 0.5f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), r);
            canvas.fillRoundedRect(pill, Gradient.linear(
                    new Point(box.x(), box.y()), new Point(box.maxX(), box.y()),
                    HUE_STOPS, GradientSpread.CLAMP, GradientInterpolation.SRGB));
            canvas.strokeRoundedRect(pill, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float t = clamp01(c.owner.hue() / 360f);
            float tx = box.x() + r + t * Math.max(0f, box.width() - box.height());
            float ty = box.centerY();
            canvas.fillCircle(tx, ty, r + 0.5f, Brush.solid(hsvToColor(c.owner.hue(), 1f, 1f, 1f)));
            canvas.strokeCircle(tx, ty, r + 0.5f, 2f, Brush.solid(Color.WHITE));
            canvas.strokeCircle(tx, ty, r + 1.5f, 1f, Brush.solid(Color.argb8(0x66000000)));
            c.ring(canvas, box, r, null);
        }
    }

    /// Horizontal alpha slider over a deterministic checkerboard underlay.
    @NotNullByDefault
    static final class AlphaSlider extends ThemedControl<AlphaSlider> implements FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId part) {
            return part == null && !owner.isEffectivelyDisabled();
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            if (!supportsEditMode(part)) return false;
            float next = clamp01(owner.alphaValue() + delta * 0.04f);
            owner.commitHsv(owner.hue(), owner.saturation(), owner.brightness(), next);
            markDirty(DirtyDomain.PAINT);
            return true;
        }
        /// Owning picker state.
        private final ColorPickerWidget owner;
        /// Active pointer capture id or -1.
        private int pointer = -1;

        /// Creates the opacity bar.
        AlphaSlider(ColorPickerWidget owner) {
            super(new AlphaBehavior(), new AlphaSkin());
            this.owner = owner;
            semanticName("Opacity");
            style(s -> s.cursor(CursorShape.GRAB).pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)));
        }

        /// Repaints when external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Clears active capture state on unmount.
        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Updates alpha from pointer position while retaining HSV hue, saturation, and value.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float a = clamp01(cx.localX() / Math.max(1f, b.width()));
            owner.commitHsv(owner.hue(), owner.saturation(), owner.brightness(), a);
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes alpha slider semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
        @Override public Double semanticValueMin() { return 0d; }
        @Override public Double semanticValueMax() { return 1d; }
        @Override public Double semanticValueNow() { return (double) owner.alphaValue(); }

        /// Begins pointer capture on the alpha bar.
        void beginCapture(RoutedEventContext<PointerEvent> cx) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
            pointer = cx.event().pointerId();
            runtime().inputDispatcher().setPointerCapture(pointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            pick(cx);
        }

        /// Releases active pointer capture.
        void endCapture() {
            runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = -1;
            setPseudoState(PseudoState.PRESSED, false);
        }
    }

    /// Pointer and keyboard behavior for the opacity slider.
    @NotNullByDefault
    private static final class AlphaBehavior implements ControlBehavior<AlphaSlider> {
        /// Captures primary pointer drags along the alpha track.
        @Override public void pointer(AlphaSlider c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && !c.owner.isEffectivelyDisabled()) {
                c.beginCapture(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.pick(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                c.endCapture();
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Steps alpha with Left/Right (±0.01 / ±0.10 with Shift).
        @Override public void key(AlphaSlider c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 0.10f : 0.01f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT -> c.owner.alphaValue() - step;
                case RIGHT -> c.owner.alphaValue() + step;
                case HOME -> 0f;
                case END -> 1f;
                default -> Float.NaN;
            };
            if (Float.isNaN(next)) return;
            c.owner.commitHsv(c.owner.hue(), c.owner.saturation(), c.owner.brightness(), next);
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Paints the checkerboard underlay, transparent-to-opaque gradient, and thumb.
    @NotNullByDefault
    private static final class AlphaSkin implements ControlSkin<AlphaSlider> {
        /// Reserves pill slider bounds.
        @Override public LayoutMetrics measure(AlphaSlider c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SLIDER_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the checkerboard, alpha gradient, and circular thumb.
        @Override public void paint(AlphaSlider c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float r = box.height() * 0.5f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), r);
            paintCheckerboard(canvas, pill, 5f);
            Color opaque = hsvToColor(c.owner.hue(), c.owner.saturation(), c.owner.brightness(), 1f);
            Color transparent = Color.srgb(opaque.c0(), opaque.c1(), opaque.c2(), 0f);
            canvas.fillRoundedRect(pill, Gradient.linear(
                    box.x(), box.y(), box.maxX(), box.y(), transparent, opaque));
            canvas.strokeRoundedRect(pill, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float t = clamp01(c.owner.alphaValue());
            float tx = box.x() + r + t * Math.max(0f, box.width() - box.height());
            float ty = box.centerY();
            canvas.fillCircle(tx, ty, r + 0.5f, Brush.solid(Color.srgb(opaque.c0(), opaque.c1(), opaque.c2(), t)));
            canvas.strokeCircle(tx, ty, r + 0.5f, 2f, Brush.solid(Color.WHITE));
            canvas.strokeCircle(tx, ty, r + 1.5f, 1f, Brush.solid(Color.argb8(0x66000000)));
            c.ring(canvas, box, r, null);
        }
    }
}
