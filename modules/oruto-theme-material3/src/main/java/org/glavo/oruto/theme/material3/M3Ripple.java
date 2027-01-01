package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.RadialGradient;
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
    /// Ink color latched when the current press began so fade-out keeps a consistent tint.
    private @Nullable Color latchedInk;
    /// Last sampled frame timestamp in nanoseconds, or `Long.MIN_VALUE` before the first tick.
    private long lastTimeNanos = Long.MIN_VALUE;

    /// Creates an idle ripple state instance.
    public M3Ripple() {}

    /// Pointer driving this splash.
    private int pointerId;

    /// Observes the primary contact in owner-local coordinates.
    public void handlePointer(Widget widget, RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        switch (event.action()) {
            case DOWN -> {
                if (event.button() <= 1) {
                    pointerId = event.pointerId();
                    trigger(widget, cx.localX(), cx.localY());
                }
            }
            case UP -> { if (event.pointerId() == pointerId) release(); }
            case CANCEL -> { if (event.pointerId() == pointerId) cancel(); }
            case LEAVE -> {
                if (event.pointerId() == pointerId && widget.runtime().inputDispatcher().capturedTarget(pointerId) == null) {
                    release();
                }
            }
            default -> {}
        }
    }

    /// Releases all mount references without invalidating a retiring presentation.
    public void detach() {
        if (registeredScope != null) registeredScope.close();
        owner = null;
        active = pressed = false;
        fadeAlpha = 0f;
        latchedInk = null;
        lastTimeNanos = Long.MIN_VALUE;
    }

    /// Starts a ripple originating at `(localX, localY)` in the owner's local coordinates.
    public void trigger(Widget widget, float localX, float localY) {
        if (owner != widget) detach();
        owner = widget;
        originX = localX;
        originY = localY;
        pressed = true;
        latchedInk = null;
        reduced = !widget.animationsEnabled()
                || Material3Tokens.from(widget.environment()).motion() == Material3MotionScheme.REDUCED;
        if (reduced || !widget.isMounted()) {
            progress = 1f;
            fadeAlpha = 1f;
            active = false;
            lastTimeNanos = Long.MIN_VALUE;
            if (widget.isMounted()) {
                ensureRegistered(widget);
                markPaintDirty(widget);
            }
            return;
        }
        progress = 0f;
        fadeAlpha = 1f;
        active = true;
        lastTimeNanos = Long.MIN_VALUE;
        ensureRegistered(widget);
        widget.runtime().notifyTickerActive();
        markPaintDirty(widget);
    }

    /// Begins fading out the active ripple once the pointer releases.
    public void release() {
        if (!pressed) return;
        pressed = false;
        if (reduced) {
            fadeAlpha = 0f;
            active = false;
            if (owner != null && owner.isMounted()) {
                markPaintDirty(owner);
            }
            detach();
            return;
        }
        if (owner != null && owner.isMounted()) {
            if (!active) lastTimeNanos = Long.MIN_VALUE;
            active = true;
            owner.runtime().notifyTickerActive();
            markPaintDirty(owner);
        }
    }

    /// Immediately clears all active ripple state and stops ticking.
    public void cancel() {
        pressed = false;
        progress = 0f;
        fadeAlpha = 0f;
        active = false;
        latchedInk = null;
        lastTimeNanos = Long.MIN_VALUE;
        if (owner != null && owner.isMounted()) {
            markPaintDirty(owner);
        }
        detach();
    }

    /// Whether the ripple currently requests animation frames.
    @Override
    public boolean isActive() {
        return active && owner != null && owner.isMounted() && owner.animationsEnabled();
    }

    /// Whether the ripple currently has visible ink to paint.
    public boolean isVisible() {
        return fadeAlpha > 0f;
    }

    /// Current release fade multiplier in `[0, 1]`.
    public float fadeAlpha() {
        return fadeAlpha;
    }

    /// Whether the pointer driving this ripple is still pressed down.
    public boolean isPressed() {
        return pressed;
    }

    /// Pins the ripple ink color for the remainder of the current press and fade-out.
    public void latchInk(Color ink) {
        latchedInk = ink;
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
        if (Material3Tokens.from(owner.environment()).motion() == Material3MotionScheme.REDUCED) {
            reduced = true;
            progress = 1f;
            fadeAlpha = pressed ? 1f : 0f;
        }
        if (progress < 1f) {
            progress = Math.min(1f, progress + (float) dt / EXPAND_NANOS);
        }
        if (!pressed && (progress >= 0.35f || fadeAlpha < 1f)) {
            fadeAlpha = Math.max(0f, fadeAlpha - (float) dt / FADE_NANOS);
        }
        if (pressed && progress >= 1f) active = false;
        if (!pressed && fadeAlpha <= 0f) {
            active = false;
            progress = 0f;
            latchedInk = null;
            lastTimeNanos = Long.MIN_VALUE;
        }
        // FrameTicker runs during REACTIVE_PROPAGATION; defer paint invalidation until after commit.
        Widget current = owner;
        if (!pressed && !active) detach();
        var guard = current.mountGuard();
        current.runtime().scheduleAfterCommit(() -> {
            if (guard.isAlive()) {
                current.markDirty(DirtyDomain.PAINT);
            }
        });
    }

    /// Paints the bounded radial splash (or calm flat state layer under reduced motion) clipped to `clipShape`.
    public void paint(Canvas canvas, Rect box, RoundedRect clipShape, Color contentColor) {
        paint(canvas, box, clipShape, contentColor, box.x() + originX, box.y() + originY);
    }

    /// Centers selection-control feedback on the moving glyph, even when its label was pressed.
    void paintCentered(Canvas canvas, RoundedRect shape, Color ink) {
        var box = shape.bounds();
        paint(canvas, box, shape, ink, box.centerX(), box.centerY());
    }

    /// Draws the current splash at the resolved physical origin.
    private void paint(Canvas canvas, Rect box, RoundedRect clipShape, Color contentColor, float cx, float cy) {
        Rect clipBounds = clipShape.bounds();
        if (clipBounds.isEmpty()) return;
        Color effectiveInk = latchedInk != null ? latchedInk : contentColor;
        if (reduced) {
            if (pressed) {
                latchedInk = effectiveInk;
                canvas.fillRoundedRect(clipShape, Brush.solid(
                        M3StateLayer.overlayColor(effectiveInk, M3StateLayer.PRESS_ALPHA)));
            }
            return;
        }
        if (fadeAlpha <= 0f) return;
        latchedInk = effectiveInk;
        float dx = Math.max(Math.abs(cx - clipBounds.x()), Math.abs(clipBounds.maxX() - cx));
        float dy = Math.max(Math.abs(cy - clipBounds.y()), Math.abs(clipBounds.maxY() - cy));
        float maxRadius = (float) Math.hypot(dx, dy);
        // Cubic ease-out expansion curve matching MD3 touch splash feel.
        float inv = 1f - progress;
        float eased = 1f - inv * inv * inv;
        float radius = maxRadius * eased;
        float alpha = M3StateLayer.PRESS_ALPHA * fadeAlpha;
        if (radius <= 0f || alpha <= 0f) return;
        var ink = M3StateLayer.overlayColor(effectiveInk, alpha);
        var brush = new RadialGradient(new Point(cx, cy), radius,
                List.of(new ColorStop(0f, ink), new ColorStop(0.75f, ink),
                        new ColorStop(1f, M3StateLayer.overlayColor(effectiveInk, 0f))),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
        canvas.withClip(clipShape, clip -> clip.fillCircle(cx, cy, radius, brush));
    }

    /// Registers this ticker once per widget mount scope so it detaches automatically on unmount.
    private void ensureRegistered(Widget widget) {
        if (registeredScope != null) return;
        var scope = widget.mountScope().childScope();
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

    /// Invalidates paint immediately in interactive phases or defers until after commit.
    private static void markPaintDirty(Widget widget) {
        var phase = widget.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            widget.markDirty(DirtyDomain.PAINT);
        } else {
            var guard = widget.mountGuard();
            widget.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) widget.markDirty(DirtyDomain.PAINT);
            });
        }
    }
}
