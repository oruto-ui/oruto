package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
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
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.LinearGradient;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.widgets.ColorPickerWidget.PANEL_WIDTH;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.*;

/// Saturation and brightness input surface.
@NotNullByDefault
final class ColorPickerAreaCanvas {
    /// No instances.
    private ColorPickerAreaCanvas() {}

    /// Logical height of the 2D saturation-by-value canvas.
    private static final float SV_HEIGHT = 148f;

    /// Interactive 2D saturation-by-value canvas drawn strictly with two stacked linear gradients.
    @NotNullByDefault
    static final class SvCanvas extends ThemedControl<SvCanvas> implements FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId part) {
            return part == null && !owner.isEffectivelyDisabled();
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            return handleEditStep2D(part, delta, 0);
        }

        @Override public boolean handleEditStep2D(@Nullable PartId part, int dx, int dy) {
            if (!supportsEditMode(part)) return false;
            float s = clamp01(owner.saturation() + dx * 0.04f);
            float v = clamp01(owner.brightness() - dy * 0.04f);
            owner.commitHsv(owner.hue(), s, v, owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
            return true;
        }
        /// Owning picker state.
        private final ColorPickerWidget owner;
        /// Active pointer capture identifier or -1 when idle.
        private int pointer = -1;

        /// Creates the 2D SV spectrum canvas.
        SvCanvas(ColorPickerWidget owner) {
            super(new SvBehavior(), new SvSkin());
            this.owner = owner;
            semanticName("Saturation and brightness");
            style(s -> s.cursor(CursorShape.CROSSHAIR));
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

        /// Maps pointer coordinates to clamped `(saturation, value)`.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float s = clamp01(cx.localX() / Math.max(1f, b.width()));
            float v = clamp01(1f - cx.localY() / Math.max(1f, b.height()));
            owner.commitHsv(owner.hue(), s, v, owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes the canvas as a slider-like adjustable control.
        @Override public SemanticRole semanticRole() {
            return SemanticRole.SLIDER;
        }

        /// Begins pointer capture on this SV plane.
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

    /// Pointer capture and keyboard adjustment behavior for the 2D SV canvas.
    @NotNullByDefault
    private static final class SvBehavior implements ControlBehavior<SvCanvas> {
        /// Captures primary pointer drags across the SV plane.
        @Override public void pointer(SvCanvas c, RoutedEventContext<PointerEvent> cx) {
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

        /// Adjusts saturation with Left/Right and value with Up/Down (Shift accelerates).
        @Override public void key(SvCanvas c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 0.10f : 0.02f;
            float s = c.owner.saturation();
            float v = c.owner.brightness();
            switch (cx.event().physicalKey()) {
                case LEFT -> s -= step;
                case RIGHT -> s += step;
                case UP -> v += step;
                case DOWN -> v -= step;
                default -> { return; }
            }
            c.owner.commitHsv(c.owner.hue(), s, v, c.owner.alphaValue());
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Reusable brushes for a fixed plane and hue.
    @NotNullByDefault
    private record Plane(Rect bounds, float hue, LinearGradient saturation, LinearGradient value) {
        /// Creates both layers in local coordinates.
        Plane(Rect box, float hue) {
            this(box, hue, Gradient.linear(box.x(), box.y(), box.maxX(), box.y(),
                            Color.WHITE, hsvToColor(hue, 1f, 1f, 1f)),
                    Gradient.linear(box.x(), box.y(), box.x(), box.maxY(), Color.TRANSPARENT, Color.BLACK));
        }
    }

    /// Renders the stacked white-to-hue and transparent-to-black gradients plus dual-ring reticle.
    @NotNullByDefault
    private static final class SvSkin implements ControlSkin<SvCanvas> {
        /// Moving only the reticle preserves both gradients.
        private @Nullable Plane plane;

        /// Reserves the fixed SV plane aspect ratio.
        @Override public LayoutMetrics measure(SvCanvas c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SV_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the pure-vector SV plane and high-contrast circular reticle.
        @Override public void paint(SvCanvas c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
            float hue = c.owner.hue();
            if (plane == null || plane.hue() != hue || !plane.bounds().equals(box)) {
                plane = new Plane(box, hue);
            }
            var brushes = plane;
            canvas.withClip(shape, clip -> {
                clip.fillRect(box, brushes.saturation());
                clip.fillRect(box, brushes.value());
            });
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float rx = box.x() + c.owner.saturation() * box.width();
            float ry = box.y() + (1f - c.owner.brightness()) * box.height();
            canvas.strokeCircle(rx, ry, 6.5f, 2f, Brush.solid(Color.argb8(0xcc000000)));
            canvas.strokeCircle(rx, ry, 5f, 1.5f, Brush.solid(Color.WHITE));
            c.ring(canvas, box, 6f, null);
        }
    }
}
