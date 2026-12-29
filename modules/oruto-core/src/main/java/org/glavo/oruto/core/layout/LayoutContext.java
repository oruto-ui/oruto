package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Lexical access to a participant's direct children during final measurement.
@NotNullByDefault
public final class LayoutContext {
    /// Current layout pass.
    private final LayoutEngine engine;
    /// Sole owner of the child list.
    private final Widget owner;
    /// Whether a baseline is consumed above this box.
    private final boolean baseline;

    /// True when the most recent query needs extrinsic fallback.
    private boolean fallback;

    /// Created only by a live engine.
    LayoutContext(LayoutEngine engine, Widget owner, boolean baseline) {
        this.engine = engine;
        this.owner = owner;
        this.baseline = baseline;
    }

    /// Logical axes at this node.
    public WritingMode writingMode() {
        return owner.environment().get(Environment.WRITING_MODE);
    }

    /// Device pixels per logical unit.
    public float scaleFactor() {
        return engine.scaleFactor();
    }

    /// Whether an exported alignment point affects the parent.
    public boolean parentUsesBaseline() {
        return baseline;
    }

    /// Measures a direct child at most once, including cache hits.
    public LayoutMetrics layout(Widget child, BoxConstraints constraints, boolean parentUsesBaseline) {
        engine.check(this, owner, child);
        return engine.measure(child, constraints, parentUsesBaseline, false);
    }

    /// Measures without requesting a baseline.
    public LayoutMetrics layout(Widget child, BoxConstraints constraints) {
        return layout(child, constraints, false);
    }

    /// Reads a child's final measurement for this pass.
    public LayoutMetrics metrics(Widget child) {
        engine.check(this, owner, child);
        return engine.measured(child).metrics;
    }

    /// Sets the child's unsnapped offset relative to this box.
    public void place(Widget child, float x, float y) {
        engine.check(this, owner, child);
        if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("Nonfinite placement");
        var state = engine.measured(child);
        state.x = x;
        state.y = y;
    }

    /// Probes natural size before assigning the child's final constraints.
    public float intrinsic(Widget child, IntrinsicKind kind, float crossExtent) {
        engine.check(this, owner, child);
        int before = engine.intrinsicFallbackCount();
        float result = engine.probe(child, kind, crossExtent);
        fallback = before != engine.intrinsicFallbackCount();
        return result;
    }

    /// Whether to use ordinary extrinsic constraints instead of a preferred size.
    public boolean lastIntrinsicFallback() {
        return fallback;
    }

    /// Requests a separate frame to continue a budgeted viewport realization.
    public void requestNextLayout() {
        engine.defer(this, owner);
    }

    /// Probes both preferred dimensions without final layout. Returns zero on budget exhaustion.
    public Size preferredSize(Widget child) {
        engine.check(this, owner, child);
        int before = engine.intrinsicFallbackCount();
        var size = engine.preferred(child);
        fallback = before != engine.intrinsicFallbackCount();
        return size;
    }
}
