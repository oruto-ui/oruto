package org.glavo.oruto.core.layout;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Access only to the results of this probe's bottom-up traversal.
@NotNullByDefault
public final class IntrinsicContext {
    /// Current engine.
    private final LayoutEngine engine;
    /// Node receiving precomputed child contributions.
    private final Widget owner;
    /// Requested logical quantity.
    private final IntrinsicKind kind;
    /// Available space on the other axis.
    private final float cross;

    /// Bound to a single intrinsic evaluation.
    IntrinsicContext(LayoutEngine engine, Widget owner, IntrinsicKind kind, float cross) {
        this.engine = engine;
        this.owner = owner;
        this.kind = kind;
        this.cross = cross;
    }

    /// Local writing axes.
    public WritingMode writingMode() {
        return owner.environment().get(Environment.WRITING_MODE);
    }

    /// Current device mapping.
    public float scaleFactor() {
        return engine.scaleFactor();
    }

    /// Local logical query.
    public IntrinsicKind kind() {
        return kind;
    }

    /// Constraint on the perpendicular axis.
    public float crossExtent() {
        return cross;
    }

    /// Returns a precomputed contribution without descending again.
    public float intrinsic(Widget child) {
        return engine.contribution(this, owner, child);
    }

    /// Queries a child's intrinsic extent for this context's kind at a specific perpendicular {@code crossExtent}.
    public float intrinsic(Widget child, float crossExtent) {
        return engine.contribution(this, owner, child, crossExtent);
    }

    /// Trial layout is forbidden during any intrinsic query.
    public LayoutMetrics layout(Widget child, BoxConstraints constraints, boolean parentUsesBaseline) {
        throw new IllegalStateException("Cannot run layout inside an intrinsic query");
    }

    /// Preferred extent on the opposite axis for a requested finite line-breaking query.
    public float lineExtent(Widget child) { return engine.lineExtent(this, owner, child); }
}
