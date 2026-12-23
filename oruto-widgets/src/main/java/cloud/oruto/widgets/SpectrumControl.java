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

    /// Supplies the built-in appearance used without an override.
    protected SpectrumControl(ControlBehavior<C> behavior, ControlSkin<C> fallback) {
        super(behavior, fallback);
    }

    /// A signal-backed theme changes layout and paint without replacing the node.
    @Override
    protected void onMount() {
        super.onMount();
        watchLayout(() -> current = Theme.from(environment()));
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

    /// Draws keyboard focus outside the target with a clear gap.
    final void ring(Canvas canvas, Rect bounds, float radius, @Nullable PartId part) {
        int state = part == null ? pseudoStateMask() : partPseudoStateMask(part);
        if ((state & PseudoState.FOCUS_VISIBLE.mask()) == 0) return;
        var m = current.metrics();
        float offset = m.focusRingOffset() + m.focusRingWidth() / 2;
        var r = bounds.outset(offset, offset);
        canvas.strokeRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(), radius + offset),
                m.focusRingWidth(), Brush.solid(current.palette().focusRing()));
    }
}
