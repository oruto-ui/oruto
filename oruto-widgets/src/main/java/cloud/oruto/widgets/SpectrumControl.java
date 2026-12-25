package cloud.oruto.widgets;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.core.control.*;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.widgets.theme.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A themed control whose behavior and mount survive appearance and skin changes.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract class SpectrumControl<C extends SpectrumControl<C>> extends Control<C, ControlBehavior<C>> {
    /// Last resolved registry, retained across palette changes.
    private @Nullable SkinRegistry registry;
    /// The current presentation created for this control.
    private @Nullable ControlSkin<C> registered;
    /// Resolved once per binding change.
    private Theme current = Themes.light();
    /// Last theme observed by the layout-domain effect for order-independent comparison.
    private Theme layoutTheme = Themes.light();

    /// Supplies the built-in appearance used without an override.
    protected SpectrumControl(ControlBehavior<C> behavior, ControlSkin<C> fallback) {
        super(behavior, fallback);
    }

    /// A signal-backed theme updates layout only when metrics, density, or skins change.
    @Override
    protected void onMount() {
        super.onMount();
        current = Theme.from(environment());
        layoutTheme = current;
        watchLayoutChange(() -> {
            var next = Theme.from(environment());
            boolean changed = next.density() != layoutTheme.density()
                    || !next.metrics().equals(layoutTheme.metrics())
                    || next.skins() != layoutTheme.skins();
            if (changed) {
                layoutTheme = next;
                current = next;
            }
            return changed;
        });
        watchPaintChange(() -> {
            var next = Theme.from(environment());
            if (next == current) return false;
            current = next;
            return true;
        });
    }

    /// Current palette and dimensions.
    public final Theme theme() { return current; }

    /// Instantiates the skin once per registration change.
    @Override
    @SuppressWarnings("unchecked")
    protected final ControlSkin<C> resolveSkin(ControlSkin<C> fallback) {
        if (registry != current.skins()) {
            registered = current.skins().create((C) this, fallback);
            registry = current.skins();
        }
        return Objects.requireNonNull(registered);
    }

    /// Checks whether this control or any ancestor is disabled for visual and animation state.
    final boolean isEffectivelyDisabled() {
        for (cloud.oruto.core.component.@Nullable Widget w = this; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Draws keyboard focus ring without overflowing clipped origins.
    final void ring(Canvas canvas, Rect bounds, float radius, @Nullable PartId part) {
        int state = part == null ? pseudoStateMask() : partPseudoStateMask(part);
        if ((state & PseudoState.FOCUS_VISIBLE.mask()) == 0) return;
        var m = current.metrics();
        float offset = m.focusRingOffset() + m.focusRingWidth() / 2;
        var r = bounds.outset(offset, offset);
        if (r.x() < 0 || r.y() < 0) r = bounds.inset(m.focusRingWidth() / 2, m.focusRingWidth() / 2);
        canvas.strokeRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(),
                Math.max(0, radius + (r.width() > bounds.width() ? offset : -m.focusRingWidth() / 2))),
                m.focusRingWidth(), Brush.solid(current.palette().focusRing()));
    }
}
