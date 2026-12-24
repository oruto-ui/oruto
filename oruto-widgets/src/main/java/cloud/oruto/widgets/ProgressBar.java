package cloud.oruto.widgets;

import cloud.oruto.base.geometry.*;
import cloud.oruto.base.reactive.*;
import cloud.oruto.core.control.*;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.semantics.*;
import cloud.oruto.scene.*;
import cloud.oruto.widgets.theme.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Determinate or animated inline progress track.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ProgressBar extends Indicator<ProgressBar> {
    /// Application-owned or local fraction.
    private final ReadableFloatSignal source;
    /// Writable only for local progress.
    private final @Nullable FloatSignal local;

    /// Creates a progress track with a fixed ownership policy.
    private ProgressBar(float initial, @Nullable ReadableFloatSignal source, boolean cycles) {
        super(new Skin(), cycles);
        local = source == null ? Signal.ofFloat(validate(initial)) : null;
        this.source = source == null ? Objects.requireNonNull(local) : source;
    }

    /// Rejects values outside the unit interval.
    private static float validate(float value) {
        if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Expected progress in [0, 1]");
        return value;
    }

    /// Creates determinate progress.
    public static ProgressBar of(float value) {
        return new ProgressBar(value, null, false);
    }

    /// Observes external progress without writing to it.
    public static ProgressBar controlled(ReadableFloatSignal source) {
        return new ProgressBar(0, Objects.requireNonNull(source), false);
    }

    /// Creates an indefinitely moving indicator.
    public static ProgressBar indeterminate() {
        return new ProgressBar(0, null, true);
    }

    /// Tracks progress while attached, invalidating only paint and semantics on value changes.
    @Override protected void onMount() {
        super.onMount();
        if (!cycles) {
            float[] last = {validate(source.peek())};
            mountScope().effect(() -> {
                float next = validate(source.get());
                if (next == last[0]) return;
                last[0] = next;
                var phase = runtime().currentPhase();
                if (phase == cloud.oruto.core.CommitPhase.IDLE
                        || phase == cloud.oruto.core.CommitPhase.EVENT_BATCH
                        || phase == cloud.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                    markDirty(cloud.oruto.core.DirtyDomain.PAINT);
                    markDirty(cloud.oruto.core.DirtyDomain.SEMANTICS);
                } else {
                    runtime().scheduleAfterCommit(() -> {
                        if (isMounted()) {
                            markDirty(cloud.oruto.core.DirtyDomain.PAINT);
                            markDirty(cloud.oruto.core.DirtyDomain.SEMANTICS);
                        }
                    });
                }
            });
        }
    }

    /// Changes locally owned determinate progress.
    public void setValue(float value) {
        checkMutation();
        if (local == null || cycles) throw new IllegalStateException("No local progress value");
        local.set(validate(value));
    }

    /// Current fraction, or zero for an indeterminate indicator.
    public float value() {
        return validate(source.peek());
    }

    /// Distinguishes indefinite progress from zero completion.
    public boolean isIndeterminate() {
        return cycles;
    }

    /// Lower endpoint.
    @Override public @Nullable Double semanticValueMin() {
        return cycles ? null : 0d;
    }

    /// Upper endpoint.
    @Override public @Nullable Double semanticValueMax() {
        return cycles ? null : 1d;
    }

    /// Excludes the internal animation phase from accessibility output.
    @Override public @Nullable Double semanticValueNow() {
        return cycles ? null : (double) value();
    }

    /// Compact pill track aligned with the inline axis.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ProgressBar> {
        /// Reserves one standard inline span.
        @Override public LayoutMetrics measure(ProgressBar c, LayoutContext cx, BoxConstraints limits) {
            float h = c.theme().height(ControlSize.M) / 2;
            var size = limits.constrain(c.environment().get(Environment.WRITING_MODE).isVertical()
                    ? new Size(h, 160) : new Size(160, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints a moving segment or an exact fraction clipped to the rounded track.
        @Override public void paint(ProgressBar c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = c.theme();
            var p = theme.palette();
            boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
            float h = Math.min(6, vertical ? box.width() : box.height());
            float span = vertical ? box.height() : box.width();
            float offset = c.cycles ? (float) (span * .33 * (1 - Math.cos(2 * Math.PI * c.phase()))) : 0;
            float end = span * (c.cycles ? .34f : c.value());
            float x = box.centerX() - h / 2;
            float y = box.centerY() - h / 2;
            var track = vertical ? RoundedRect.of(x, box.y(), h, span, h / 2)
                    : RoundedRect.of(box.x(), y, span, h, h / 2);
            canvas.fillRoundedRect(track, Brush.solid(p.surfaceActive()));
            if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                canvas.strokeRoundedRect(track, 1f, Brush.solid(p.border()));
            }
            if (end > 0) {
                var fill = vertical ? RoundedRect.of(x, box.y() + offset, h, end, h / 2)
                        : RoundedRect.of(box.x() + offset, y, end, h, h / 2);
                var fillBrush = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
                canvas.withClip(track, clip -> clip.fillRoundedRect(fill, fillBrush));
            }
        }
    }
}
