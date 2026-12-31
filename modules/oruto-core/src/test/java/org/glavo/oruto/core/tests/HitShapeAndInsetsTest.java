package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies immutable {@link HitShape} precision, device-agnostic {@code hitInsets},
/// 3-tier precedence, clip/modal boundaries, and compositor transform inversion.
@NotNullByDefault
final class HitShapeAndInsetsTest {
    /// Unit geometry tests for RoundedRect, Circle, Annulus (with 2π wrap), and concave Polygon.
    @Test void hitShapeGeometryPrimitives() {
        var rounded = HitShape.roundedRect(20f);
        assertFalse(rounded.contains(1f, 1f, 100f, 100f), "Corner pixel outside radius must miss");
        assertTrue(rounded.contains(50f, 50f, 100f, 100f));
        assertTrue(rounded.contains(20f, 20f, 100f, 100f));

        var capsule = HitShape.capsule();
        assertFalse(capsule.contains(2f, 2f, 100f, 40f));
        assertTrue(capsule.contains(20f, 20f, 100f, 40f));

        var circle = HitShape.inscribedCircle();
        assertFalse(circle.contains(5f, 5f, 100f, 100f));
        assertTrue(circle.contains(50f, 50f, 100f, 100f));

        // Sector crossing the 0 / 2π seam: start = 1.75π, sweep = 0.5π (covers angle 0).
        var arc = HitShape.annulus(50f, 50f, 20f, 45f,
                (float) (Math.PI * 1.75), (float) (Math.PI * 0.5));
        assertFalse(arc.contains(50f, 50f, 100f, 100f), "Hollow center must miss");
        assertTrue(arc.contains(85f, 50f, 100f, 100f), "Angle 0 inside wrapped sector must hit");
        assertFalse(arc.contains(15f, 50f, 100f, 100f), "Angle π outside sector must miss");
        assertFalse(arc.contains(99f, 50f, 100f, 100f), "Radius beyond outerRadius must miss");

        // Concave L-shape polygon.
        var lShape = HitShape.polygon(
                new float[]{0f, 60f, 60f, 20f, 20f, 0f},
                new float[]{0f, 0f, 20f, 20f, 60f, 60f});
        assertTrue(lShape.contains(10f, 40f, 60f, 60f));
        assertTrue(lShape.contains(45f, 10f, 60f, 60f));
        assertFalse(lShape.contains(45f, 45f, 60f, 60f), "Concave cutout must miss");
    }

    /// Rounded/circle hitShape passes corner clicks through to lower siblings in HitTestSnapshot.
    @Test void hitShapePassesCornerClicksThroughToLowerSibling() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
        var behind = BoxWidget.create().fixedSize(100f, 100f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var circle = BoxWidget.create().fixedSize(100f, 100f)
                .hitTestPolicy(HitTestPolicy.OPAQUE)
                .hitShape(HitShape.inscribedCircle());
        ui.mount(StackWidget.create().children(behind, circle));
        ui.commitFrame(1L);
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(hits);

        assertSame(circle, hits.hitTest(50f, 50f, PointerKind.MOUSE).widget());
        assertSame(behind, hits.hitTest(5f, 5f, PointerKind.MOUSE).widget(),
                "Corner outside circle must fall through to behind sibling");
    }

    /// hitInsets expands mouse, pen, and touch hits while yielding to a sibling's Tier-0 direct hit.
    @Test void hitInsetsPrecedenceAcrossPointerKinds() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
        var left = BoxWidget.create().fixedSize(40f, 40f)
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var right = BoxWidget.create().fixedSize(40f, 40f)
                .hitTestPolicy(HitTestPolicy.OPAQUE)
                .hitInsets(Insets.all(12f));
        // right sits immediately adjacent at x=[40,80), painted above left; its hitInsets covers x=[28,40).
        ui.mount(FlexWidget.create(FlexDirection.INLINE).gap(0f).children(left, right));
        ui.commitFrame(1L);
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(hits);

        // x=35 is inside right's hitInsets (Tier 1) BUT directly inside left's bounds (Tier 0) -> left wins!
        assertSame(left, hits.hitTest(35f, 20f, PointerKind.MOUSE).widget(),
                "Direct Tier-0 hit must beat higher-z sibling's Tier-1 hitInsets");
        assertSame(left, hits.hitTest(35f, 20f, PointerKind.PEN).widget());
        assertSame(left, hits.hitTest(35f, 20f, PointerKind.TOUCH).widget());

        // Below right at (60, 48): outside direct bounds, inside hitInsets -> hits right for mouse, pen, and touch.
        assertSame(right, hits.hitTest(60f, 48f, PointerKind.MOUSE).widget());
        assertSame(right, hits.hitTest(60f, 48f, PointerKind.PEN).widget());
        assertSame(right, hits.hitTest(60f, 48f, PointerKind.TOUCH).widget());
    }

    /// Scrolled-out widgets must not catch clicks outside their scroll clip via hitInsets,
    /// and MODAL_BARRIER entries never expand beyond their direct bounds.
    @Test void hitInsetsRespectsClipBoundsAndModalBarrier() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
        var scrolledOut = BoxWidget.create().fixedSize(80f, 40f)
                .hitTestPolicy(HitTestPolicy.OPAQUE)
                .hitInsets(Insets.all(20f));
        var filler = BoxWidget.create().fixedSize(80f, 120f);
        var scroll = ScrollViewWidget.of(ColumnWidget.create().children(filler, scrolledOut))
                .fixedSize(100f, 60f);
        var barrier = BoxWidget.create().fixedSize(40f, 40f)
                .hitTestPolicy(HitTestPolicy.MODAL_BARRIER)
                .hitInsets(Insets.all(20f));
        ui.mount(StackWidget.create().children(scroll, barrier));
        ui.commitFrame(1L);
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(hits);

        assertNull(hits.hitTest(50f, 105f, PointerKind.MOUSE),
                "Scrolled-out widget must not catch clicks via hitInsets outside clip");
        assertSame(scroll, hits.hitTest(55f, 20f, PointerKind.MOUSE).widget(),
                "MODAL_BARRIER must never expand via hitInsets");
        assertSame(barrier, hits.hitTest(20f, 20f, PointerKind.MOUSE).widget());
    }

    /// HitShape evaluates in inverted compositor transform space under rotation.
    @Test void hitShapeWorksUnderCompositorRotation() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
        var bar = new org.glavo.oruto.core.component.Widget() {
            @Override public org.glavo.oruto.core.layout.LayoutMetrics measure(
                    org.glavo.oruto.core.layout.LayoutContext cx,
                    org.glavo.oruto.core.layout.BoxConstraints limits) {
                return org.glavo.oruto.core.layout.LayoutMetrics.of(120f, 30f);
            }
            @Override protected CompositionBinding compositionBinding(
                    org.glavo.oruto.base.geometry.Rect bounds, long nowNanos) {
                var track = MotionTransformTrack.rotation(
                        1001L, new ScalarMotion.Constant((float) (Math.PI / 2.0)),
                        bounds.width() * 0.5f, bounds.height() * 0.5f);
                return new CompositionBinding(track, null);
            }
        };
        bar.hitTestPolicy(HitTestPolicy.OPAQUE).hitShape(HitShape.capsule());
        ui.mount(StackWidget.create().children(bar));
        ui.commitFrame(1_000_000L);
        var scene = ui.lastScene();
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(scene);
        assertNotNull(hits);
        var pose = EvaluatedPose.sample(scene, 1_000_000L);

        // Bar lies at [0,120]x[0,30], center=(60,15); rotated 90° around center it spans [45,75]x[-45,75].
        assertSame(bar, hits.hitTest(60f, 65f, PointerKind.MOUSE, pose).widget(),
                "Rotated capsule tip must hit in inverted local space");
        assertNull(hits.hitTest(110f, 15f, PointerKind.MOUSE, pose),
                "Unrotated horizontal tip must miss after 90° rotation");
    }
}
