package org.glavo.oruto.widgets;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private pointer/keyboard behavior and default Spectrum 2 skin extracted from {@link SplitButtonWidget}.
@NotNullByDefault
final class SplitButtonBarSupport {
    /// Utility holder only.
    private SplitButtonBarSupport() {}

    /// Computes horizontal (RTL-aware) or vertical segment split bounds for {@code bar}.
    static void computeDefaultSplit(SplitButtonWidget.Bar bar, Rect box) {
        if (box.isEmpty()) {
            bar.setPartBounds(Rect.EMPTY, Rect.EMPTY);
            return;
        }
        float h = SkinDrawing.thickness(bar, box);
        float len = SkinDrawing.length(bar, box);
        float menuExtent = Math.min(len * 0.5f, Math.max(24f, Math.round(h * 0.85f)));
        float primaryExtent = Math.max(0f, len - menuExtent);
        Rect primary = SkinDrawing.slot(bar, box, 0f, primaryExtent, h);
        Rect menu = SkinDrawing.slot(bar, box, primaryExtent, menuExtent, h);
        bar.setPartBounds(primary, menu);
    }

    /// Pointer, keyboard, and semantic action handling across primary and menu segments.
    @NotNullByDefault
    static final class BarBehavior implements ControlBehavior<SplitButtonWidget.Bar> {
        /// Active pressed segment, if any.
        private @Nullable PartId armedPart;
        /// Active pointer identifier during capture.
        private int pointerId;

        @Override
        public void pointer(SplitButtonWidget.Bar bar, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) {
                return;
            }
            @Nullable PartId part = cx.targetPartId();
            if (e.action() == PointerAction.DOWN && armedPart == null
                    && (part == SplitButtonWidget.PRIMARY_PART || part == SplitButtonWidget.MENU_PART)) {
                bar.focusManager().requestFocus(new FocusTarget(bar, part), FocusOrigin.POINTER);
                pointerId = e.pointerId();
                armedPart = part;
                bar.runtime().inputDispatcher().setPointerCapture(pointerId, bar, part, PointerCaptureMode.INTERRUPTIBLE);
                bar.setPartPseudoState(part, PseudoState.PRESSED, true);
                if (part == SplitButtonWidget.PRIMARY_PART) bar.syncContentInk();
            } else if (armedPart != null && pointerId == e.pointerId() && e.action() == PointerAction.MOVE) {
                var hits = bar.runtime().lastHitTestSnapshot();
                boolean inside = hits != null && FormControl.isOverTarget(hits, e, bar, armedPart);
                bar.setPartPseudoState(armedPart, PseudoState.PRESSED, inside);
                if (armedPart == SplitButtonWidget.PRIMARY_PART) bar.syncContentInk();
            } else if (armedPart != null && pointerId == e.pointerId()
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                PartId released = armedPart;
                armedPart = null;
                bar.runtime().inputDispatcher().releasePointerCapture(pointerId);
                bar.setPartPseudoState(released, PseudoState.PRESSED, false);
                if (released == SplitButtonWidget.PRIMARY_PART) bar.syncContentInk();
                if (e.action() == PointerAction.UP) {
                    var hits = bar.runtime().lastHitTestSnapshot();
                    if (hits != null && FormControl.isOverTarget(hits, e, bar, released)) {
                        activatePart(bar, released);
                    }
                }
            }
        }

        @Override
        public void key(SplitButtonWidget.Bar bar, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            @Nullable PartId part = cx.targetPartId();
            if (part != SplitButtonWidget.PRIMARY_PART && part != SplitButtonWidget.MENU_PART) return;
            boolean alt = (e.modifiersMask() & KeyEvent.ALT) != 0;
            boolean rtl = !bar.isVerticalWriting()
                    && bar.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = e.physicalKey();
            if ((key == PhysicalKey.ENTER || key == PhysicalKey.SPACE)
                    && (e.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) == 0) {
                activatePart(bar, part);
                cx.preventDefault();
            } else if (alt && key == PhysicalKey.DOWN) {
                bar.owner().openMenu();
                cx.preventDefault();
            } else if (part == SplitButtonWidget.MENU_PART && key == PhysicalKey.DOWN && !alt) {
                bar.owner().openMenu();
                cx.preventDefault();
            } else if (key == (rtl ? PhysicalKey.LEFT : PhysicalKey.RIGHT) && part == SplitButtonWidget.PRIMARY_PART) {
                bar.focusManager().requestFocus(new FocusTarget(bar, SplitButtonWidget.MENU_PART), FocusOrigin.KEYBOARD);
                cx.preventDefault();
            } else if (key == (rtl ? PhysicalKey.RIGHT : PhysicalKey.LEFT) && part == SplitButtonWidget.MENU_PART) {
                bar.focusManager().requestFocus(new FocusTarget(bar, SplitButtonWidget.PRIMARY_PART), FocusOrigin.KEYBOARD);
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(SplitButtonWidget.Bar bar, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || bar.isEffectivelyDisabled()) return false;
            if (part == SplitButtonWidget.PRIMARY_PART) {
                bar.owner().triggerPrimary();
                return true;
            }
            if (part == SplitButtonWidget.MENU_PART) {
                bar.owner().toggleMenu();
                return true;
            }
            return false;
        }

        private static void activatePart(SplitButtonWidget.Bar bar, PartId part) {
            if (part == SplitButtonWidget.PRIMARY_PART) bar.owner().triggerPrimary();
            else if (part == SplitButtonWidget.MENU_PART) bar.owner().toggleMenu();
        }
    }

    /// Default Spectrum 2 split-button skin with pill silhouette, internal hairline divider, and per-part states.
    @NotNullByDefault
    static final class DefaultBarSkin implements SplitButtonWidget.BarSkin {
        /// Cached shaped label from latest measure pass.
        private @Nullable TextLayoutResult caption;

        @Override
        public Color primaryInk(SplitButtonWidget.Bar bar) {
            return SplitButtonWidget.Bar.defaultPrimaryInk(bar);
        }

        @Override
        public LayoutMetrics measure(SplitButtonWidget.Bar bar, LayoutContext cx, BoxConstraints limits) {
            var o = bar.owner();
            float h = bar.theme().height(o.size);
            float pad = bar.theme().padding(o.size);
            float menuW = Math.max(24f, Math.round(h * 0.85f));
            @Nullable var slot = bar.contentSlot();
            float primaryW;
            if (slot != null) {
                caption = null;
                boolean vertical = bar.isVerticalWriting();
                var inner = limits.deflate(vertical ? 4f : pad * 2f + menuW, vertical ? pad * 2f + menuW : 4f);
                var cm = cx.layout(slot, inner);
                primaryW = Math.max(h, (vertical ? cm.height() : cm.width()) + pad * 2f);
                var size = limits.constrain(vertical ? new Size(h, primaryW + menuW) : new Size(primaryW + menuW, h));
                computeDefaultSplit(bar, new Rect(0f, 0f, size.width(), size.height()));
                var pb = bar.primaryBounds();
                cx.place(slot, pb.centerX() - cm.width() * 0.5f, pb.centerY() - cm.height() * 0.5f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            caption = SkinDrawing.label(bar, o.label, o.size, 600);
            float edge = bar.theme().fontSize(o.size) + 2f;
            float contentW = SkinDrawing.span(SkinDrawing.advance(bar, caption, o.label),
                    o.leadingIcon, null, edge, DefaultSkinDrawing.ICON_GAP);
            primaryW = Math.max(h, contentW + pad * 2f);
            var metrics = SkinDrawing.measureBox(bar, limits, primaryW + menuW, h);
            computeDefaultSplit(bar, new Rect(0f, 0f, metrics.width(), metrics.height()));
            return metrics;
        }

        @Override
        public void paint(SplitButtonWidget.Bar bar, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            computeDefaultSplit(bar, box);
            var theme = bar.theme();
            var p = theme.palette();
            var o = bar.owner();
            boolean disabled = bar.isEffectivelyDisabled();
            boolean filled = o.treatment == ControlStyle.FILL || o.isChecked();
            boolean accent = o.isChecked() || o.variant == ControlVariant.ACCENT;
            boolean negative = o.variant == ControlVariant.NEGATIVE && !o.isChecked();
            float radius = SkinDrawing.thickness(bar, box) * 0.5f;
            var outer = SkinDrawing.rounded(box, radius);
            var pb = bar.primaryBounds();
            var mb = bar.menuBounds();

            Color baseBg = disabled ? p.surfaceSubtle()
                    : !filled ? Color.TRANSPARENT
                    : accent ? p.accent()
                    : negative ? p.negative()
                    : p.textPrimary();
            if (baseBg.alpha() > 0f) {
                canvas.fillRoundedRect(outer, Brush.solid(baseBg));
            }
            canvas.withClip(outer, clip -> {
                paintPartOverlay(bar, clip, pb, SplitButtonWidget.PRIMARY_PART, filled, accent, negative);
                paintPartOverlay(bar, clip, mb, SplitButtonWidget.MENU_PART, filled, accent, negative);
            });
            if (o.treatment == ControlStyle.OUTLINE
                    || theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                SkinDrawing.border(canvas, box, radius, 1.5f,
                        disabled ? p.textDisabled() : accent ? p.accent() : negative ? p.negative() : p.borderStrong());
            }

            Color ink = SplitButtonWidget.Bar.defaultPrimaryInk(bar);
            Color divider = disabled ? p.borderSubtle()
                    : filled ? ThemeContrast.withAlpha(ink, 0.28f)
                    : p.borderStrong();
            if (bar.isVerticalWriting()) {
                canvas.fillRect(new Rect(box.x() + 4f, pb.maxY() - 0.5f, box.width() - 8f, 1f), Brush.solid(divider));
            } else {
                float divX = bar.isRtlHorizontal() ? pb.x() - 0.5f : pb.maxX() - 0.5f;
                canvas.fillRect(new Rect(divX, box.y() + 4f, 1f, box.height() - 8f), Brush.solid(divider));
            }

            if (bar.contentSlot() == null) {
                float edge = theme.fontSize(o.size) + 2f;
                SkinDrawing.content(bar, canvas, pb, caption, o.leadingIcon, null,
                        edge, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
            }
            float chevronEdge = Math.max(12f, theme.fontSize(o.size));
            var chevronRect = new Rect(mb.centerX() - chevronEdge * 0.5f, mb.centerY() - chevronEdge * 0.5f,
                    chevronEdge, chevronEdge);
            VectorIcons.paint(canvas, o.isMenuOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    chevronRect, ink, DefaultSkinDrawing.ICON_STROKE);
            DefaultSkinDrawing.focus(bar, canvas, box, pb, radius, SplitButtonWidget.PRIMARY_PART);
            DefaultSkinDrawing.focus(bar, canvas, box, mb, radius, SplitButtonWidget.MENU_PART);
        }

        private static void paintPartOverlay(SplitButtonWidget.Bar bar, Canvas canvas, Rect rect, PartId part,
                                             boolean filled, boolean accent, boolean negative) {
            if (bar.isEffectivelyDisabled() || rect.isEmpty()) return;
            boolean pressed = bar.hasPartPseudoState(part, PseudoState.PRESSED)
                    || (part == SplitButtonWidget.MENU_PART && bar.owner().isMenuOpen());
            boolean hovered = bar.hasPartPseudoState(part, PseudoState.HOVERED);
            if (!pressed && !hovered) return;
            var p = bar.theme().palette();
            Color overlay;
            if (!filled) {
                overlay = pressed ? p.surfaceActive() : p.surfaceHover();
            } else if (accent) {
                overlay = pressed ? p.accentActive() : p.accentHover();
            } else if (negative) {
                overlay = p.negativeHover();
            } else {
                overlay = p.textPrimary().lerpOklab(p.surface(), pressed ? 0.22f : 0.12f);
            }
            canvas.fillRect(rect, Brush.solid(overlay));
        }
    }
}
