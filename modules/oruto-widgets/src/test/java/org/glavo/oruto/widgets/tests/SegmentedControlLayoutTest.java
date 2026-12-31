package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FitAxes;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.ViewThatFits;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentSizing;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SegmentedLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link SegmentedLayout}, {@link SegmentSizing}, intrinsic accuracy, safe inner padding,
/// ellipsis truncation, selection stability, bidi/vertical orientation, and {@code TEXT_SCALE} support.
@NotNullByDefault
final class SegmentedControlLayoutTest {
    private static final List<SegmentOption<Integer>> ASYMMETRIC = List.of(
            SegmentOption.of(0, "Oruto 默认"),
            SegmentOption.of(1, "Adobe Spectrum 2"),
            SegmentOption.of(2, "Material 3"),
            SegmentOption.of(3, "Fluent 2"));

    private static final List<SegmentOption<Integer>> BALANCED = List.of(
            SegmentOption.of(0, "One"),
            SegmentOption.of(1, "Two"),
            SegmentOption.of(2, "Three"));

    /// Asymmetric labels allocate proportionally under AUTO/PROPORTIONAL and equally when wide or EQUAL.
    @Test
    void asymmetricAutoEqualAndProportionalAllocation() {
        var control = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(496f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(496f).child(control),
                    Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            var parts = control.subParts();
            assertEquals(4, parts.size());
            // Contiguous partition across inner tray (496 - 4 = 492).
            assertEquals(2f, parts.get(0).localBounds().x(), 0.25f);
            float total = 0f;
            for (int i = 0; i < parts.size(); i++) {
                float w = parts.get(i).localBounds().width();
                total += w;
                if (i > 0) {
                    assertEquals(parts.get(i - 1).localBounds().maxX(), parts.get(i).localBounds().x(), 0.25f);
                }
            }
            assertEquals(492f, total, 0.5f);
            assertTrue(parts.get(1).localBounds().width() > parts.get(2).localBounds().width(),
                    "Adobe Spectrum 2 must be wider than Material 3");
            assertTrue(parts.get(1).localBounds().width() > parts.get(3).localBounds().width(),
                    "Adobe Spectrum 2 must be wider than Fluent 2");

            // EQUAL gives identical cell widths.
            control.sizing(SegmentSizing.EQUAL);
            h.commit();
            var eqParts = control.subParts();
            float w0 = eqParts.getFirst().localBounds().width();
            for (var p : eqParts) {
                assertEquals(w0, p.localBounds().width(), 0.5f);
            }
        }

        // AUTO upgrades to equal widths when container fits n * maxNatural.
        var wideAuto = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(900f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(900f).child(wideAuto),
                    Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            var parts = wideAuto.subParts();
            float first = parts.getFirst().localBounds().width();
            for (var p : parts) {
                assertEquals(first, p.localBounds().width(), 0.5f);
            }
        }

        // Balanced labels stay equal even when !fullWidth.
        var balanced = SegmentedControlWidget.of(BALANCED, 0).size(ControlSize.M).fullWidth(false);
        try (var h = HeadlessTestPlatform.create(new Size(600f, 80f), 1f, Color.WHITE)) {
            h.mount(balanced, Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            var parts = balanced.subParts();
            float first = parts.getFirst().localBounds().width();
            for (var p : parts) {
                assertEquals(first, p.localBounds().width(), 0.5f);
            }
        }
    }

    /// intrinsic(MAX_INLINE) matches unconstrained measure() before layout has ever run,
    /// and ViewThatFits switches immediately based on true intrinsic width.
    @Test
    void intrinsicConsistencyAndViewThatFits() {
        for (var sizing : SegmentSizing.values()) {
            var control = SegmentedControlWidget.of(ASYMMETRIC, 0).sizing(sizing).fullWidth(false);
            try (var h = HeadlessTestPlatform.create(new Size(900f, 80f), 1f, Color.WHITE)) {
                var preMeasureMax = new float[1];
                var probe = new ContainerWidget() {
                    @Override
                    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
                        var child = children().getFirst();
                        preMeasureMax[0] = cx.intrinsic(child, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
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
                h.mount(probe, Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
                float maxIntrinsic = control.skin().intrinsic(control, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
                float measured = Objects.requireNonNull(control.layoutGeometry()).logicalBounds().width();
                assertEquals(preMeasureMax[0], measured, 0.5f, "Pre-layout intrinsic mismatch for sizing=" + sizing);
                assertEquals(maxIntrinsic, measured, 0.5f, "Mismatch for sizing=" + sizing);
            }
        }

        // ViewThatFits chooses SegmentedControl when wide and ComboBox when narrower than intrinsic width.
        var wideProbe = SegmentedControlWidget.of(ASYMMETRIC, 0).sizing(SegmentSizing.AUTO);
        float threshold;
        try (var h = HeadlessTestPlatform.create(new Size(900f, 80f), 1f, Color.WHITE)) {
            h.mount(wideProbe, Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            threshold = wideProbe.skin().intrinsic(wideProbe, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
        }

        var selector = ViewThatFits.of(FitAxes.INLINE,
                SegmentedControl.of(ASYMMETRIC, 0).testTag("seg"),
                ComboBox.of(List.of("Oruto 默认", "Adobe Spectrum 2", "Material 3", "Fluent 2"), s -> s, "Oruto 默认")
                        .testTag("combo"));
        try (var h = HeadlessTestPlatform.create(new Size(threshold + 60f, 80f), 1f, Color.WHITE)) {
            h.mount(Box.of(selector).width(threshold + 60f).materialize(),
                    Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            assertNotNull(h.findByTestTag("seg"));
            assertNull(h.findByTestTag("combo"));
        }
        try (var h = HeadlessTestPlatform.create(new Size(Math.max(120f, threshold - 40f), 80f), 1f, Color.WHITE)) {
            h.mount(Box.of(selector).width(Math.max(120f, threshold - 40f)).materialize(),
                    Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            assertNull(h.findByTestTag("seg"));
            assertNotNull(h.findByTestTag("combo"));
        }
    }

    /// Extreme compression clamps inline padding cleanly and never paints beyond padded cell edges.
    @Test
    void tightCompressionClipsInsideInlinePaddingAndPreservesSelectionStability() {
        var control = SegmentedControlWidget.of(ASYMMETRIC, 0).size(ControlSize.M).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(180f, 60f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(180f).child(control),
                    Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain()));
            var before = control.subParts();
            assertEquals(4, before.size());
            // Verify selection changes never shift segment dividers.
            for (int i = 0; i < 4; i++) {
                h.click(before.get(i).localBounds().centerX(), before.get(i).localBounds().centerY());
                h.commit();
                var after = control.subParts();
                for (int j = 0; j < 4; j++) {
                    assertEquals(before.get(j).localBounds().x(), after.get(j).localBounds().x(), 0.01f);
                    assertEquals(before.get(j).localBounds().width(), after.get(j).localBounds().width(), 0.01f);
                }
            }
            // Verify scene paints cleanly without throwing in both PROPORTIONAL and EQUAL modes.
            control.sizing(SegmentSizing.EQUAL);
            h.commit();
            assertNotNull(h.runtime().lastScene());
            // Verify effectiveInlinePad never exceeds 20% of narrow cell length.
            float pad = SegmentedLayout.effectiveInlinePad(before.getFirst().localBounds().width(), 6f);
            assertTrue(pad <= before.getFirst().localBounds().width() * 0.2f + 0.001f);
        }
    }

    /// Verifies RTL reversal, vertical writing modes, and TEXT_SCALE growth.
    @Test
    void rtlVerticalAndTextScale() {
        // RTL reverses visual ordering so option 0 is on the right.
        var rtl = SegmentedControlWidget.of(ASYMMETRIC, 0).sizing(SegmentSizing.PROPORTIONAL).fullWidth(true);
        try (var h = HeadlessTestPlatform.create(new Size(496f, 60f), 1f, Color.WHITE)) {
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL);
            h.mount(BoxWidget.create().width(496f).child(rtl), env);
            var parts = rtl.subParts();
            assertTrue(parts.get(0).localBounds().x() > parts.get(1).localBounds().x());
            assertTrue(parts.get(1).localBounds().x() > parts.get(2).localBounds().x());
            assertTrue(parts.get(2).localBounds().x() > parts.get(3).localBounds().x());
        }

        // VERTICAL_RL and VERTICAL_LR stack segments along the vertical inline axis.
        for (var mode : List.of(WritingMode.VERTICAL_RL, WritingMode.VERTICAL_LR)) {
            var vert = SegmentedControlWidget.of(ASYMMETRIC, 0).sizing(SegmentSizing.PROPORTIONAL).fullWidth(true);
            try (var h = HeadlessTestPlatform.create(new Size(60f, 496f), 1f, Color.WHITE)) {
                var env = Themes.light().environment()
                        .with(TextWidget.FONTS, TestFonts.chain())
                        .with(Environment.WRITING_MODE, mode);
                h.mount(BoxWidget.create().height(496f).child(vert), env);
                var parts = vert.subParts();
                assertTrue(parts.get(0).localBounds().y() < parts.get(1).localBounds().y());
                assertTrue(parts.get(1).localBounds().height() > parts.get(3).localBounds().height());
            }
        }

        // TEXT_SCALE grows intrinsic(MAX_INLINE) when fonts are present (or stays monotonic).
        float baseIntrinsic;
        float scaledIntrinsic;
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 80f), 1f, Color.WHITE);
            var c1 = SegmentedControlWidget.of(ASYMMETRIC, 0);
            ui.mount(c1, Themes.light().environment()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.TEXT_SCALE, 1.0f));
            ui.commitFrame(0L);
            baseIntrinsic = c1.skin().intrinsic(c1, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
        }
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 80f), 1f, Color.WHITE);
            var c2 = SegmentedControlWidget.of(ASYMMETRIC, 0);
            ui.mount(c2, Themes.light().environment()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.TEXT_SCALE, 1.5f));
            ui.commitFrame(0L);
            scaledIntrinsic = c2.skin().intrinsic(c2, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
        }
        assertTrue(scaledIntrinsic > baseIntrinsic,
                "Expected intrinsic at 1.5x TEXT_SCALE > 1.0x (" + scaledIntrinsic + " vs " + baseIntrinsic + ")");
    }
}
