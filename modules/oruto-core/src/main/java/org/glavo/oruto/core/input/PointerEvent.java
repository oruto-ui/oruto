package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable surface sample, passed unchanged through every step of a route.
@NotNullByDefault
public final class PointerEvent {
    /// Identity for this pointer stream.
    private final int pointerId;
    /// Device class.
    private final PointerKind kind;
    /// Active stylus end.
    private final StylusTool tool;
    /// Current transition.
    private final PointerAction action;
    /// Logical surface X.
    private final float x;
    /// Logical surface Y.
    private final float y;
    /// Pressure reported by the device.
    private final float pressure;
    /// Horizontal logical scroll delta.
    private final float scrollDeltaX;
    /// Vertical logical scroll delta.
    private final float scrollDeltaY;
    /// Device producing the scroll sample.
    private final ScrollSource scrollSource;
    /// Direct or momentum gesture phase.
    private final ScrollPhase scrollPhase;
    /// Whether the host supplied high-resolution deltas.
    private final boolean preciseScroll;
    /// Whether motion continues by inertia.
    private final boolean momentumScroll;
    /// Multiplicative native zoom step.
    private final float gestureScale;
    /// Clockwise native rotation step in radians.
    private final float gestureRotationRadians;
    /// Changed button, or zero.
    private final int button;
    /// Currently depressed buttons.
    private final int buttonsMask;
    /// Active keyboard modifiers.
    private final int modifiersMask;
    /// Monotonic event timestamp.
    private final long timestampNanos;
    /// Presenting surface lifetime.
    private final long surfaceGeneration;
    /// Version visible to the user at input time.
    private final long presentedCommitVersion;
    /// Speculative compositor scroll, or zero for a committed sample.
    private final long predictedScrollEpoch;
    /// Authoritative scroll revision associated with the presented commit.
    private final long scrollEpoch;

    /// Creates a full device sample in logical coordinates.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        boolean momentumScroll, int button, int buttonsMask, int modifiersMask,
                        long timestampNanos, long surfaceGeneration, long presentedCommitVersion) {
        this(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY, momentumScroll,
                button, buttonsMask, modifiersMask, timestampNanos, surfaceGeneration, presentedCommitVersion, 0);
    }

    /// Creates a sample with the compositor prediction used at input time.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        boolean momentumScroll, int button, int buttonsMask, int modifiersMask,
                        long timestampNanos, long surfaceGeneration, long presentedCommitVersion,
                        long predictedScrollEpoch) {
        this(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY, momentumScroll,
                button, buttonsMask, modifiersMask, timestampNanos, surfaceGeneration, presentedCommitVersion,
                predictedScrollEpoch, 0);
    }

    /// Includes the authoritative scroll revision independently of speculative compositor motion.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        boolean momentumScroll, int button, int buttonsMask, int modifiersMask,
                        long timestampNanos, long surfaceGeneration, long presentedCommitVersion,
                        long predictedScrollEpoch, long scrollEpoch) {
        this(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                ScrollSource.UNKNOWN, ScrollPhase.NONE, false, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch);
    }

    /// Includes native scroll metadata and both presentation revisions.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        ScrollSource scrollSource, ScrollPhase scrollPhase, boolean preciseScroll, boolean momentumScroll,
                        int button, int buttonsMask, int modifiersMask, long timestampNanos, long surfaceGeneration,
                        long presentedCommitVersion, long predictedScrollEpoch, long scrollEpoch) {
        this(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch, 1f, 0f);
    }

    /// Includes a positive magnification factor and finite clockwise rotation.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        ScrollSource scrollSource, ScrollPhase scrollPhase, boolean preciseScroll, boolean momentumScroll,
                        int button, int buttonsMask, int modifiersMask, long timestampNanos, long surfaceGeneration,
                        long presentedCommitVersion, long predictedScrollEpoch, long scrollEpoch,
                        float gestureScale, float gestureRotationRadians) {
        this(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch,
                gestureScale, gestureRotationRadians, 0, 0, 0, 0, 0);
    }

    /// Creates a complete sample with device axes and relative motion.
    public PointerEvent(int pointerId, PointerKind kind, StylusTool tool, PointerAction action,
                        float x, float y, float pressure, float scrollDeltaX, float scrollDeltaY,
                        ScrollSource scrollSource, ScrollPhase scrollPhase, boolean preciseScroll, boolean momentumScroll,
                        int button, int buttonsMask, int modifiersMask, long timestampNanos, long surfaceGeneration,
                        long presentedCommitVersion, long predictedScrollEpoch, long scrollEpoch,
                        float gestureScale, float gestureRotationRadians,
                        float tiltXRadians, float tiltYRadians, float twistRadians,
                               float relativeDeltaX, float relativeDeltaY) {
        float limit = (float) (Math.PI / 2);
        if (!Float.isFinite(pressure) || pressure < 0 || pressure > 1
                || !(Math.abs(tiltXRadians) <= limit) || !(Math.abs(tiltYRadians) <= limit)
                || !Float.isFinite(twistRadians) || !Float.isFinite(relativeDeltaX) || !Float.isFinite(relativeDeltaY)) {
            throw new IllegalArgumentException("Invalid pointer axes");
        }
        this.tiltXRadians = tiltXRadians;
        this.tiltYRadians = tiltYRadians;
        this.twistRadians = twistRadians;
        this.relativeDeltaX = relativeDeltaX;
        this.relativeDeltaY = relativeDeltaY;
        if (!Float.isFinite(gestureScale) || gestureScale <= 0 || !Float.isFinite(gestureRotationRadians)) {
            throw new IllegalArgumentException("Invalid gesture transform");
        }
        this.gestureScale = gestureScale;
        this.gestureRotationRadians = gestureRotationRadians;
        this.scrollSource = Objects.requireNonNull(scrollSource);
        this.scrollPhase = Objects.requireNonNull(scrollPhase);
        this.preciseScroll = preciseScroll;
        if (scrollEpoch < 0) throw new IllegalArgumentException("Negative committed scroll epoch");
        this.scrollEpoch = scrollEpoch;
        if (predictedScrollEpoch < 0) throw new IllegalArgumentException("Negative scroll epoch");
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(pressure)
                || !Float.isFinite(scrollDeltaX) || !Float.isFinite(scrollDeltaY)) {
            throw new IllegalArgumentException("Nonfinite pointer sample");
        }
        this.pointerId = pointerId;
        this.kind = Objects.requireNonNull(kind);
        this.tool = Objects.requireNonNull(tool);
        this.action = Objects.requireNonNull(action);
        this.x = x;
        this.y = y;
        this.pressure = pressure;
        this.scrollDeltaX = scrollDeltaX;
        this.scrollDeltaY = scrollDeltaY;
        this.momentumScroll = momentumScroll;
        this.button = button;
        this.buttonsMask = buttonsMask;
        this.modifiersMask = modifiersMask;
        this.timestampNanos = timestampNanos;
        this.surfaceGeneration = surfaceGeneration;
        this.presentedCommitVersion = presentedCommitVersion;
        this.predictedScrollEpoch = predictedScrollEpoch;
    }

    /// Creates a primary-pointer sample without scroll or modifiers.
    public PointerEvent(int pointerId, PointerKind kind, PointerAction action, float x, float y,
                        long timestampNanos, long surfaceGeneration, long presentedCommitVersion) {
        this(pointerId, kind, kind == PointerKind.PEN ? StylusTool.TIP : StylusTool.NONE,
                action, x, y, action == PointerAction.DOWN ? 1 : 0, 0, 0, false,
                action == PointerAction.DOWN || action == PointerAction.UP ? 1 : 0,
                action == PointerAction.DOWN ? 1 : 0, 0, timestampNanos, surfaceGeneration, presentedCommitVersion);
    }

    /// Identity for this pointer stream.
    public int pointerId() {
        return pointerId;
    }

    /// Device class.
    public PointerKind kind() {
        return kind;
    }

    /// Active stylus end.
    public StylusTool tool() {
        return tool;
    }

    /// Current transition.
    public PointerAction action() {
        return action;
    }

    /// Logical surface X.
    public float x() {
        return x;
    }

    /// Logical surface Y.
    public float y() {
        return y;
    }

    /// Pressure reported by the device.
    public float pressure() {
        return pressure;
    }

    /// Horizontal logical scroll delta.
    public float scrollDeltaX() {
        return scrollDeltaX;
    }

    /// Vertical logical scroll delta.
    public float scrollDeltaY() {
        return scrollDeltaY;
    }

    /// Native scroll device classification.
    public ScrollSource scrollSource() { return scrollSource; }

    /// Native phase, including zero-delta completion samples.
    public ScrollPhase scrollPhase() { return scrollPhase; }

    /// Whether the host reported high-resolution deltas.
    public boolean preciseScroll() { return preciseScroll; }

    /// Whether motion continues by inertia.
    public boolean momentumScroll() { return momentumScroll; }

    /// Changed button, or zero.
    public int button() {
        return button;
    }

    /// Currently depressed buttons.
    public int buttonsMask() {
        return buttonsMask;
    }

    /// Active keyboard modifiers.
    public int modifiersMask() {
        return modifiersMask;
    }

    /// Monotonic event timestamp.
    public long timestampNanos() {
        return timestampNanos;
    }

    /// Presenting surface lifetime.
    public long surfaceGeneration() {
        return surfaceGeneration;
    }

    /// Version visible to the user at input time.
    public long presentedCommitVersion() {
        return presentedCommitVersion;
    }

    /// Zero denotes committed geometry. Nonzero epochs identify speculative scroll predictions.
    public long predictedScrollEpoch() {
        return predictedScrollEpoch;
    }

    /// Scroll revision of the committed hit geometry, or zero if unavailable.
    public long scrollEpoch() {
        return scrollEpoch;
    }

    /// Multiplicative magnification about this sample's position, one for no zoom.
    public float gestureScale() { return gestureScale; }

    /// Clockwise incremental rotation in screen space.
    public float gestureRotationRadians() { return gestureRotationRadians; }

    /// Copies this sample with a new incremental transform.
    public PointerEvent withGestureValues(float gestureScale, float gestureRotationRadians) {
        return new PointerEvent(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch,
                gestureScale, gestureRotationRadians,
                tiltXRadians, tiltYRadians, twistRadians, relativeDeltaX, relativeDeltaY);
    }

    /// Copies this sample with new native scroll metadata.
    public PointerEvent withScrollMetadata(ScrollSource source, ScrollPhase phase, boolean precise, boolean momentum) {
        return new PointerEvent(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                source, phase, precise, momentum, button, buttonsMask, modifiersMask, timestampNanos,
                surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch,
                gestureScale, gestureRotationRadians,
                tiltXRadians, tiltYRadians, twistRadians, relativeDeltaX, relativeDeltaY);
    }

    /// Copies this sample with the given prediction, retaining all device and presentation fields.
    public PointerEvent withPredictedScrollEpoch(long epoch) {
        return new PointerEvent(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask, timestampNanos,
                surfaceGeneration, presentedCommitVersion, epoch, scrollEpoch, gestureScale, gestureRotationRadians,
                tiltXRadians, tiltYRadians, twistRadians, relativeDeltaX, relativeDeltaY);
    }

    /// Explicitly copies this sample for a deferred consumer.
    public PointerEvent snapshot() {
        return withPredictedScrollEpoch(predictedScrollEpoch);
    }

    /// Horizontal tilt in radians.
    private final float tiltXRadians;
    /// Horizontal tilt in radians.
    public float tiltXRadians() { return tiltXRadians; }

    /// Vertical tilt in radians.
    private final float tiltYRadians;
    /// Vertical tilt in radians.
    public float tiltYRadians() { return tiltYRadians; }

    /// Barrel rotation in radians.
    private final float twistRadians;
    /// Barrel rotation in radians.
    public float twistRadians() { return twistRadians; }

    /// Relative horizontal motion in logical pixels.
    private final float relativeDeltaX;
    /// Relative horizontal motion in logical pixels.
    public float relativeDeltaX() { return relativeDeltaX; }

    /// Relative vertical motion in logical pixels.
    private final float relativeDeltaY;
    /// Relative vertical motion in logical pixels.
    public float relativeDeltaY() { return relativeDeltaY; }

    /// Replaces stylus measurements.
    public PointerEvent withStylusAxes(StylusTool tool, float pressure, float tiltX, float tiltY, float twist) {
        return new PointerEvent(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch,
                gestureScale, gestureRotationRadians, tiltX, tiltY, twist, relativeDeltaX, relativeDeltaY);
    }
    /// Replaces relative motion.
    public PointerEvent withRelativeDelta(float dx, float dy) {
        return new PointerEvent(pointerId, kind, tool, action, x, y, pressure, scrollDeltaX, scrollDeltaY,
                scrollSource, scrollPhase, preciseScroll, momentumScroll, button, buttonsMask, modifiersMask,
                timestampNanos, surfaceGeneration, presentedCommitVersion, predictedScrollEpoch, scrollEpoch,
                gestureScale, gestureRotationRadians, tiltXRadians, tiltYRadians, twistRadians, dx, dy);
    }
}
