package org.glavo.oruto.core.layout;

import org.jetbrains.annotations.NotNullByDefault;

/// A single final measurement, optionally preceded by one bottom-up intrinsic probe.
@SuppressWarnings("exports")
@NotNullByDefault
public interface LayoutParticipant {
    /// Measures and places direct children within the supplied physical constraints.
    LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints);

    /// Aggregates precomputed child contributions without trial layout.
    float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent);

    /// Whether a fixed-size box can change its exported alignment point.
    boolean exportsDynamicBaseline();

    /// Whether this box isolates scrolling content from its parent.
    boolean isViewportClipBoundary();
}
