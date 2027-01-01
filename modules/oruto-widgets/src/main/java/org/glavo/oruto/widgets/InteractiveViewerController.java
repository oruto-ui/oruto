package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Programmatic controller owning reactive zoom scale and pan translation for {@link InteractiveViewer}.
///
/// Uses zero-idle {@link SpringDriver} instances for animated transitions and stops ticking immediately at rest.
@NotNullByDefault
public final class InteractiveViewerController {
    /// Crisp damped spring used for animated zoom, reset, and fit transitions.
    private static final SpringSpec ZOOM_SPRING = new SpringSpec(360f, 36f, 1f, 0.001f);
    /// Slightly looser spring for inertial pan settling.
    private static final SpringSpec PAN_SPRING = new SpringSpec(320f, 34f, 1f, 0.25f);

    /// Reactive zoom factor relative to top-left origin.
    private final FloatSignal scaleSignal = Signal.ofFloat(1f);
    /// Reactive horizontal translation in logical viewport dp.
    private final FloatSignal txSignal = Signal.ofFloat(0f);
    /// Reactive vertical translation in logical viewport dp.
    private final FloatSignal tySignal = Signal.ofFloat(0f);
    /// Zero-idle spring drivers for scale and translation axes.
    private final SpringDriver scaleDriver = new SpringDriver(DirtyDomain.PAINT);
    private final SpringDriver txDriver = new SpringDriver(DirtyDomain.PAINT);
    private final SpringDriver tyDriver = new SpringDriver(DirtyDomain.PAINT);

    /// Allowed zoom range.
    private float minScale = 0.5f;
    private float maxScale = 4.0f;
    /// Optional overscroll allowance beyond exact viewport bounds.
    private Insets boundaryMargin = Insets.ZERO;
    /// Latest viewport and content dimensions reported by the attached viewer.
    private float viewportWidth;
    private float viewportHeight;
    private float contentWidth;
    private float contentHeight;
    /// Currently attached viewer widget, if mounted.
    private @Nullable Widget owner;

    /// Creates a controller initialized at identity (`scale = 1.0`, `tx = 0`, `ty = 0`).
    public InteractiveViewerController() {
        scaleDriver.onStep(() -> scaleSignal.set(scaleDriver.value()));
        txDriver.onStep(() -> txSignal.set(txDriver.value()));
        tyDriver.onStep(() -> tySignal.set(tyDriver.value()));
    }

    /// Reactive zoom scale signal.
    public ReadableFloatSignal scale() {
        return scaleSignal;
    }

    /// Reactive horizontal translation signal in logical dp.
    public ReadableFloatSignal translationX() {
        return txSignal;
    }

    /// Reactive vertical translation signal in logical dp.
    public ReadableFloatSignal translationY() {
        return tySignal;
    }

    /// Returns the current zoom scale without subscribing.
    public float peekScale() {
        return scaleSignal.peek();
    }

    /// Returns the current horizontal translation without subscribing.
    public float peekTranslationX() {
        return txSignal.peek();
    }

    /// Returns the current vertical translation without subscribing.
    public float peekTranslationY() {
        return tySignal.peek();
    }

    /// Minimum allowed zoom scale.
    public float minScale() {
        return minScale;
    }

    /// Maximum allowed zoom scale.
    public float maxScale() {
        return maxScale;
    }

    /// Updates allowed zoom range and clamps current state if needed.
    public void setScaleBounds(float min, float max) {
        if (!(min > 0f && Float.isFinite(min)) || !(max >= min && Float.isFinite(max))) {
            throw new IllegalArgumentException("Invalid scale bounds: [" + min + ", " + max + "]");
        }
        minScale = min;
        maxScale = max;
        float clamped = Math.clamp(peekScale(), minScale, maxScale);
        if (clamped != peekScale()) {
            zoomTo(clamped, viewportWidth * 0.5f, viewportHeight * 0.5f, false);
        }
    }

    /// Updates the allowed boundary margin around content edges.
    public void setBoundaryMargin(Insets margin) {
        boundaryMargin = Objects.requireNonNull(margin, "margin");
        applyImmediate(peekScale(), clampX(peekTranslationX(), peekScale()), clampY(peekTranslationY(), peekScale()));
    }

    /// Attaches this controller to a mounted viewer widget.
    void attach(Widget widget) {
        owner = widget;
        scaleDriver.snap(peekScale());
        txDriver.snap(peekTranslationX());
        tyDriver.snap(peekTranslationY());
    }

    /// Detaches this controller and stops any active animation tickers.
    void detach(Widget widget) {
        if (owner == widget) {
            scaleDriver.detach();
            txDriver.detach();
            tyDriver.detach();
            owner = null;
        }
    }

    /// Updates measured viewport and content sizes and re-clamps current translation safely post-commit.
    void updateGeometry(float vw, float vh, float cw, float ch) {
        viewportWidth = vw;
        viewportHeight = vh;
        contentWidth = cw;
        contentHeight = ch;
        if (!isAnimating()) {
            float s = peekScale();
            float cx = clampX(peekTranslationX(), s);
            float cy = clampY(peekTranslationY(), s);
            if (cx != peekTranslationX() || cy != peekTranslationY()) {
                Widget w = owner;
                if (w != null && w.isMounted()) {
                    var guard = w.mountGuard();
                    w.runtime().scheduleAfterCommit(() -> {
                        if (!guard.isAlive() || isAnimating()) return;
                        float cur = peekScale();
                        float clampedX = clampX(peekTranslationX(), cur);
                        float clampedY = clampY(peekTranslationY(), cur);
                        if (clampedX != peekTranslationX()) txSignal.set(clampedX);
                        if (clampedY != peekTranslationY()) tySignal.set(clampedY);
                    });
                } else {
                    txSignal.set(cx);
                    tySignal.set(cy);
                }
            }
        }
    }

    /// Reports whether any spring animation ticker is currently running.
    public boolean isAnimating() {
        return scaleDriver.isRunning() || txDriver.isRunning() || tyDriver.isRunning();
    }

    /// Stops all active motion immediately keeping current values.
    void stopAnimations() {
        scaleDriver.stop();
        txDriver.stop();
        tyDriver.stop();
    }

    /// Zooms to {@code targetScale} while keeping the content point under {@code (focalX, focalY)} stationary.
    public void zoomTo(float targetScale, float focalX, float focalY, boolean animated) {
        float oldScale = peekScale();
        float nextScale = Math.clamp(targetScale, minScale, maxScale);
        float oldTx = peekTranslationX();
        float oldTy = peekTranslationY();
        float ratio = oldScale > 0f ? nextScale / oldScale : 1f;
        float rawTx = focalX - (focalX - oldTx) * ratio;
        float rawTy = focalY - (focalY - oldTy) * ratio;
        float nextTx = clampX(rawTx, nextScale);
        float nextTy = clampY(rawTy, nextScale);
        applyTarget(nextScale, nextTx, nextTy, animated, ZOOM_SPRING);
    }

    /// Translates the viewport content by {@code (dx, dy)} logical dp, clamped within content bounds.
    public void panBy(float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) return;
        stopAnimations();
        float s = peekScale();
        float nextTx = clampX(peekTranslationX() + dx, s);
        float nextTy = clampY(peekTranslationY() + dy, s);
        txSignal.set(nextTx);
        tySignal.set(nextTy);
        txDriver.snap(nextTx);
        tyDriver.snap(nextTy);
    }

    /// Launches inertial pan decay from gesture release velocity, clamped within bounds.
    void fling(float velocityX, float velocityY) {
        float s = peekScale();
        float projectedX = clampX(peekTranslationX() + velocityX * 0.18f, s);
        float projectedY = clampY(peekTranslationY() + velocityY * 0.18f, s);
        Widget w = owner;
        if (w == null || !w.isMounted() || !w.animationsEnabled()) {
            applyImmediate(s, projectedX, projectedY);
            return;
        }
        txDriver.animateTo(w, projectedX, velocityX, PAN_SPRING);
        tyDriver.animateTo(w, projectedY, velocityY, PAN_SPRING);
    }

    /// Scales and centers the content to fit completely inside the viewport.
    public void fitContent(boolean animated) {
        if (viewportWidth <= 0f || viewportHeight <= 0f || contentWidth <= 0f || contentHeight <= 0f) {
            reset(animated);
            return;
        }
        float fit = Math.clamp(Math.min(viewportWidth / contentWidth, viewportHeight / contentHeight), minScale, maxScale);
        float tx = clampX((viewportWidth - contentWidth * fit) * 0.5f, fit);
        float ty = clampY((viewportHeight - contentHeight * fit) * 0.5f, fit);
        applyTarget(fit, tx, ty, animated, ZOOM_SPRING);
    }

    /// Resets scale to {@code 1.0} (clamped to {@code [minScale, maxScale]}) and translation to {@code (0, 0)}.
    public void reset(boolean animated) {
        float s = Math.clamp(1f, minScale, maxScale);
        applyTarget(s, clampX(0f, s), clampY(0f, s), animated, ZOOM_SPRING);
    }

    /// Clamps horizontal translation for {@code scale} respecting {@link #boundaryMargin}.
    float clampX(float tx, float scale) {
        if (viewportWidth <= 0f || contentWidth <= 0f) return tx;
        float scaledW = contentWidth * scale;
        float minTx = Math.min(0f, viewportWidth - scaledW) - boundaryMargin.right();
        float maxTx = boundaryMargin.left();
        return Math.clamp(tx, minTx, Math.max(minTx, maxTx));
    }

    /// Clamps vertical translation for {@code scale} respecting {@link #boundaryMargin}.
    float clampY(float ty, float scale) {
        if (viewportHeight <= 0f || contentHeight <= 0f) return ty;
        float scaledH = contentHeight * scale;
        float minTy = Math.min(0f, viewportHeight - scaledH) - boundaryMargin.bottom();
        float maxTy = boundaryMargin.top();
        return Math.clamp(ty, minTy, Math.max(minTy, maxTy));
    }

    private void applyTarget(float nextScale, float nextTx, float nextTy, boolean animated, SpringSpec spec) {
        Widget w = owner;
        if (!animated || w == null || !w.isMounted() || !w.animationsEnabled()) {
            applyImmediate(nextScale, nextTx, nextTy);
            return;
        }
        scaleDriver.animateTo(w, nextScale, spec);
        txDriver.animateTo(w, nextTx, spec);
        tyDriver.animateTo(w, nextTy, spec);
        scaleSignal.set(scaleDriver.value());
        txSignal.set(txDriver.value());
        tySignal.set(tyDriver.value());
    }

    private void applyImmediate(float nextScale, float nextTx, float nextTy) {
        scaleDriver.snap(nextScale);
        txDriver.snap(nextTx);
        tyDriver.snap(nextTy);
        scaleSignal.set(nextScale);
        txSignal.set(nextTx);
        tySignal.set(nextTy);
    }
}
