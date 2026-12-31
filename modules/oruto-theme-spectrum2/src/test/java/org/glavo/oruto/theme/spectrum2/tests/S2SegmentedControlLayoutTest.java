package org.glavo.oruto.theme.spectrum2.tests;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentSizing;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies proportional/auto sizing, intrinsic accuracy, and tight-box clipping in Spectrum 2.
@NotNullByDefault
final class S2SegmentedControlLayoutTest {
    private static final List<SegmentOption<Integer>> ASYMMETRIC = List.of(
            SegmentOption.of(0, "Oruto 默认"),
            SegmentOption.of(1, "Adobe Spectrum 2"),
            SegmentOption.of(2, "Material 3"),
            SegmentOption.of(3, "Fluent 2"));

    /// Verifies intrinsic width matches unconstrained measure, proportional layout widens longer labels,
    /// and narrow containers render without throwing.
    @Test
    void intrinsicsProportionalAllocationAndTightClip() {
        var control = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(false);
        try (var h = HeadlessTestPlatform.create(new Size(800f, 80f), 1f, Color.WHITE)) {
            var preMeasure = new float[1];
            var probe = new ContainerWidget() {
                @Override
                public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
                    var child = children().getFirst();
                    preMeasure[0] = cx.intrinsic(child, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
                    cx.layout(child, constraints.loosen(), cx.parentUsesBaseline());
                    cx.place(child, 0, 0);
                    return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
                }

                @Override
                public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
                    return cx.intrinsic(children().getFirst());
                }
            };
            probe.children(control);
            h.mount(probe, Spectrum2Theme.light().environment());
            float maxInline = control.skin().intrinsic(control, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
            float maxBlock = control.skin().intrinsic(control, IntrinsicKind.MAX_BLOCK, Float.POSITIVE_INFINITY);
            var measured = Objects.requireNonNull(control.layoutGeometry()).logicalBounds();
            assertEquals(preMeasure[0], measured.width(), 0.5f);
            assertEquals(maxInline, measured.width(), 0.5f);
            assertEquals(maxBlock, measured.height(), 0.5f);
        }

        // Probe MAX_BLOCK independently before measure() (LayoutEngine allows one kind per pass per node).
        var blockControl = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(false);
        try (var h = HeadlessTestPlatform.create(new Size(800f, 80f), 1f, Color.WHITE)) {
            var preBlock = new float[1];
            var probe = new ContainerWidget() {
                @Override
                public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
                    var child = children().getFirst();
                    preBlock[0] = cx.intrinsic(child, IntrinsicKind.MAX_BLOCK, Float.POSITIVE_INFINITY);
                    cx.layout(child, constraints.loosen(), cx.parentUsesBaseline());
                    cx.place(child, 0, 0);
                    return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
                }

                @Override
                public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
                    return cx.intrinsic(children().getFirst());
                }
            };
            probe.children(blockControl);
            h.mount(probe, Spectrum2Theme.light().environment());
            assertEquals(preBlock[0], Objects.requireNonNull(blockControl.layoutGeometry()).logicalBounds().height(), 0.5f);
        }

        var fit = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(true)
                .sizing(SegmentSizing.AUTO);
        try (var h = HeadlessTestPlatform.create(new Size(496f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(496f).child(fit), Spectrum2Theme.light().environment());
            var parts = fit.subParts();
            assertEquals(4, parts.size());
            assertTrue(parts.get(1).localBounds().width() > parts.get(3).localBounds().width());
            for (int i = 1; i < parts.size(); i++) {
                assertEquals(parts.get(i - 1).localBounds().maxX(), parts.get(i).localBounds().x(), 0.25f);
            }
        }

        var tight = SegmentedControlWidget.of(ASYMMETRIC, 1).size(ControlSize.S).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(180f, 60f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(180f).child(tight), Spectrum2Theme.dark().environment());
            assertNotNull(h.runtime().lastScene());
        }
    }
}
