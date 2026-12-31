package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SuspenseListWidget;
import org.glavo.oruto.core.component.SuspenseWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.SuspenseRevealOrder;
import org.glavo.oruto.core.widgets.SuspenseTailMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link SuspenseListWidget} reveal ordering, tail modes, nested isolation, and dynamic unmount.
@NotNullByDefault
final class SuspenseListTest {
    /// Creates a fallback-mode {@link SuspenseWidget} controlled by {@code pending}.
    private static SuspenseWidget item(BooleanSignal pending, String tag) {
        return SuspenseWidget.of(new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.suspendWhile(pending);
                return BoxWidget.create().fixedSize(40f, 20f).testTag("content:" + tag);
            }
        }, () -> BoxWidget.create().fixedSize(40f, 20f).testTag("fallback:" + tag));
    }

    /// TOGETHER holds all siblings until every boundary is ready, then reveals all atomically.
    @Test
    void togetherRevealsAllAtomically() {
        var pa = Signal.ofBoolean(true);
        var pb = Signal.ofBoolean(true);
        var pc = Signal.ofBoolean(true);
        var sa = item(pa, "A");
        var sb = item(pb, "B");
        var sc = item(pc, "C");
        var list = SuspenseListWidget.of(SuspenseRevealOrder.TOGETHER,
                FlexWidget.create(FlexDirection.BLOCK).children(sa, sb, sc));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);
            assertTrue(sa.isSuspended());
            assertTrue(sb.isSuspended());
            assertTrue(sc.isSuspended());

            pb.set(false);
            pc.set(false);
            ui.commitFrame(2L);
            assertTrue(sa.isSuspended());
            assertTrue(sb.isSuspended(), "B must wait for A under TOGETHER");
            assertTrue(sc.isSuspended(), "C must wait for A under TOGETHER");

            pa.set(false);
            ui.commitFrame(3L);
            assertFalse(sa.isSuspended());
            assertFalse(sb.isSuspended());
            assertFalse(sc.isSuspended());
        }
    }

    /// FORWARDS reveals strictly in document order.
    @Test
    void forwardsRevealsInDocumentOrder() {
        var pa = Signal.ofBoolean(true);
        var pb = Signal.ofBoolean(true);
        var pc = Signal.ofBoolean(true);
        var sa = item(pa, "A");
        var sb = item(pb, "B");
        var sc = item(pc, "C");
        var list = SuspenseListWidget.of(SuspenseRevealOrder.FORWARDS,
                FlexWidget.create(FlexDirection.BLOCK).children(sa, sb, sc));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);

            pb.set(false);
            ui.commitFrame(2L);
            assertTrue(sa.isSuspended());
            assertTrue(sb.isSuspended(), "B must wait for earlier pending A");
            assertTrue(sc.isSuspended());

            pa.set(false);
            ui.commitFrame(3L);
            assertFalse(sa.isSuspended());
            assertFalse(sb.isSuspended(), "B must reveal alongside A once A resolves");
            assertTrue(sc.isSuspended());

            pc.set(false);
            ui.commitFrame(4L);
            assertFalse(sc.isSuspended());
        }
    }

    /// BACKWARDS reveals strictly in reverse document order.
    @Test
    void backwardsRevealsInReverseOrder() {
        var pa = Signal.ofBoolean(true);
        var pb = Signal.ofBoolean(true);
        var pc = Signal.ofBoolean(true);
        var sa = item(pa, "A");
        var sb = item(pb, "B");
        var sc = item(pc, "C");
        var list = SuspenseListWidget.of(SuspenseRevealOrder.BACKWARDS,
                FlexWidget.create(FlexDirection.BLOCK).children(sa, sb, sc));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);

            pa.set(false);
            ui.commitFrame(2L);
            assertTrue(sa.isSuspended(), "A must wait behind B and C under BACKWARDS");
            assertTrue(sb.isSuspended());
            assertTrue(sc.isSuspended());

            pc.set(false);
            ui.commitFrame(3L);
            assertFalse(sc.isSuspended());
            assertTrue(sb.isSuspended());
            assertTrue(sa.isSuspended());

            pb.set(false);
            ui.commitFrame(4L);
            assertFalse(sb.isSuspended());
            assertFalse(sa.isSuspended());
        }
    }

    /// COLLAPSED shows only the first unrevealed fallback; HIDDEN suppresses all fallbacks; placeholder mode matches.
    @Test
    void tailModesCollapsedAndHiddenForFallbackAndPlaceholder() {
        var pa = Signal.ofBoolean(true);
        var pb = Signal.ofBoolean(true);
        var pc = Signal.ofBoolean(true);
        var sa = item(pa, "A");
        var sb = item(pb, "B");
        var sc = item(pc, "C");
        var list = SuspenseListWidget.of(SuspenseRevealOrder.FORWARDS,
                FlexWidget.create(FlexDirection.BLOCK).children(sa, sb, sc))
                .tailMode(SuspenseTailMode.COLLAPSED);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);

            assertEquals(1, sa.activeChildren().size(), "Only A should show fallback under COLLAPSED");
            assertEquals(List.of(), sb.activeChildren());
            assertEquals(List.of(), sc.activeChildren());
            assertEquals(0f, sb.layoutGeometry().logicalBounds().height());

            pa.set(false);
            ui.commitFrame(2L);
            assertFalse(sa.isSuspended());
            assertEquals(1, sb.activeChildren().size(), "B should now show fallback after A reveals");
            assertEquals(List.of(), sc.activeChildren());

            list.tailMode(SuspenseTailMode.HIDDEN);
            ui.commitFrame(3L);
            assertEquals(List.of(), sb.activeChildren(), "HIDDEN must suppress unrevealed fallbacks");
            assertEquals(List.of(), sc.activeChildren());
        }

        // Placeholder mode honors COLLAPSED consistently.
        var p1 = Signal.ofBoolean(true);
        var p2 = Signal.ofBoolean(true);
        var leaf1 = new AtomicReference<Widget>();
        var leaf2 = new AtomicReference<Widget>();
        var s1 = SuspenseWidget.placeholder(new Component() {
            @Override protected Widget build(BuildContext cx) {
                cx.suspendWhile(p1);
                var b = BoxWidget.create().fixedSize(40f, 20f);
                leaf1.set(b);
                return b;
            }
        });
        var s2 = SuspenseWidget.placeholder(new Component() {
            @Override protected Widget build(BuildContext cx) {
                cx.suspendWhile(p2);
                var b = BoxWidget.create().fixedSize(40f, 20f);
                leaf2.set(b);
                return b;
            }
        });
        var placeholderList = SuspenseListWidget.of(SuspenseRevealOrder.FORWARDS,
                FlexWidget.create(FlexDirection.BLOCK).children(s1, s2))
                .tailMode(SuspenseTailMode.COLLAPSED);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(placeholderList);
            ui.commitFrame(1L);
            assertEquals(1, s1.activeChildren().size());
            assertTrue(leaf1.get().environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PLACEHOLDER));
            assertEquals(List.of(), s2.activeChildren());
            assertFalse(leaf2.get().environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PLACEHOLDER));

            p1.set(false);
            ui.commitFrame(2L);
            assertEquals(1, s2.activeChildren().size());
            assertTrue(leaf2.get().environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PLACEHOLDER));
        }
    }

    /// Nested Suspense boundaries do not register with an enclosing SuspenseList.
    @Test
    void nestedSuspenseDoesNotLeakIntoOuterList() {
        var innerPending = Signal.ofBoolean(true);
        var inner = item(innerPending, "inner");
        var outerA = SuspenseWidget.of(inner, () -> BoxWidget.create().fixedSize(40f, 20f));
        var outerB = item(Signal.ofBoolean(false), "B");
        var list = SuspenseListWidget.of(SuspenseRevealOrder.TOGETHER,
                FlexWidget.create(FlexDirection.BLOCK).children(outerA, outerB));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);

            assertTrue(inner.isSuspended());
            assertFalse(outerA.isSuspended(), "Inner pending task must not suspend outerA");
            assertFalse(outerB.isSuspended(), "Nested Suspense must not leak into outer TOGETHER list");
        }
    }

    /// Unmounting a blocking sibling unblocks remaining ready siblings immediately.
    @Test
    void unmountingBlockingSiblingUnblocksRest() {
        var pa = Signal.ofBoolean(true);
        var pb = Signal.ofBoolean(false);
        var sa = item(pa, "A");
        var sb = item(pb, "B");
        var container = FlexWidget.create(FlexDirection.BLOCK).children(sa, sb);
        var list = SuspenseListWidget.of(SuspenseRevealOrder.FORWARDS, container);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(list);
            ui.commitFrame(1L);
            assertTrue(sa.isSuspended());
            assertTrue(sb.isSuspended(), "B waits while A is mounted and pending");

            container.children(sb);
            ui.commitFrame(2L);
            assertFalse(sb.isSuspended(), "Removing blocking A must unblock B immediately");
        }
    }
}
