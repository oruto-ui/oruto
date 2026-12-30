package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the final-measure permission and the independent intrinsic cache.
@NotNullByDefault
final class IntrinsicTest {
    /// A custom parent that consumes one intrinsic basis.
    @NotNullByDefault
    private static final class Host extends ContainerWidget {
        /// Last probe answer.
        private float answer;
        /// Attempts a prohibited duplicate final evaluation.
        private boolean duplicate;

        /// Reads one memo twice before the single final measurement.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            answer = cx.intrinsic(child, IntrinsicKind.MAX_INLINE, limits.maxHeight());
            if (!cx.lastIntrinsicFallback()) {
                assertEquals(answer, cx.intrinsic(child, IntrinsicKind.MAX_INLINE, limits.maxHeight()));
            }
            var result = cx.layout(child, limits);
            if (duplicate) cx.layout(child, limits);
            cx.place(child, 0, 0);
            return result;
        }
    }

    /// Reports a single bottom-up value and verifies the probe cannot start final layout.
    @NotNullByDefault
    private static final class Aggregate extends ContainerWidget {
        /// Total uncached evaluations.
        private int probes;

        /// Reads a contribution without re-entering its subtree.
        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float cross) {
            probes++;
            var child = children().getFirst();
            assertThrows(IllegalStateException.class, () -> cx.layout(child, BoxConstraints.unbounded(), false));
            return cx.intrinsic(child) + 1;
        }
    }

    /// A cached query does not consume work until content or the cross constraint changes.
    @Test
    void intrinsicMemo() {
        try (var ui = new UIRuntime()) {
            var host = new Host();
            var probe = new Aggregate();
            var leaf = BoxWidget.create().size(10, 10);
            ui.mount(host.children(probe.children(leaf)));
            ui.configureViewport(new Size(100, 40), 1, Color.BLACK);
            ui.commitFrame(1);
            assertEquals(11, host.answer);
            assertEquals(1, probe.probes);
            assertEquals(1, probe.measureCount());
            assertEquals(2, ui.layoutEngine().intrinsicSteps());
            host.markDirty(DirtyDomain.LAYOUT);
            ui.commitFrame(2);
            assertEquals(0, ui.layoutEngine().intrinsicSteps());
            assertEquals(0, probe.measureCount());
            leaf.width(14);
            ui.commitFrame(3);
            assertEquals(15, host.answer);
            assertEquals(2, probe.probes);
            ui.configureViewport(new Size(100, 50), 1, Color.BLACK);
            ui.commitFrame(4);
            assertEquals(3, probe.probes);
        }
    }

    /// No partial aggregation escapes a depleted traversal.
    @Test
    void deepBudget() {
        try (var ui = new UIRuntime()) {
            var host = new Host();
            Widget node = BoxWidget.create();
            for (int i = 0; i < 100; i++) node = new Aggregate().children(node);
            ui.mount(host.children(node));
            ui.layoutEngine().setMaxIntrinsicSteps(8);
            ui.configureViewport(new Size(100, 40), 1, Color.BLACK);
            ui.commitFrame(1);
            assertEquals(8, ui.layoutEngine().intrinsicSteps());
            assertEquals(1, ui.layoutEngine().intrinsicFallbackCount());
            assertEquals(0, host.answer);
            assertEquals(100, Objects.requireNonNull(node.layoutGeometry()).metrics().width());
            assertEquals(1, node.measureCount());
        }
    }

    /// A parent cannot reuse the final layout capability for a trial pass.
    @Test
    void duplicateMeasurement() {
        try (var ui = new UIRuntime()) {
            var host = new Host();
            host.duplicate = true;
            ui.mount(host.children(BoxWidget.create()));
            ui.configureViewport(new Size(100, 40), 1, Color.BLACK);
            var failure = assertThrows(IllegalStateException.class, () -> ui.commitFrame(1));
            assertEquals("Duplicate final layout", failure.getMessage());
            assertNull(ui.lastScene());
        }
    }

    /// Isolated layout failures must find the boundary even when its parent reused all measurements.
    @Test
    void isolatedFailure() {
        for (boolean reject : List.of(false, true)) {
            try (var ui = new UIRuntime()) {
                var broken = new FailingBox();
                var fallback = new FailingBox();
                fallback.fail = reject;
                var boundary = new ErrorBoundary(broken.fixedSize(30, 20), error -> fallback);
                var root = RowWidget.create().children(boundary, BoxWidget.create().size(10, 20));
                ui.mount(root);
                ui.configureViewport(new Size(100, 40), 1, Color.BLACK);
                var prior = ui.commitFrame(1);
                var scene = ui.lastScene();
                broken.fail = true;
                broken.markDirty(DirtyDomain.LAYOUT);
                var snapshot = ui.commitFrame(2);
                assertFalse(broken.isMounted());
                assertEquals(0, root.measureCount());
                if (reject) {
                    assertSame(prior, snapshot);
                    assertSame(scene, ui.lastScene());
                    assertFalse(fallback.isMounted());
                    assertFalse(ui.hasPendingWork());
                } else {
                    assertTrue(fallback.isMounted());
                    assertEquals(new Rect(0, 0, 30, 20),
                            Objects.requireNonNull(fallback.layoutGeometry()).logicalBounds());
                    assertEquals(2, Objects.requireNonNull(snapshot).commitVersion());
                }
            }
        }
    }

    /// Injects a failure inside measure rather than in an external phase hook.
    @NotNullByDefault
    private static final class FailingBox extends Widget {
        /// May be enabled after a successful initial frame.
        private boolean fail;

        /// Occupies the exact size assigned to the slot.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            if (fail) throw new IllegalArgumentException("Rejected measurement");
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
    }
}
