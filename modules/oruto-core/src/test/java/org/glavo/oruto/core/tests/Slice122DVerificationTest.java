package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusHandle;
import org.glavo.oruto.core.focus.FocusNeighbors;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Targeted regression tests for Slice 122D: incremental {@code ListDeltaSource} consumption,
/// {@code FocusManager} group cursor neighbor/virtual-host handling, and {@code SurfacePresenter.of} forwarding.
@NotNullByDefault
final class Slice122DVerificationTest {
    /// Sample keyed item.
    private record Entry(String id, String label, float height) {}

    /// Verifies that tail appends and in-place replaces on {@link VirtualListWidget#of} reuse
    /// untouched row widgets and retain measured heights without rebuilding existing slots.
    @Test
    void virtualListIncrementalDeltaReusesUntouchedRowsAndHeights() {
        var model = new ListDataModel<>(List.of(
                new Entry("a", "Alpha", 48f),
                new Entry("b", "Beta", 60f),
                new Entry("c", "Gamma", 52f)
        ), Entry::id);
        var builtCount = new AtomicInteger();
        var list = VirtualListWidget.of(model, Entry::id, (item, _) -> {
            builtCount.incrementAndGet();
            var row = BoxWidget.create().width(200f).height(item.peek().height());
            item.map(Entry::height); // Observe signal read for dynamic height updates.
            return row;
        }, 40f);

        try (var ui = window(BoxWidget.create().width(200f).height(400f).child(list), new Size(400f, 400f))) {
            ui.commitFrame(1);

            assertEquals(3, builtCount.get());
            var rowA = list.realizedItem(0);
            var rowB = list.realizedItem(1);
            double heightBefore = list.contentExtent();
            assertEquals(160.0, heightBefore, 0.5);

            // Tail append: existing rows A, B, C must NOT be recreated and heights must stay intact.
            model.append(new Entry("d", "Delta", 70f));
            ui.commitFrame(2);
            assertEquals(4, builtCount.get());
            assertSame(rowA, list.realizedItem(0));
            assertSame(rowB, list.realizedItem(1));
            assertEquals(230.0, list.contentExtent(), 0.5);

            // In-place replace of row B: A must keep its exact widget instance, total count stays 4.
            model.set(1, new Entry("b", "Beta-2", 60f));
            ui.commitFrame(3);
            assertEquals(4, builtCount.get());
            assertSame(rowA, list.realizedItem(0));
            assertSame(rowB, list.realizedItem(1));
            assertEquals(230.0, list.contentExtent(), 0.5);
        }
    }

    /// Verifies that device navigation group cursors honor explicit {@link FocusNeighbors} links.
    @Test
    void groupCursorHonorsFocusNeighbors() {
        var group = NavigationGroupId.of("pad1");
        var left = Button.of("Left").fixedSize(80f, 32f);
        var middle = Button.of("Middle").fixedSize(80f, 32f);
        var right = Button.of("Right").fixedSize(80f, 32f);
        var rightHandle = FocusHandle.create();
        right.focusHandle(rightHandle);
        left.navigationGroup(group).focusNeighbors(FocusNeighbors.empty().right(rightHandle));
        middle.navigationGroup(group);
        right.navigationGroup(group);

        var root = FlexWidget.create(FlexDirection.INLINE).gap(12f).children(left, middle, right);
        try (var ui = window(root, new Size(400f, 100f))) {
            ui.commitFrame(1);
            var fm = ui.focusManager();
            assertTrue(fm.requestGroupFocus(group, new FocusTarget(left), FocusOrigin.GAMEPAD));
            assertTrue(fm.moveGroupFocusDirection(group, FocusDirection.RIGHT, FocusOrigin.GAMEPAD));
            var current = fm.groupTarget(group);
            assertNotNull(current);
            assertSame(right, current.widget());
        }
    }

    /// Verifies {@link SurfacePresenter#of(SceneSurfacePresenter)} forwards multi-rect
    /// {@link DamageRegion} and {@code presentationId} intact without collapsing to a bounding rect.
    @Test
    void surfacePresenterAdapterForwardsMultiRectDamageAndPresentationId() {
        var capturedId = new AtomicLong(-1L);
        var capturedDamage = new AtomicReference<@Nullable DamageRegion>();
        SceneSurfacePresenter backend = new SceneSurfacePresenter() {
            @Override
            public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                   @Nullable DamageRegion damage) {
                capturedDamage.set(damage);
                return true;
            }

            @Override
            public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                   @Nullable DamageRegion damage, long presentationId) {
                capturedId.set(presentationId);
                capturedDamage.set(damage);
                return true;
            }
        };
        var adapted = SurfacePresenter.of(backend);
        try (var ui = window(BoxWidget.create().width(100f).height(100f), new Size(200f, 200f))) {
            ui.commitFrame(1);
            var scene = ui.lastScene();
            assertNotNull(scene);

            var r1 = new Rect(0f, 0f, 10f, 10f);
            var r2 = new Rect(80f, 80f, 10f, 10f);
            var multi = DamageRegion.of(List.of(r1, r2));
            var surface = new WindowHostSessionTest.Host();
            assertTrue(adapted.present(surface, scene, null, multi, 4242L));

            assertEquals(4242L, capturedId.get());
            var received = capturedDamage.get();
            assertNotNull(received);
            assertEquals(2, received.rects().size());
            assertEquals(r1, received.rects().get(0));
            assertEquals(r2, received.rects().get(1));
        }
    }

    /// Creates a mounted headless runtime configured with the given viewport size.
    private static UIRuntime window(Widget root, Size viewport) {
        var ui = new UIRuntime();
        ui.configureViewport(viewport, 1f, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }
}
