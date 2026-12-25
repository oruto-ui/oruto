package cloud.oruto.platform.win32.internal;

import org.jetbrains.annotations.Nullable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import cloud.oruto.spi.nativeview.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.host.WindowInitialPlacement;
import cloud.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.jetbrains.annotations.NotNullByDefault;

import static cloud.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Top-level client surface with explicitly owned popup lifetimes.
@NotNullByDefault
final class Win32WindowSurface extends Win32Surface implements WindowSurface, WindowPlacementCapability, NativeViewHostCapability, PresentationSurfaceResetCapability {
    /// Outer frame relative to the owning monitor.
    @Override public Rect screenBounds() {
        requireLive();
        try (var a = Arena.ofConfined()) {
            var r = a.allocate(16,4);
            GetWindowRect.check(hwnd,r);
            long id = MonitorFromWindow.pointer(hwnd,2).address();
            for (int attempt = 0; attempt < 2; attempt++) {
                for (var d : loop.displays.displays()) if (d.displayId() == id)
                    return d.logical(Win32Displays.rect(r,0));
                if (attempt == 0) loop.displays.refresh();
            }
            throw new IllegalStateException("Monitor disconnected");
        }
    }

    /// Moves without changing activation or stacking order.
    @Override public void setScreenBounds(Rect bounds) {
        requireLive();
        var r = loop.displays.target(bounds).physical(bounds);
        SetWindowPos.check(hwnd,NULL,r.x(),r.y(),r.width(),r.height(),0x14);
    }

    /// Owned windows are closed before the parent HWND.
    final HashSet<Win32PopupSurface> popups = new HashSet<>();

    /// Creates an initially hidden client area.
    Win32WindowSurface(Win32EventLoop loop, WindowDescriptor descriptor) {
        super(loop, create(loop, descriptor));
    }

    /// Converts the requested logical client size into the decorated outer size and applies initial placement.
    private static MemorySegment create(Win32EventLoop loop, WindowDescriptor descriptor) {
        int style = descriptor.decorated() ? 0x00CA0000 : 0x80000000;
        if (descriptor.resizable()) style |= 0x00050000;
        style |= 0x02000000; // WS_CLIPCHILDREN keeps parent painting from overdrawing native child slots.
        try (var temp = Arena.ofConfined()) {
            var placement = descriptor.initialPlacement();
            int systemDpi = GetDpiForSystem.number();
            MemorySegment monitor = NULL;
            int dpi = systemDpi;
            switch (placement) {
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {}
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.CENTER_PRIMARY -> {
                    monitor = MonitorFromPoint.exactPointer(packPoint(0, 0), 1);
                    dpi = monitorDpi(monitor, temp, systemDpi);
                }
                case WindowInitialPlacement.Standard _ -> {
                    var cursor = temp.allocate(8, 4);
                    long pt = GetCursorPos.exactInt(cursor) != 0
                            ? packPoint(cursor.get(JAVA_INT, 0), cursor.get(JAVA_INT, 4))
                            : packPoint(0, 0);
                    monitor = MonitorFromPoint.exactPointer(pt, 1);
                    dpi = monitorDpi(monitor, temp, systemDpi);
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    float sysScale = systemDpi / 96f;
                    int estX = Math.round(explicit.logicalOrigin().x() * sysScale);
                    int estY = Math.round(explicit.logicalOrigin().y() * sysScale);
                    monitor = MonitorFromPoint.exactPointer(packPoint(estX, estY), 1);
                    dpi = monitorDpi(monitor, temp, systemDpi);
                }
            }
            float scale = dpi / 96f;
            var rect = temp.allocate(16, 4);
            rect.set(JAVA_INT, 8, Math.round(descriptor.initialLogicalSize().width() * scale));
            rect.set(JAVA_INT, 12, Math.round(descriptor.initialLogicalSize().height() * scale));
            AdjustWindowRectExForDpi.check(rect, style, 0, 0, dpi);
            int outerW = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0);
            int outerH = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);

            int x;
            int y;
            switch (placement) {
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {
                    x = y = descriptor.decorated() ? Integer.MIN_VALUE : 0;
                }
                case WindowInitialPlacement.Standard _ -> {
                    if (monitor.address() != 0) {
                        var info = temp.allocate(40, 4);
                        info.set(JAVA_INT, 0, 40);
                        GetMonitorInfoW.check(monitor, info);
                        int workLeft = info.get(JAVA_INT, 20);
                        int workTop = info.get(JAVA_INT, 24);
                        int workRight = info.get(JAVA_INT, 28);
                        int workBottom = info.get(JAVA_INT, 32);
                        x = workLeft + Math.max(0, (workRight - workLeft - outerW) / 2);
                        y = workTop + Math.max(0, (workBottom - workTop - outerH) / 2);
                    } else {
                        x = y = descriptor.decorated() ? Integer.MIN_VALUE : 0;
                    }
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    x = Math.round(explicit.logicalOrigin().x() * scale);
                    y = Math.round(explicit.logicalOrigin().y() * scale);
                }
            }
            return loop.createHandle(0, style, descriptor.title(), x, y, outerW, outerH, NULL);
        }
    }

    /// Queries the effective DPI of the target monitor, falling back to system DPI.
    private static int monitorDpi(MemorySegment monitor, Arena temp, int fallbackDpi) {
        if (monitor.address() != 0 && GetDpiForMonitor.available()) {
            var dpiX = temp.allocate(JAVA_INT);
            var dpiY = temp.allocate(JAVA_INT);
            if (GetDpiForMonitor.number(monitor, 0, dpiX, dpiY) == 0) {
                int value = dpiX.get(JAVA_INT, 0);
                if (value > 0) return value;
            }
        }
        return fallbackDpi;
    }

    /// Sets the native caption.
    @Override
    public void setTitle(String title) {
        requireLive();
        try (var temp = Arena.ofConfined()) {
            SetWindowTextW.check(hwnd, temp.allocateFrom(title, StandardCharsets.UTF_16LE));
        }
    }

    /// Showing the owner also reveals pending popups without activating them.
    @Override
    public void setVisible(boolean visible) {
        requireLive();
        ShowWindow.number(hwnd, visible ? 5 : 0);
        if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
            transition(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
        }
        if (visible) notifySlots();
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) {
            ShowWindow.number(popup.hwnd, visible ? 4 : 0);
            if (popup.lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                popup.transition(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
            }
        }
    }

    /// Closes owned popups whenever the top-level window moves so screen-space anchors never drift.
    @Override
    void onMoved() {
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) popup.close();
        notifySlots();
    }

    /// Opens a tool window at the requested logical anchor.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        requireLive();
        return new Win32PopupSurface(this, anchor, logicalSize);
    }

    /// Closes owned HWNDs while their owner is still valid.
    @Override
    void detachOwned() {
        destroyChild();
        for (var slot : java.util.List.copyOf(slots)) slot.close();
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) popup.close();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<Win32NativeViewSlot> slots = new java.util.HashSet<>();

    /// Ensures the top-level window clips child HWNDs when painting.
    private void ensureClipChildren() {
        int style = GetWindowLongW.number(hwnd, -16);
        if ((style & 0x02000000) == 0) SetWindowLongW.number(hwnd, -16, style | 0x02000000);
    }

    /// Keeps the swapchain presentation child behind all native view slots.
    private void keepRenderChildBehind() {
        var target = renderHwnd;
        if (target != null) SetWindowPos.check(target, MemorySegment.ofAddress(1), 0, 0, 0, 0, 0x13);
    }

    /// Notifies live native view slots that host window position or visibility changed.
    void notifySlots() {
        for (var slot : java.util.List.copyOf(slots)) slot.notifyParentChanged();
    }

    /// Platform container type.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.WIN32_HWND; }
    /// Borrowed parent identifier.
    @Override public long parentNativeHandle() { return hwnd.address(); }
    /// Creates a hidden child.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        loop.checkOwner();
        var slot = new Win32NativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class Win32NativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.WIN32_HWND; }
        /// Child window.
        private final MemorySegment child;
        /// Creates the initially hidden child above any presentation surface.
        Win32NativeViewSlot(NativeViewSlotConfig config) {
            super(slot -> slots.remove((Win32NativeViewSlot) slot));
            ensureClipChildren();
            child = loop.createHandle(0, 0x46000000, config.label(), 0, 0, 0, 0, hwnd);
            // CreateWindowExW appends WS_CHILD windows at the bottom, which would hide slots behind renderHwnd.
            SetWindowPos.check(child, NULL, 0, 0, 0, 0, 0x13);
            keepRenderChildBehind();
        }
        /// Replays committed placement when host position or visibility changes.
        void notifyParentChanged() { replayPlacement(); }
        /// Borrowed HWND.
        @Override public long nativeHandle() { return child.address(); }
        /// Applies a client-relative region before exposing the child.
        @Override protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            if (!p.visible() || p.occludedByModal() || c.isEmpty()) {
                ShowWindow.number(child, 0);
                return;
            }
            SetWindowPos.check(child, NULL, b.x(), b.y(), b.width(), b.height(), 0x14);
            var region = c.equals(b) ? NULL : CreateRectRgn.pointer(c.x() - b.x(), c.y() - b.y(),
                    c.right() - b.x(), c.bottom() - b.y());
            if ((!c.equals(b) && region.address() == 0) || SetWindowRgn.number(child, region, 1) == 0) {
                if (region.address() != 0) DeleteObject.number(region);
                ShowWindow.number(child, 0);
                throw new IllegalStateException("Cannot clip native view");
            }
            ShowWindow.number(child, 8);
        }
        /// Adds the same modifier snapshot used for ordinary host keyboard events.
        @Override public boolean preempt(HostKeyEvent event) {
            return super.preempt(new HostKeyEvent(event.action(), event.virtualKeyCode(), event.scanCode(), event.text(),
                    event.modifiersMask() | input.modifiers(), event.timestampNanos()));
        }
        /// Gives the child focus.
        @Override protected void focus() { SetFocus.pointer(child); }
        /// Destroys the child HWND.
        @Override protected void destroySlot() { DestroyWindow.number(child); }
    }

    /// Optional presentation child, requested before the first flip-model frame for switchable windows.
    private volatile @Nullable MemorySegment renderHwnd;
    /// A render worker may need the waiting platform thread to replace its child.
    private volatile @Nullable FutureTask<Boolean> pendingReset;

    @Override MemorySegment presentationHandle() {
        var child = renderHwnd;
        return child == null ? hwnd : child;
    }

    /// Dispatches sent messages required by DXGI without consuming posted input or paint.
    @Override public void servicePresentationRequests() {
        loop.checkOwner();
        var request = pendingReset;
        if (request != null) request.run();
        try (var arena = Arena.ofConfined()) {
            PeekMessageW.exactInt(arena.allocate(48, 8), NULL, 0, 0, 0);
        }
    }

    @Override public boolean resetPresentationSurface() {
        if (loop.isPlatformThread()) return replaceChild();
        var task = new FutureTask<>(this::replaceChild);
        pendingReset = task;
        boolean interrupted = false;
        try {
            loop.post(task);
            while (true) {
                try {
                    return task.get();
                } catch (InterruptedException ignored) {
                    interrupted = true;
                } catch (CancellationException cancelled) {
                    return false;
                } catch (java.util.concurrent.ExecutionException failure) {
                    throw new IllegalStateException("Cannot replace presentation window", failure.getCause());
                }
            }
        } catch (IllegalStateException closedHost) {
            if (loop.isClosed()) return false;
            throw closedHost;
        } finally {
            pendingReset = null;
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    /// Places the target behind native controls and preserves the parent input route.
    private boolean replaceChild() {
        requireLive();
        ensureClipChildren();
        presenter.hibernate();
        var size = metrics().physicalSize();
        var child = loop.createHandle(0, 0x54000000, "", 0, 0, size.width(), size.height(), hwnd);
        try {
            SetWindowPos.check(child, MemorySegment.ofAddress(1), 0, 0, 0, 0, 0x13);
            destroyChild();
        } catch (Throwable failure) {
            DestroyWindow.number(child);
            throw failure;
        }
        renderHwnd = child;
        loop.renderChildren.put(child.address(), this);
        return true;
    }

    /// Tracks the actual client extent after DPI and size changes while staying behind native slots.
    void resizeChild() {
        var child = renderHwnd;
        if (child == null) return;
        var size = metrics().physicalSize();
        SetWindowPos.check(child, MemorySegment.ofAddress(1), 0, 0, size.width(), size.height(), 0x10);
    }

    /// Detaches the child before releasing the owning HWND.
    private void destroyChild() {
        var child = renderHwnd;
        if (child == null) return;
        loop.renderChildren.remove(child.address());
        renderHwnd = null;
        DestroyWindow.check(child);
    }
}
