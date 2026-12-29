package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded pointer-origin Material Design 3 ripple with automatic reduced-motion fallback and zero idle wakeups.
@NotNullByDefault
public final class M3Ripple implements FrameTicker {
    /// Expansion duration in nanoseconds (225 ms).
    private static final long EXPAND_NANOS = 225_000_000L;
    /// Release fade-out duration in nanoseconds (150 ms).
    private static final long FADE_NANOS = 150_000_000L;

    /// Owning mounted widget (cleared on scope disposal).
    private @Nullable Widget owner;
    /// Mount scope currently holding the ticker registration.
    private @Nullable EffectScope registeredScope;
    /// Pointer-down X coordinate relative to the control's local bounds.
    private float originX;
    /// Pointer-down Y coordinate relative to the control's local bounds.
    private float originY;
    /// Normalized radial expansion progress in `[0, 1]`.
    private float progress;
    /// Release fade multiplier in `[0, 1]`.
    private float fadeAlpha;
    /// Whether the pointer is currently pressed down.
    private boolean pressed;
    /// Whether reduced-motion mode suppressed radial expansion on the current press.
    private boolean reduced;
    /// Whether the ticker still needs frames.
    private boolean active;
    /// Last sampled frame timestamp in nanoseconds, or `Long.MIN_VALUE` before the first tick.
    private long lastTimeNanos = Long.MIN_VALUE;

    /// Creates an idle ripple state instance.
    public M3Ripple() {}

    /// Starts a ripple originating at `(localX, localY)` in the owner's local coordinates.
    public void trigger(Widget widget, float localX, float localY) {
        owner = widget;
        originX = localX;
        originY = localY;
        pressed = true;
        reduced = widget.environment().get(Environment.REDUCED_MOTION);
        if (reduced || !widget.isMounted()) {
            progress = 1f;
            fadeAlpha = 1f;
            active = false;
            lastTimeNanos = Long.MIN_VALUE;
            if (widget.isMounted()) {
                widget.markDirty(DirtyDomain.PAINT);
            }
            return;
        }
        progress = 0f;
        fadeAlpha = 1f;
        active = true;
        lastTimeNanos = Long.MIN_VALUE;
        ensureRegistered(widget);
        widget.runtime().notifyTickerActive();
        widget.markDirty(DirtyDomain.PAINT);
    }

    /// Begins fading out the active ripple once the pointer releases.
    public void release() {
        pressed = false;
        if (reduced) {
            fadeAlpha = 0f;
            active = false;
            if (owner != null && owner.isMounted()) {
                owner.markDirty(DirtyDomain.PAINT);
            }
            return;
        }
        if (active && owner != null && owner.isMounted()) {
            owner.runtime().notifyTickerActive();
            owner.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Immediately clears all active ripple state and stops ticking.
    public void cancel() {
        pressed = false;
        progress = 0f;
        fadeAlpha = 0f;
        active = false;
        lastTimeNanos = Long.MIN_VALUE;
        if (owner != null && owner.isMounted()) {
            owner.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Whether the ripple currently requests animation frames.
    @Override
    public boolean isActive() {
        return active && owner != null && owner.isMounted();
    }

    /// Whether the ripple currently has visible ink to paint.
    public boolean isVisible() {
        return (reduced && pressed) || (active && fadeAlpha > 0f);
    }

    /// Advances radial expansion and post-release fade-out from presentation timestamps.
    @Override
    public void tick(long frameTimeNanos) {
        if (!active || owner == null || !owner.isMounted()) {
            active = false;
            return;
        }
        long dt = lastTimeNanos == Long.MIN_VALUE ? 16_666_667L : Math.max(0L, frameTimeNanos - lastTimeNanos);
        lastTimeNanos = frameTimeNanos;
        if (progress < 1f) {
            progress = Math.min(1f, progress + (float) dt / EXPAND_NANOS);
        }
        if (!pressed && (progress >= 0.35f || fadeAlpha < 1f)) {
            fadeAlpha = Math.max(0f, fadeAlpha - (float) dt / FADE_NANOS);
        }
        if (!pressed && fadeAlpha <= 0f) {
            active = false;
            progress = 0f;
            lastTimeNanos = Long.MIN_VALUE;
        }
        // FrameTicker runs during REACTIVE_PROPAGATION; defer paint invalidation until after commit.
        Widget current = owner;
        var guard = current.mountGuard();
        current.runtime().scheduleAfterCommit(() -> {
            if (guard.isAlive()) {
                current.markDirty(DirtyDomain.PAINT);
            }
        });
    }

    /// Paints the bounded radial splash (or calm flat state layer under reduced motion) clipped to `clipShape`.
    public void paint(Canvas canvas, Rect box, RoundedRect clipShape, Color contentColor) {
        if (box.isEmpty()) return;
        if (reduced) {
            if (pressed) {
                canvas.fillRoundedRect(clipShape, Brush.solid(
                        M3StateLayer.overlayColor(contentColor, M3StateLayer.PRESS_ALPHA)));
            }
            return;
        }
        if (!active || fadeAlpha <= 0f) return;
        float cx = box.x() + originX;
        float cy = box.y() + originY;
        float dx = Math.max(Math.abs(cx - box.x()), Math.abs(box.maxX() - cx));
        float dy = Math.max(Math.abs(cy - box.y()), Math.abs(box.maxY() - cy));
        float maxRadius = (float) Math.hypot(dx, dy);
        // Cubic ease-out expansion curve matching MD3 touch splash feel.
        float inv = 1f - progress;
        float eased = 1f - inv * inv * inv;
        float radius = maxRadius * eased;
        float alpha = M3StateLayer.PRESS_ALPHA * fadeAlpha;
        if (radius <= 0f || alpha <= 0f) return;
        var brush = Brush.solid(M3StateLayer.overlayColor(contentColor, alpha));
        canvas.withClip(clipShape, clip -> clip.fillCircle(cx, cy, radius, brush));
    }

    /// Registers this ticker once per widget mount scope so it detaches automatically on unmount.
    private void ensureRegistered(Widget widget) {
        var scope = widget.mountScope();
        if (scope == registeredScope && !scope.isDisposed()) {
            return;
        }
        registeredScope = scope;
        scope.onDispose(() -> {
            active = false;
            pressed = false;
            fadeAlpha = 0f;
            if (registeredScope == scope) {
                registeredScope = null;
                owner = null;
            }
        });
        widget.runtime().addTicker(scope, this);
    }
}
