package cloud.oruto.widgets;

import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.control.ControlBehavior;
import cloud.oruto.core.control.Control;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.HitTestPolicy;
import cloud.oruto.core.semantics.SemanticRole;
import org.jetbrains.annotations.NotNullByDefault;

/// Noninteractive progress surface driven by the host frame clock.
@NotNullByDefault
abstract class Indicator<C extends Indicator<C>> extends SpectrumControl<C> implements FrameTicker {
    /// Progress indicators have no default input actions.
    @NotNullByDefault
    private static final class Passive<C extends Control<?, ?>> implements ControlBehavior<C> {}

    /// Whether the visual cycles instead of showing a fraction.
    final boolean cycles;
    /// Normalized animation time.
    private float phase;

    /// Installs a presentation without activation semantics.
    @SuppressWarnings("this-escape")
    Indicator(ControlSkin<C> skin, boolean cycles) {
        super(new Passive<>(), skin);
        this.cycles = cycles;
        focusable(false);
        touchSlopEnabled(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Registers only indefinite indicators for animation.
    @Override protected void onMount() {
        super.onMount();
        if (cycles) runtime().addTicker(mountScope(), this);
    }

    /// Published progress role.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.PROGRESS_BAR;
    }

    /// Stops when disabled, detached, or reduced motion is active.
    @Override public boolean isActive() {
        return cycles && isMounted() && !isEffectivelyDisabled()
                && !environment().get(Environment.REDUCED_MOTION)
                && theme().motion() != cloud.oruto.widgets.theme.ThemeMotion.REDUCED;
    }

    /// Current cycle progress for replacement skins.
    public final float phase() {
        return phase;
    }

    /// Completes one cycle per second.
    @Override public void tick(long time) {
        phase = Math.floorMod(time, 1_000_000_000L) / 1_000_000_000f;
        runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }
}
