package org.glavo.oruto.theme.material3.tests;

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
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentSizing;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies proportional/auto sizing, intrinsic accuracy, selection stability, and tight clipping in Material 3.
@NotNullByDefault
final class M3SegmentedButtonLayoutTest {
    private static final List<SegmentOption<Integer>> ASYMMETRIC = List.of(
            SegmentOption.of(0, "Oruto 默认"),
            SegmentOption.of(1, "Adobe Spectrum 2"),
            SegmentOption.of(2, "Material 3"),
            SegmentOption.of(3, "Fluent 2"));

    /// Verifies intrinsic width matches unconstrained measure, selection never shifts dividers,
    /// and narrow containers clip safely.
    @Test
    void intrinsicsSelectionStabilityAndTightClip() {
        var control = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(false);
        try (var h = HeadlessTestPlatform.create(new Size(900f, 80f), 1f, Color.WHITE)) {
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
            h.mount(probe, Material3Theme.light().environment());
            float maxInline = control.skin().intrinsic(control, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
            float maxBlock = control.skin().intrinsic(control, IntrinsicKind.MAX_BLOCK, Float.POSITIVE_INFINITY);
            var measured = Objects.requireNonNull(control.layoutGeometry()).logicalBounds();
            assertEquals(preMeasure[0], measured.width(), 0.5f);
            assertEquals(maxInline, measured.width(), 0.5f);
            assertEquals(maxBlock, measured.height(), 0.5f);
        }

        var blockControl = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(false);
        try (var h = HeadlessTestPlatform.create(new Size(900f, 80f), 1f, Color.WHITE)) {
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
            h.mount(probe, Material3Theme.light().environment());
            assertEquals(preBlock[0], Objects.requireNonNull(blockControl.layoutGeometry()).logicalBounds().height(), 0.5f);
        }

        var fit = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(true)
                .sizing(SegmentSizing.AUTO);
        try (var h = HeadlessTestPlatform.create(new Size(496f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(496f).child(fit), Material3Theme.light().environment());
            var before = fit.subParts();
            assertEquals(4, before.size());
            assertTrue(before.get(1).localBounds().width() > before.get(3).localBounds().width());
            // Selection checkmark must never cause divider jitter.
            h.click(before.get(1).localBounds().centerX(), before.get(1).localBounds().centerY());
            h.commit();
            var after = fit.subParts();
            for (int i = 0; i < 4; i++) {
                assertEquals(before.get(i).localBounds().x(), after.get(i).localBounds().x(), 0.01f);
                assertEquals(before.get(i).localBounds().width(), after.get(i).localBounds().width(), 0.01f);
            }
        }

        var tight = SegmentedControlWidget.of(ASYMMETRIC, 1).size(ControlSize.S).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(180f, 60f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(180f).child(tight), Material3Theme.dark().environment());
            assertNotNull(h.runtime().lastScene());
        }
    }
}
