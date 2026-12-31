package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.VirtualOutputSurface;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.host.WindowRole;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111C {@link WindowManager} authoritative modal event gating,
/// nested modal unwind ordering, attention requests, validation, and async {@link ManagedWindow#whenClosed()}.
@NotNullByDefault
final class WindowModalityCoordinatorTest {
    /// Creates a minimal CPU presenter.
    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    /// Creates a basic window descriptor.
    private static WindowDescriptor desc(String title) {
        return new WindowDescriptor(title, new Size(320, 200), true, true);
    }

    /// Decorating {@link WindowSurface} recording {@link WindowModalityCapability} calls.
    @NotNullByDefault
    private static final class RecordingSurface implements WindowSurface, WindowModalityCapability {
        /// Delegate surface backing real lifecycle and software presentation.
        private final VirtualOutputSurface delegate;
        /// Recorded {@link #setNativeInputBlocked(boolean)} calls in exact order.
        final List<Boolean> blockedHistory = new ArrayList<>();
        /// Count of {@link #requestAttention()} calls.
        final AtomicInteger attentionCount = new AtomicInteger();

        /// Wraps {@code delegate}.
        RecordingSurface(VirtualOutputSurface delegate) {
            this.delegate = delegate;
        }

        @Override public void setNativeInputBlocked(boolean blocked) { blockedHistory.add(blocked); }
        @Override public void requestAttention() { attentionCount.incrementAndGet(); }
        @Override public void setTitle(String title) { delegate.setTitle(title); }
        @Override public void setWindowIcon(TrayIconImage image) { delegate.setWindowIcon(image); }
        @Override public void setVisible(boolean visible) { delegate.setVisible(visible); }
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) { return delegate.createPopup(anchor, logicalSize); }
        @Override public long surfaceId() { return delegate.surfaceId(); }
        @Override public long surfaceGeneration() { return delegate.surfaceGeneration(); }
        @Override public SurfaceLifecycleState lifecycleState() { return delegate.lifecycleState(); }
        @Override public SurfaceMetrics metrics() { return delegate.metrics(); }
        @Override public void setEventListener(@Nullable SurfaceEventListener listener) { delegate.setEventListener(listener); }
        @Override public void setFramePacing(FramePacingConfig config) { delegate.setFramePacing(config); }
        @Override public void requestWakeup() { delegate.requestWakeup(); }
        @Override public void close() { delegate.close(); }

        @Override public <C> @Nullable C queryCapability(Class<C> capabilityType) {
            if (capabilityType == WindowModalityCapability.class) return capabilityType.cast(this);
            return delegate.queryCapability(capabilityType);
        }
    }

    /// Widget recording received pointer down and key down events.
    @NotNullByDefault
    private static final class InputProbe extends Widget {
        /// Pointer down counter.
        final AtomicInteger pointerDowns = new AtomicInteger();
        /// Key down counter.
        final AtomicInteger keyDowns = new AtomicInteger();

        /// Creates a focusable full-size probe.
        InputProbe() {
            focusable(true);
            hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
            onPointer(org.glavo.oruto.core.input.EventPhase.AT_TARGET, ctx -> {
                if (ctx.event().action() == PointerAction.DOWN) {
                    pointerDowns.incrementAndGet();
                    ctx.preventDefault();
                    ctx.stopPropagation();
                }
            });
            onKey(org.glavo.oruto.core.input.EventPhase.AT_TARGET, ctx -> {
                if (ctx.event().action() == KeyAction.DOWN) {
                    keyDowns.incrementAndGet();
                    ctx.preventDefault();
                    ctx.stopPropagation();
                }
            });
        }

        @Override public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints constraints) {
            return org.glavo.oruto.core.layout.LayoutMetrics.of(constraints.maxWidth(), constraints.maxHeight());
        }
    }

    /// Opens a window backed by a {@link RecordingSurface}.
    private static ManagedWindow openRecorded(WindowManager manager, VirtualOutputHost host,
                                              WindowSpec spec, RecordingSurface[] out) {
        var backing = host.createWindow(spec.descriptor());
        var rec = new RecordingSurface(backing);
        out[0] = rec;
        return manager.adopt(rec, spec);
    }

    @Test
    void windowModalIsolatesOwnerAndLeavesUnrelatedWindowsInteractive() {
        var clock = new long[]{100L};
        try (var host = new VirtualOutputHost(() -> clock[0], 1);
             var manager = new WindowManager(host, new ResourceLifecycleTracker(), s -> presenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            var probeA = new InputProbe();
            var probeB = new InputProbe();
            var probeM = new InputProbe();
            var recA = new RecordingSurface[1];
            var recB = new RecordingSurface[1];
            var recM = new RecordingSurface[1];
            var mainA = openRecorded(manager, host, WindowSpec.of(desc("MainA"), () -> probeA), recA);
            var mainB = openRecorded(manager, host, WindowSpec.of(desc("MainB"), () -> probeB), recB);
            var dropCalled = new AtomicBoolean();
            mainA.session().setDropHandler(_ -> { dropCalled.set(true); return DropEffect.COPY; });

            var modalA = openRecorded(manager, host, WindowSpec.of(desc("ModalA"), () -> probeM)
                    .owner(mainA)
                    .role(WindowRole.DIALOG)
                    .modality(WindowModality.WINDOW_MODAL), recM);

            assertTrue(manager.isBlocked(mainA));
            assertEquals(modalA, manager.blockingModal(mainA));
            assertFalse(manager.isBlocked(mainB));
            assertFalse(manager.isBlocked(modalA));
            assertEquals(List.of(true), recA[0].blockedHistory);
            assertEquals(List.of(), recB[0].blockedHistory);
            assertEquals(WindowRole.DIALOG, modalA.role());
            assertEquals(WindowModality.WINDOW_MODAL, modalA.modality());

            // Clicking blocked MainA drops event and nudges ModalA for attention.
            mainA.session().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE,
                    HostPointerAction.DOWN, 20, 20, 0, 0, 0, 1, 0, 200L));
            assertEquals(0, probeA.pointerDowns.get());
            assertEquals(1, recM[0].attentionCount.get());

            // Key event and close request on blocked MainA are dropped.
            mainA.session().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 65, 30, "a", 0, 210L, 0x04, "a", "A", false));
            assertEquals(0, probeA.keyDowns.get());
            mainA.session().onCloseRequested();
            assertTrue(mainA.isOpen());
            assertEquals(2, recM[0].attentionCount.get());
            assertFalse(dropCalled.get());

            // Unrelated MainB remains fully interactive.
            mainB.session().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE,
                    HostPointerAction.DOWN, 20, 20, 0, 0, 0, 1, 0, 220L));
            assertEquals(1, probeB.pointerDowns.get());

            // ModalA remains fully interactive and resolves whenClosed() asynchronously.
            var closedFlag = new AtomicBoolean();
            modalA.whenClosed().thenRun(() -> closedFlag.set(true));
            modalA.session().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE,
                    HostPointerAction.DOWN, 20, 20, 0, 0, 0, 1, 0, 230L));
            assertEquals(1, probeM.pointerDowns.get());

            modalA.close();
            assertTrue(closedFlag.get());
            assertFalse(manager.isBlocked(mainA));
            assertEquals(List.of(true, false), recA[0].blockedHistory);
        }
    }

    @Test
    void applicationModalBlocksAllOtherWindows() {
        var clock = new long[]{100L};
        try (var host = new VirtualOutputHost(() -> clock[0], 1);
             var manager = new WindowManager(host, new ResourceLifecycleTracker(), s -> presenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            var mainA = manager.open(WindowSpec.of(desc("MainA"), BoxWidget::create));
            var mainB = manager.open(WindowSpec.of(desc("MainB"), BoxWidget::create));
            var appModal = manager.open(WindowSpec.of(desc("AppModal"), BoxWidget::create)
                    .modality(WindowModality.APPLICATION_MODAL));

            assertTrue(manager.isBlocked(mainA));
            assertTrue(manager.isBlocked(mainB));
            assertFalse(manager.isBlocked(appModal));

            appModal.close();
            assertFalse(manager.isBlocked(mainA));
            assertFalse(manager.isBlocked(mainB));
        }
    }

    @Test
    void nestedModalUnwindKeepsOuterOwnerBlockedUntilAllModalsClose() {
        var clock = new long[]{100L};
        try (var host = new VirtualOutputHost(() -> clock[0], 1);
             var manager = new WindowManager(host, new ResourceLifecycleTracker(), s -> presenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            var recMain = new RecordingSurface[1];
            var recM1 = new RecordingSurface[1];
            var recM2 = new RecordingSurface[1];
            var main = openRecorded(manager, host, WindowSpec.of(desc("Main"), BoxWidget::create), recMain);
            var m1 = openRecorded(manager, host, WindowSpec.of(desc("M1"), BoxWidget::create)
                    .owner(main).modality(WindowModality.WINDOW_MODAL), recM1);
            var m2 = openRecorded(manager, host, WindowSpec.of(desc("M2"), BoxWidget::create)
                    .owner(m1).modality(WindowModality.WINDOW_MODAL), recM2);

            assertTrue(manager.isBlocked(main));
            assertTrue(manager.isBlocked(m1));
            assertFalse(manager.isBlocked(m2));
            assertEquals(List.of(true), recMain[0].blockedHistory);
            assertEquals(List.of(true), recM1[0].blockedHistory);

            // Closing inner M2 must unblock M1 while keeping Main strictly blocked.
            m2.close();
            assertFalse(manager.isBlocked(m1));
            assertTrue(manager.isBlocked(main));
            assertEquals(List.of(true), recMain[0].blockedHistory,
                    "setNativeInputBlocked(false) must NOT fire on Main while M1 is still open");
            assertEquals(List.of(true, false), recM1[0].blockedHistory);

            // Closing M1 then unblocks Main.
            m1.close();
            assertFalse(manager.isBlocked(main));
            assertEquals(List.of(true, false), recMain[0].blockedHistory);
        }
    }

    @Test
    void windowModalWithoutOwnerThrowsIllegalArgumentException() {
        try (var host = new VirtualOutputHost(() -> 100L, 1);
             var manager = new WindowManager(host, new ResourceLifecycleTracker(), s -> presenter(), RenderThreadingMode.INLINE)) {
            assertThrows(IllegalArgumentException.class, () ->
                    manager.open(WindowSpec.of(desc("Invalid"), BoxWidget::create)
                            .modality(WindowModality.WINDOW_MODAL)));
        }
    }
}
