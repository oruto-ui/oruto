package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.Activity;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Portal;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.PortalMissingTargetPolicy;
import org.glavo.oruto.core.widgets.PortalScope;
import org.glavo.oruto.core.widgets.PortalTarget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests declarative named-slot portals ({@link Portal}, {@link PortalTarget}, {@link PortalKey}, {@link PortalScope}).
@NotNullByDefault
final class PortalTest {
    /// Custom environment key used to verify logical environment ownership across portals.
    private static final EnvironmentKey<String> TAG_ENV = EnvironmentKey.of(() -> "default");

    /// Dispatches a mouse down+up click at logical viewport coordinates {@code (x, y)}.
    private static void click(UIRuntime ui, float x, float y) {
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                x, y, 1L, ui.surfaceGeneration(), ui.commitVersion()));
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                x, y, 2L, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Creates a fixed-size lifecycle probe recording mount/unmount counts, latest mount ID, and optional ticker.
    private static ContainerWidget probe(float w, float h, AtomicInteger mounts, AtomicInteger unmounts,
                                         AtomicReference<@Nullable MountId> lastMount, boolean withTicker) {
        return new ContainerWidget() {
            {
                fixedSize(w, h);
            }

            @Override
            protected void onMount() {
                mounts.incrementAndGet();
                lastMount.set(mountId());
                if (withTicker) {
                    runtime().addTicker(mountScope(), new FrameTicker() {
                        @Override public boolean isActive() { return true; }
                        @Override public void tick(long nowNanos) {}
                    });
                }
            }

            @Override
            protected void onUnmount() {
                unmounts.incrementAndGet();
            }
        };
    }

    /// Forward projection resolves on Frame 1 with zero inline size and receives pointer clicks at target coordinates.
    @Test
    void forwardProjectionResolvesOnFrame1AndHandlesHitTesting() {
        var statusKey = PortalKey.of("status");
        var clicks = new AtomicInteger();
        var badge = BoxWidget.create().fixedSize(60f, 24f).testTag("badge");
        badge.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.UP) clicks.incrementAndGet();
        });
        var portal = PortalWidget.to(statusKey, badge);
        var target = PortalTargetWidget.row(statusKey).testTag("target");
        var spacer = BoxWidget.create().fixedSize(100f, 80f);
        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(portal, spacer, target);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 200f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);

            // Portal occupies 0x0 inline while target displays badge at y=80 on Frame 1.
            assertEquals(new Rect(0f, 0f, 0f, 0f), portal.layoutGeometry().logicalBounds());
            assertEquals(0, portal.activeChildren().size());
            assertEquals(1, target.activeChildren().size());
            assertEquals(new Rect(0f, 80f, 60f, 24f), target.layoutGeometry().logicalBounds());

            // Clicking at original portal origin must NOT hit badge.
            click(ui, 10f, 10f);
            assertEquals(0, clicks.get());

            // Clicking at target coordinates MUST hit projected badge.
            click(ui, 20f, 90f);
            assertEquals(1, clicks.get());
        }
    }

    /// A projected child counts as part of its logical overlay for outside-press detection.
    @Test
    void projectedPressStaysInsideOwningOverlay() {
        var slot = PortalKey.of("overlay");
        var outside = new AtomicInteger();
        var inside = new AtomicInteger();
        var child = BoxWidget.create().fixedSize(60, 24);
        child.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) inside.incrementAndGet();
        });
        var overlay = new ContainerWidget() {
            @Override public boolean isOverlay() { return true; }
            @Override public void onOutsidePress() { outside.incrementAndGet(); }
        };
        overlay.children(PortalWidget.to(slot, child));
        var root = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.START)
                .children(overlay, BoxWidget.create().fixedSize(100, 80), PortalTargetWidget.row(slot));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 200), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0);
            click(ui, 20, 90);
            assertEquals(1, inside.get());
            assertEquals(0, outside.get());
            click(ui, 20, 40);
            assertEquals(1, outside.get());
        }
    }

    /// Unmounting a Portal cleanly disposes its projected child and restores the target's emptyFallback.
    @Test
    void logicalUnmountDisposesProjectedChildAndShowsEmptyFallback() {
        var slot = PortalKey.of("slot");
        var showPortal = Signal.ofBoolean(true);
        var mounts = new AtomicInteger();
        var unmounts = new AtomicInteger();
        var lastMount = new AtomicReference<@Nullable MountId>();
        var fallback = BoxWidget.create().fixedSize(40f, 20f);
        var target = PortalTargetWidget.row(slot).emptyFallback(fallback);
        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(
                        ShowWidget.when(showPortal, () -> PortalWidget.to(slot,
                                probe(50f, 20f, mounts, unmounts, lastMount, false))),
                        target);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 160f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);

            assertEquals(1, mounts.get());
            assertEquals(0, unmounts.get());
            assertTrue(target.hasVisibleProjected());
            assertEquals(50f, target.layoutGeometry().logicalBounds().width(), 0.01f);

            showPortal.set(false);
            ui.commitFrame(16_000_000L);

            assertEquals(1, unmounts.get());
            assertFalse(target.hasVisibleProjected());
            assertEquals(1, target.activeChildren().size());
            assertEquals(40f, target.layoutGeometry().logicalBounds().width(), 0.01f);
        }
    }

    /// Dual Activity gating hides projected content, removes its gap, pauses tickers, and preserves MountId.
    @Test
    void activityDualGatingHibernatesProjectedItemsAndDropsGap() {
        var toolbarKey = PortalKey.of("toolbar");
        var ownerMode = Signal.of(ActivityMode.VISIBLE);
        var targetMode = Signal.of(ActivityMode.VISIBLE);
        var mounts = new AtomicInteger();
        var unmounts = new AtomicInteger();
        var lastMount = new AtomicReference<@Nullable MountId>();
        var projected = probe(40f, 24f, mounts, unmounts, lastMount, true);
        var sibling = probe(30f, 24f, new AtomicInteger(), new AtomicInteger(), new AtomicReference<>(), false);
        var target = PortalTargetWidget.row(toolbarKey).gap(8f);
        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(
                        ActivityWidget.of(ownerMode, PortalWidget.to(toolbarKey, projected)),
                        PortalWidget.to(toolbarKey, sibling),
                        ActivityWidget.of(targetMode, target));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 160f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);

            MountId initialMount = lastMount.get();
            assertNotNull(initialMount);
            assertEquals(2, target.activeChildren().size());
            assertEquals(78f, target.layoutGeometry().logicalBounds().width(), 0.01f);
            assertEquals(1, ui.activeTickers());

            // Hiding owner hides projected item, drops its 40px width + 8px gap, pauses ticker, preserves MountId.
            ownerMode.set(ActivityMode.HIDDEN);
            ui.commitFrame(16_000_000L);
            assertEquals(1, target.activeChildren().size());
            assertEquals(30f, target.layoutGeometry().logicalBounds().width(), 0.01f);
            assertEquals(0, ui.activeTickers());
            assertEquals(0, unmounts.get());
            assertEquals(initialMount, projected.mountId());

            // Returning owner to VISIBLE restores width, gap, ticker, and exact MountId.
            ownerMode.set(ActivityMode.VISIBLE);
            ui.commitFrame(32_000_000L);
            assertEquals(2, target.activeChildren().size());
            assertEquals(78f, target.layoutGeometry().logicalBounds().width(), 0.01f);
            assertEquals(1, ui.activeTickers());
            assertEquals(initialMount, projected.mountId());

            // Hiding target also hibernates projected children.
            targetMode.set(ActivityMode.HIDDEN);
            ui.commitFrame(48_000_000L);
            assertEquals(0, ui.activeTickers());
            assertEquals(0, unmounts.get());

            targetMode.set(ActivityMode.VISIBLE);
            ui.commitFrame(64_000_000L);
            assertEquals(1, ui.activeTickers());
            assertEquals(initialMount, projected.mountId());
        }
    }

    /// Toggling inline(Signal) moves live content back and forth with identical MountId and preserved draft state.
    @Test
    void liveInlineTogglePreservesMountIdAndTextDraft() {
        var slot = PortalKey.of("dock");
        var inline = Signal.ofBoolean(true);
        var unmounts = new AtomicInteger();
        var input = TextInput.of("hello");
        var wrapper = new ContainerWidget() {
            {
                fixedSize(120f, 30f);
                children(input);
            }

            @Override
            protected void onUnmount() {
                unmounts.incrementAndGet();
            }
        };
        var portal = PortalWidget.to(slot, wrapper).inline(inline);
        var target = PortalTargetWidget.stack(slot);
        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(portal, target);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 200f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);

            MountId initialMount = wrapper.mountId();
            input.requestText("preserved draft");
            assertEquals(1, portal.activeChildren().size());
            assertEquals(0, target.activeChildren().size());

            // Project remotely without unmounting.
            inline.set(false);
            ui.commitFrame(16_000_000L);
            assertEquals(0, unmounts.get());
            assertEquals(initialMount, wrapper.mountId());
            assertEquals("preserved draft", input.text());
            assertEquals(0, portal.activeChildren().size());
            assertEquals(1, target.activeChildren().size());

            // Move back inline without unmounting.
            inline.set(true);
            ui.commitFrame(32_000_000L);
            assertEquals(0, unmounts.get());
            assertEquals(initialMount, wrapper.mountId());
            assertEquals("preserved draft", input.text());
            assertEquals(1, portal.activeChildren().size());
            assertEquals(0, target.activeChildren().size());
        }
    }

    /// Collapsing a target parks live carriers under HIDE or INLINE policies; full unmount disposes exactly once in both orders.
    @Test
    void targetCollapseAndFullUnmountOrdersNeverDoubleDispose() {
        var inspector = PortalKey.of("inspector");
        var showInspector = Signal.ofBoolean(true);

        var hideMounts = new AtomicInteger();
        var hideUnmounts = new AtomicInteger();
        var hideMountId = new AtomicReference<@Nullable MountId>();
        var hidePortal = PortalWidget.to(inspector, probe(80f, 40f, hideMounts, hideUnmounts, hideMountId, true))
                .whenTargetMissing(PortalMissingTargetPolicy.HIDE);

        var inlineMounts = new AtomicInteger();
        var inlineUnmounts = new AtomicInteger();
        var inlineMountId = new AtomicReference<@Nullable MountId>();
        var inlinePortal = PortalWidget.to(inspector, probe(60f, 30f, inlineMounts, inlineUnmounts, inlineMountId, false))
                .whenTargetMissing(PortalMissingTargetPolicy.INLINE);

        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(
                        hidePortal,
                        inlinePortal,
                        ShowWidget.when(showInspector, () -> PortalTargetWidget.column(inspector)));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            MountId hId = hideMountId.get();
            MountId iId = inlineMountId.get();
            assertEquals(1, ui.activeTickers());
            assertEquals(0, hidePortal.activeChildren().size());
            assertEquals(0, inlinePortal.activeChildren().size());

            // Collapse target: HIDE hibernates without unmount; INLINE renders inline without unmount.
            showInspector.set(false);
            ui.commitFrame(16_000_000L);
            assertEquals(0, hideUnmounts.get());
            assertEquals(0, inlineUnmounts.get());
            assertEquals(hId, hideMountId.get());
            assertEquals(iId, inlineMountId.get());
            assertEquals(0, ui.activeTickers());
            assertEquals(0, hidePortal.activeChildren().size());
            assertEquals(1, inlinePortal.activeChildren().size());

            // Reopen target: both re-project automatically with original MountIds.
            showInspector.set(true);
            ui.commitFrame(32_000_000L);
            assertEquals(1, ui.activeTickers());
            assertEquals(0, hidePortal.activeChildren().size());
            assertEquals(0, inlinePortal.activeChildren().size());
            assertEquals(0, hideUnmounts.get());
            assertEquals(0, inlineUnmounts.get());

            // Full root unmount (Portal before PortalTarget): exactly one unmount each.
            ui.unmount();
            ui.commitFrame(48_000_000L);
            assertEquals(1, hideUnmounts.get());
            assertEquals(1, inlineUnmounts.get());
        }

        // Full root unmount (PortalTarget before Portal): still exactly one unmount.
        var revKey = PortalKey.of("rev");
        var revMounts = new AtomicInteger();
        var revUnmounts = new AtomicInteger();
        var revRoot = FlexWidget.create(FlexDirection.BLOCK).children(
                PortalTargetWidget.stack(revKey),
                PortalWidget.to(revKey, probe(50f, 20f, revMounts, revUnmounts, new AtomicReference<>(), false)));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(revRoot);
            ui.commitFrame(1_000_000L);
            ui.unmount();
            ui.commitFrame(16_000_000L);
            assertEquals(1, revMounts.get());
            assertEquals(1, revUnmounts.get());
        }
    }

    /// Logical ancestor environment updates cross the portal boundary while target-side overrides never overwrite them.
    @Test
    void logicalEnvironmentOwnershipIsPreservedAcrossPortal() {
        var slot = PortalKey.of("envSlot");
        var observedTag = new AtomicReference<String>("");
        var child = new ContainerWidget() {
            @Override
            public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                observedTag.set(environment().get(TAG_ENV));
                return LayoutMetrics.of(20f, 20f);
            }
        };
        var logicalProvider = new EnvironmentProvider(
                Environment.empty().with(TAG_ENV, "logical-v1"),
                PortalWidget.to(slot, child));
        var targetProvider = new EnvironmentProvider(
                Environment.empty().with(TAG_ENV, "target-v1"),
                PortalTargetWidget.stack(slot));
        var root = FlexWidget.create(FlexDirection.BLOCK).children(logicalProvider, targetProvider);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertEquals("logical-v1", observedTag.get());

            // Updating target-side EnvironmentProvider must NOT overwrite projected child's environment.
            targetProvider.setOverrides(Environment.empty().with(TAG_ENV, "target-v2"));
            ui.commitFrame(16_000_000L);
            assertEquals("logical-v1", observedTag.get());

            // Updating logical EnvironmentProvider MUST propagate to projected child.
            logicalProvider.setOverrides(Environment.empty().with(TAG_ENV, "logical-v2"));
            ui.commitFrame(32_000_000L);
            assertEquals("logical-v2", observedTag.get());
        }
    }

    /// Exceptions thrown inside projected content route to the logical owner's ErrorBoundary and clean up the target.
    @Test
    void errorsInsideProjectedContentRouteToLogicalErrorBoundary() {
        var slot = PortalKey.of("errSlot");
        var failNow = Signal.ofBoolean(false);
        var target = PortalTargetWidget.stack(slot);
        var failing = new ContainerWidget() {
            @Override
            protected void onMount() {
                mountScope().effect(() -> {
                    if (failNow.get()) {
                        throw new IllegalStateException("portal boom");
                    }
                });
            }

            @Override
            public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                return LayoutMetrics.of(30f, 20f);
            }
        };
        var fallbackShown = new AtomicInteger();
        var boundary = new ErrorBoundary(
                PortalWidget.to(slot, failing),
                err -> {
                    fallbackShown.incrementAndGet();
                    return BoxWidget.create().fixedSize(10f, 10f);
                });
        var root = FlexWidget.create(FlexDirection.BLOCK).children(boundary, target);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertEquals(1, target.activeChildren().size());
            assertEquals(0, fallbackShown.get());

            failNow.set(true);
            ui.commitFrame(16_000_000L);
            assertEquals(1, fallbackShown.get());
            assertEquals(0, target.activeChildren().size(), "Failed projected child must be cleaned from target");
        }
    }

    /// Multiple portals sort deterministically by (order, logicalTreeOrder), PortalScope isolates namespaces,
    /// duplicate targets throw, and Switch replacement hands off cleanly.
    @Test
    void deterministicOrderingScopeIsolationDuplicateRejectionAndSwitchHandoff() {
        var actions = PortalKey.of("actions");
        var orderSeen = new ArrayList<String>();
        var target = PortalTargetWidget.row(actions).gap(4f);
        var p20 = PortalWidget.to(actions, BoxWidget.create().fixedSize(20f, 20f).testTag("p20")).order(20);
        var p10a = PortalWidget.to(actions, BoxWidget.create().fixedSize(30f, 20f).testTag("p10a")).order(10);
        var p10b = PortalWidget.to(actions, BoxWidget.create().fixedSize(40f, 20f).testTag("p10b")).order(10);
        var root = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(p20, p10a, p10b, target);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 160f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            for (var mc : target.activeChildren()) {
                var act = mc.children().getFirst();
                orderSeen.add(act.children().getFirst().testTag());
            }
            assertEquals(List.of("p10a", "p10b", "p20"), orderSeen);
        }

        // Two sibling PortalScopes reuse the same PortalKey with complete isolation.
        var sharedKey = PortalKey.of("shared");
        var t1 = PortalTargetWidget.row(sharedKey);
        var t2 = PortalTargetWidget.row(sharedKey);
        var s1 = new PortalScopeWidget(FlexWidget.create(FlexDirection.BLOCK)
                .children(PortalWidget.to(sharedKey, BoxWidget.create().fixedSize(15f, 10f).testTag("s1")), t1));
        var s2 = new PortalScopeWidget(FlexWidget.create(FlexDirection.BLOCK)
                .children(PortalWidget.to(sharedKey, BoxWidget.create().fixedSize(25f, 10f).testTag("s2")), t2));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.BLOCK).children(s1, s2));
            ui.commitFrame(1_000_000L);
            assertEquals(1, t1.activeChildren().size());
            assertEquals(1, t2.activeChildren().size());
            assertEquals("s1", t1.activeChildren().getFirst().children().getFirst().children().getFirst().testTag());
            assertEquals("s2", t2.activeChildren().getFirst().children().getFirst().children().getFirst().testTag());
        }

        // Duplicate active target in the same scope throws IllegalStateException.
        var dupKey = PortalKey.of("dup");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.BLOCK).children(
                    PortalTargetWidget.stack(dupKey),
                    PortalTargetWidget.stack(dupKey)));
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(1_000_000L));
        }

        // Replacing a target via Switch hands off cleanly and preserves the projected child's MountId.
        var swap = Signal.of(1);
        var handoffKey = PortalKey.of("handoff");
        var handoffBadge = probe(20f, 20f, new AtomicInteger(), new AtomicInteger(), new AtomicReference<>(), false);
        var handoffTarget1 = PortalTargetWidget.stack(handoffKey);
        var handoffTarget2 = PortalTargetWidget.stack(handoffKey);
        var handoffRoot = FlexWidget.create(FlexDirection.BLOCK).children(
                PortalWidget.to(handoffKey, handoffBadge),
                SwitchWidget.of(swap, v -> v == 1 ? handoffTarget1 : handoffTarget2));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(handoffRoot);
            ui.commitFrame(1_000_000L);
            MountId initialId = handoffBadge.mountId();
            assertEquals(1, handoffTarget1.activeChildren().size());

            swap.set(2);
            ui.commitFrame(16_000_000L);
            assertEquals(0, handoffTarget1.activeChildren().size());
            assertEquals(1, handoffTarget2.activeChildren().size());
            assertEquals(initialId, handoffBadge.mountId());
        }
    }

    /// Cycle guard catches a Portal targeting a PortalTarget nested inside its own content.
    @Test
    void cycleGuardRejectsSelfTargetingPortal() {
        var cycleKey = PortalKey.of("cycle");
        var caught = new AtomicReference<@Nullable Throwable>();
        var boundary = new ErrorBoundary(
                PortalWidget.to(cycleKey, PortalTargetWidget.stack(cycleKey)),
                err -> {
                    caught.set(err);
                    return BoxWidget.create().fixedSize(10f, 10f);
                });
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(boundary);
            ui.commitFrame(1_000_000L);
            assertInstanceOf(IllegalStateException.class, caught.get());
        }

        // Also smoke-test declarative Portal/PortalTarget/PortalScope spec factories.
        var specKey = PortalKey.of("spec");
        var specRoot = PortalScope.of(Flex.column(
                Portal.to(specKey, Box.empty().size(20f, 20f)).order(1),
                PortalTarget.row(specKey).gap(6f).emptyFallback(Box.empty().size(10f, 10f))));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(Activity.of(ActivityMode.VISIBLE, specRoot));
            ui.commitFrame(1_000_000L);
        }
    }

    /// Updating container corner radii on an outer BoxWidget propagates to siblings without clobbering
    /// a projected portal subtree's logical environment.
    @Test
    void containerRadiiPropagationDoesNotClobberPortalEnvironment() {
        var key = EnvironmentKey.of(() -> "default");
        var slot = PortalKey.of("radii-slot");
        var radius = Signal.ofFloat(4f);
        var projected = BoxWidget.create().fixedSize(20f, 20f);
        var sibling = BoxWidget.create().fixedSize(20f, 20f);
        var target = PortalTargetWidget.row(slot);
        var outerBox = BoxWidget.create()
                .style(s -> s.bind(org.glavo.oruto.core.style.StyleKey.CORNER_RADII,
                        () -> org.glavo.oruto.base.geometry.CornerRadii.all(radius.get())))
                .child(FlexWidget.create(FlexDirection.INLINE).children(target, sibling));
        var root = new PortalScopeWidget(FlexWidget.create(FlexDirection.BLOCK).children(
                new EnvironmentProvider(Environment.empty().with(key, "logical-owner"), PortalWidget.to(slot, projected)),
                new EnvironmentProvider(Environment.empty().with(key, "target-container"), outerBox)));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertEquals("logical-owner", projected.environment().get(key));
            assertEquals("target-container", sibling.environment().get(key));
            assertEquals(4f, sibling.environment().get(Environment.CONTAINER_CORNER_RADII).topLeft());

            radius.set(16f);
            ui.commitFrame(16_000_000L);
            assertEquals("logical-owner", projected.environment().get(key));
            assertEquals(16f, sibling.environment().get(Environment.CONTAINER_CORNER_RADII).topLeft());
            assertNull(projected.environment().get(Environment.CONTAINER_CORNER_RADII));
        }
    }
}
