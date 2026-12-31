package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.capture.CapturedFrame;
import org.glavo.oruto.spi.capture.ScreenCaptureCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.shortcut.GlobalShortcut;
import org.glavo.oruto.spi.shortcut.GlobalShortcutCapability;
import org.glavo.oruto.spi.shortcut.GlobalShortcutHandle;
import org.glavo.oruto.spi.shortcut.ShortcutKey;
import org.glavo.oruto.spi.surface.HibernationCapability;
import org.glavo.oruto.spi.surface.OverlayCapability;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.spi.tray.TrayCapability;
import org.glavo.oruto.spi.tray.TrayHandle;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.glavo.oruto.spi.tray.TrayIconSpec;
import org.glavo.oruto.spi.tray.TrayMenuItem;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.toast.ToastRequest;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Manages in-memory screen captures, floating pins, tray hibernation, shortcuts, and live host telemetry.
@NotNullByDefault
final class CaptureUtility implements ImageResourceResolver, AutoCloseable {
    /// Immutable snapshot holding copied straight-alpha pixels and cached PNG encoding.
    @NotNullByDefault
    private record Snapshot(ImageResourceId id, SceneImageView view, byte @Unmodifiable [] png) {}

    /// Last active input modality.
    private final Signal<InputModality> inputMode = Signal.of(InputModality.MOUSE_KEYBOARD);
    /// Device-dependent gamepad prompt glyph style.
    private final Signal<ControllerGlyphStyle> glyphs = Signal.of(ControllerGlyphStyle.GENERIC);
    /// Connected gamepads list.
    private final Signal<@Unmodifiable List<ControllerInfo>> controllers = Signal.of(List.of());
    /// Live system power telemetry snapshot.
    private final Signal<SystemPowerState> power = Signal.of(SystemPowerState.UNKNOWN);
    /// Number of clipboard change notifications received during this session.
    private final IntSignal clipboardCount = Signal.ofInt(0);
    /// Shared gallery state used to resolve active localization messages.
    private final GalleryState state;
    /// Owning platform host.
    private final PlatformHost host;
    /// Main gallery window surface.
    private final WindowSurface window;
    /// Shared font collection used by pinned preview windows.
    private final DemoFonts fonts;
    /// Shared resource lifecycle tracker.
    private final ResourceLifecycleTracker tracker;
    /// Guards OS capture, tray, and shortcut registration against unattended smoke runs.
    private final boolean interactive;
    /// Live display topology capability when supported by the host.
    private final @Nullable DisplayTopologyCapability displays;
    /// Reactive status message provider.
    private final Signal<Function<StudioMessages, String>> status = Signal.of(StudioMessages::dkCaptureDesc);
    /// Reactive list of connected displays.
    private final Signal<@Unmodifiable List<DisplayInfo>> monitors = Signal.of(List.of());
    /// Most recent immutable snapshot.
    private volatile @Nullable Snapshot current;
    /// Reactive image ID driving the preview widget in DesktopPage.
    private final Signal<@Nullable ImageResourceId> snapshotId = Signal.of(null);
    /// Reactive flag indicating whether a snapshot is ready.
    private final Signal<Boolean> hasSnapshot = Signal.of(false);
    /// Reactive flag toggling the vector highlight overlay.
    private final BooleanSignal marked = Signal.ofBoolean(false);
    /// Pinned snapshot views kept alive until the last presentation lease ends.
    private final ConcurrentMap<ImageResourceId, SceneImageView> images = new ConcurrentHashMap<>();
    /// Monotonic image resource identifier counter.
    private long sequence;
    /// Prevents concurrent OS capture requests.
    private boolean capturing;
    /// Active floating always-on-top pin window session.
    private @Nullable WindowHostSession pin;
    /// Active system tray icon handle.
    private @Nullable TrayHandle tray;
    /// Active global shortcut registration.
    private @Nullable GlobalShortcutHandle shortcut;
    /// Prevents concurrent global shortcut registrations.
    private boolean registering;
    /// Lifetime guard for asynchronous completions.
    private volatile boolean closed;
    /// Callback bringing DesktopPage to focus when capture finishes from tray or hotkey.
    private Runnable selectTab = () -> {};
    /// Owning window session.
    private @Nullable WindowHostSession owner;
    /// Background executor used for PNG encoding.
    private @Nullable Executor jobs;
    /// Notification queue receiving clipboard success alerts.
    private final ToastController notifications;

    /// Constructs the host utility without initiating any OS requests.
    CaptureUtility(PlatformHost host, WindowSurface window, DemoFonts fonts, ResourceLifecycleTracker tracker,
                   boolean interactive, GalleryState state) {
        this.state = state;
        this.notifications = state.toasts;
        this.host = host;
        this.window = window;
        this.fonts = fonts;
        this.tracker = tracker;
        this.interactive = interactive;
        this.displays = host.queryCapability(DisplayTopologyCapability.class);
    }

    /// Attaches host listeners once per window session, independent of active tab state.
    void attach(WindowHostSession session, Executor jobs, Runnable selectTab) {
        this.selectTab = selectTab;
        this.owner = session;
        this.jobs = jobs;
        power.set(session.systemPowerState());
        session.setPowerStateListener(power::set);
        session.observeClipboardChanges(clipboardCount::inc);
        controllers.set(session.connectedControllers());
        session.setInputModalityListener(mode -> {
            inputMode.set(mode);
            glyphs.set(session.controllerGlyphStyle());
        });
        session.setControllerListener(new ControllerListener() {
            /// Refreshes connected devices when a controller attaches.
            @Override
            public void onConnected(ControllerInfo info) {
                controllers.set(session.connectedControllers());
            }

            /// Refreshes connected devices when a controller detaches.
            @Override
            public void onDisconnected(long id) {
                controllers.set(session.connectedControllers());
            }
        });
        if (displays != null) {
            updateMonitors();
            displays.setListener(() -> post(this::updateMonitors));
        }
    }

    /// Whether the host offers desktop launch and reveal actions.
    boolean supportsLaunch() {
        return host.queryCapability(DesktopLaunchCapability.class) != null;
    }

    /// Whether this window can request a capture from the host.
    boolean supportsCapture() {
        return interactive && displays != null && host.queryCapability(ScreenCaptureCapability.class) != null;
    }

    /// Whether the window can hibernate behind a tray icon.
    boolean supportsTray() {
        return interactive && host.queryCapability(TrayCapability.class) != null
                && window.queryCapability(HibernationCapability.class) != null;
    }

    /// Whether the host accepts global shortcut registrations.
    boolean supportsShortcuts() {
        return interactive && host.queryCapability(GlobalShortcutCapability.class) != null;
    }

    /// Connected display topology signal.
    ReadableSignal<@Unmodifiable List<DisplayInfo>> monitors() { return monitors; }

    /// Live system power snapshot signal.
    ReadableSignal<SystemPowerState> power() { return power; }

    /// Clipboard event counter signal.
    IntSignal clipboardCount() { return clipboardCount; }

    /// Connected gamepads list signal.
    ReadableSignal<@Unmodifiable List<ControllerInfo>> controllers() { return controllers; }

    /// Last observed input modality signal.
    ReadableSignal<InputModality> inputMode() { return inputMode; }

    /// Whether a captured snapshot is currently held in memory.
    ReadableSignal<Boolean> hasSnapshot() { return hasSnapshot; }

    /// Active snapshot image ID signal, or null when empty.
    ReadableSignal<@Nullable ImageResourceId> currentSnapshotId() { return snapshotId; }

    /// Reactive highlight overlay flag.
    BooleanSignal marked() { return marked; }

    /// Current localized status line.
    String status() { return status.get().apply(state.messages()); }

    /// Summarizes connected screens in logical points.
    String describeMonitors() {
        var m = state.messages();
        var screens = monitors.get();
        if (screens.isEmpty()) return m.dkNoDisplays();
        return screens.stream()
                .map(d -> formatDisplayName(d.name()) + (d.primary() ? " [" + m.dkPrimary() + "]" : "")
                        + "  " + Math.round(d.logicalBounds().width()) + " × " + Math.round(d.logicalBounds().height())
                        + "  " + d.scaleFactor() + "×")
                .collect(Collectors.joining("\n"));
    }

    /// Formats raw OS monitor device paths such as Win32 DISPLAY identifiers into readable labels.
    private static String formatDisplayName(String raw) {
        String name = raw.startsWith("\\\\.\\") ? raw.substring(4) : raw;
        if (name.startsWith("DISPLAY") && name.length() > 7) {
            return "Display " + name.substring(7);
        }
        return name;
    }

    /// Formats the current power source, charge level, and energy saver state.
    String describePower() {
        var m = state.messages();
        var snapshot = power.get();
        String source = switch (snapshot.powerSource()) {
            case AC_LINE -> m.dkAc();
            case BATTERY -> m.dkBattery();
            case NO_BATTERY -> m.dkNoBattery();
            case UNKNOWN -> m.dkUnknown();
        };
        return source + (snapshot.batteryPercent() < 0 ? "" : " " + snapshot.batteryPercent() + "%")
                + (snapshot.charging() ? " · " + m.dkCharging() : "")
                + (snapshot.powerSaver() ? " · " + m.dkSavingPower() : "");
    }

    /// Resolves retained snapshot images for native and mirror presenters.
    @Override
    public @Nullable SceneImageView resolve(ImageResourceId id) {
        return images.get(id);
    }

    /// Posts asynchronous updates safely onto the mounted UI executor.
    private void post(Runnable action) {
        if (closed) return;
        host.eventLoop().post(() -> {
            if (closed || owner == null || owner.runtime().root() == null) return;
            owner.runtime().root().environment().get(Environment.UI_EXECUTOR).execute(() -> {
                if (!closed) action.run();
            });
        });
    }

    /// Refreshes the cached display list from the host capability.
    private void updateMonitors() {
        if (displays != null) monitors.set(displays.displays());
    }

    /// Encodes a straight-alpha CPU image view as PNG bytes.
    private static byte[] encode(SceneImageView image) {
        var format = image.pixelFormat() == ScenePixelFormat.BGRA8_UNORM
                ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
        try (var pixels = PixelBuffer.wrapBorrowed(
                image.segment(), image.width(), image.height(), image.strideBytes(),
                format, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            return ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
        }
    }

    /// Copies captured native pixels onto the heap and closes the OS frame lease immediately.
    private static @Nullable Snapshot snapshot(ImageResourceId id, @Nullable CapturedFrame frame) {
        if (frame == null) return null;
        try (frame) {
            byte[] bytes = frame.pixels().toArray(ValueLayout.JAVA_BYTE);
            var view = new SceneImageView(
                    MemorySegment.ofArray(bytes), frame.width(), frame.height(), frame.strideBytes(),
                    frame.bgraOrder() ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            return new Snapshot(id, view, encode(view));
        }
    }

    /// Exercises preview encoding and resource pinning during automated smoke runs.
    void checkPreview() {
        if (interactive) throw new IllegalStateException("Expected smoke mode");
        var frame = CapturedFrame.allocate(320, 200, true, 1);
        frame.pixels().fill((byte) 255);
        var shot = Objects.requireNonNull(snapshot(new ImageResourceId(++sequence), frame));
        if (frame.pixels().scope().isAlive() || annotated(shot.view()).length == 0) {
            throw new IllegalStateException("Invalid screenshot preview");
        }
        marked.set(true);
        publish(shot);
    }

    /// Pins the new capture before unpinning the previous snapshot.
    private void publish(Snapshot shot) {
        @Nullable var previous = current;
        var id = shot.id();
        images.put(id, shot.view());
        tracker.registerBorrowed(ResourceKey.of(id), () -> images.remove(id));
        tracker.pin(ResourceKey.of(id));
        current = shot;
        snapshotId.set(id);
        hasSnapshot.set(true);
        if (previous != null) tracker.unpin(ResourceKey.of(previous.id()));
        tracker.collectReclaimable();
    }

    /// Triggers an interactive region capture from the UI.
    void capture() {
        capture(false);
    }

    /// Captures the top-left 320x200 region of the primary display.
    private void capture(boolean restore) {
        if (!interactive || capturing || closed) return;
        @Nullable var service = host.queryCapability(ScreenCaptureCapability.class);
        if (service == null || displays == null || displays.displays().isEmpty()) {
            if (restore) show();
            status.set(StudioMessages::dkNoCapture);
            return;
        }
        var display = displays.displays().stream()
                .filter(DisplayInfo::primary).findFirst().orElse(displays.displays().getFirst());
        var bounds = display.logicalBounds();
        var id = new ImageResourceId(++sequence);
        status.set(StudioMessages::dkCapturing);
        capturing = true;
        var result = new CompletableFuture<@Nullable Snapshot>();
        result.whenComplete((shot, error) -> post(() -> {
            capturing = false;
            if (restore) {
                selectTab.run();
                show();
            }
            if (error != null || shot == null) {
                status.set(StudioMessages::dkCaptureDenied);
                return;
            }
            publish(shot);
            String dimensions = shot.view().width() + " × " + shot.view().height();
            status.set(m -> m.dkCaptured(dimensions));
        }));
        try {
            service.captureRegion(new Rect(bounds.x(), bounds.y(), 320, 200)).whenComplete((frame, error) -> {
                if (frame == null) {
                    result.complete(null);
                    return;
                }
                try {
                    Objects.requireNonNull(jobs).execute(() -> {
                        try {
                            result.complete(snapshot(id, frame));
                        } catch (RuntimeException failure) {
                            result.completeExceptionally(failure);
                        }
                    });
                } catch (RejectedExecutionException stopped) {
                    frame.close();
                    result.complete(null);
                }
            });
        } catch (RuntimeException failure) {
            result.completeExceptionally(failure);
        }
    }

    /// Renders the amber vector selection rectangle into a disposable PNG copy.
    private static byte[] annotated(SceneImageView view) {
        byte[] bytes = view.segment().toArray(ValueLayout.JAVA_BYTE);
        boolean bgra = view.pixelFormat() == ScenePixelFormat.BGRA8_UNORM;
        for (int y = 0; y < view.height(); y++) {
            for (int x = 0; x < view.width(); x++) {
                double dx = Math.abs((x + 0.5) * 320.0 / view.width() - 160.0);
                double dy = Math.abs((y + 0.5) * 200.0 / view.height() - 100.0);
                if (dx > 105 || dy > 59 || (dx < 103 && dy < 57)) continue;
                int p = y * view.strideBytes() + x * 4;
                bytes[p] = (byte) (bgra ? 0 : 255);
                bytes[p + 1] = (byte) 178;
                bytes[p + 2] = (byte) (bgra ? 255 : 0);
                bytes[p + 3] = (byte) 255;
            }
        }
        return encode(new SceneImageView(MemorySegment.ofArray(bytes), view.width(), view.height(),
                view.strideBytes(), view.pixelFormat(), view.alphaMode(), view.colorSpace()));
    }

    /// Copies the active capture (with optional highlight overlay) as PNG to the clipboard.
    void copy() {
        @Nullable var shot = current;
        @Nullable var board = host.queryCapability(ClipboardCapability.class);
        if (shot == null) {
            status.set(StudioMessages::dkNeedCopy);
            return;
        }
        if (board == null) {
            status.set(StudioMessages::dkNoClipboard);
            return;
        }
        try {
            byte[] png = marked.peek() ? annotated(shot.view()) : shot.png();
            board.write(DataTransfer.builder().putBytes(DataTransfer.IMAGE_PNG, png).build());
            status.set(StudioMessages::dkCopied);
            notifications.show(ToastRequest.success(state.messages().dkCopied()));
        } catch (RuntimeException error) {
            status.set(StudioMessages::dkNoClipboard);
        }
    }

    /// Opens an always-on-top floating window displaying the current capture.
    void pin() {
        @Nullable var shot = current;
        if (shot == null) {
            status.set(StudioMessages::dkNeedPin);
            return;
        }
        closePin();
        var m = state.messages();
        var target = host.createWindow(new WindowDescriptor(m.dkPinnedTitle(), new Size(320, 248), false, false));
        target.setWindowIcon(GalleryIcons.windowIcon());
        var ledger = new ResourceLifecycleTracker();
        var chain = fonts.chain(m.locale());
        for (var font : chain.entries()) ledger.registerBorrowed(ResourceKey.of(font.id()), () -> {});
        ledger.registerBorrowed(ResourceKey.of(shot.id()), () -> {});
        var cpu = new CPUSurfacePresenter(fonts.resources(id -> id.equals(shot.id()) ? shot.view() : null));
        var session = new WindowHostSession(host, target, new UIRuntime(), SurfacePresenter.of(cpu), ledger,
                RenderThreadingMode.INLINE);
        pin = session;
        try {
            @Nullable var overlay = target.queryCapability(OverlayCapability.class);
            if (overlay != null) overlay.setAlwaysOnTop(true);
            @Nullable var placement = target.queryCapability(WindowPlacementCapability.class);
            if (placement != null && displays != null && !displays.displays().isEmpty()) {
                var work = displays.displays().stream()
                        .filter(DisplayInfo::primary).findFirst()
                        .orElse(displays.displays().getFirst()).logicalWorkArea();
                placement.setScreenBounds(new Rect(work.maxX() - 344, work.y() + 24, 320, 248));
            }
            session.setCloseHandler(this::closePin);
            session.setBackgroundColor(Color.WHITE);
            session.mount(ColumnWidget.create().gap(6).children(
                    new Picture(shot.id(), marked.peek()),
                    ActionButtonWidget.of(m.close(), () -> host.eventLoop().post(this::closePin))),
                    Environment.empty().with(TextWidget.FONTS, chain)
                            .with(Environment.LOCALE, m.locale())
                            .with(Environment.TEXT_DIRECTION, m.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR));
            target.setVisible(true);
            status.set(StudioMessages::dkPinned);
        } catch (RuntimeException failure) {
            closePin();
            status.set(StudioMessages::dkNoPin);
        }
    }

    /// Closes any existing floating pin window.
    private void closePin() {
        @Nullable var previous = pin;
        pin = null;
        if (previous != null) previous.close();
    }

    /// Registers or unregisters the optional global Ctrl+Alt+F9 capture shortcut.
    void toggleShortcut() {
        if (!interactive || registering) return;
        if (shortcut != null && shortcut.isActive()) {
            shortcut.close();
            shortcut = null;
            status.set(StudioMessages::dkHotkeyReleased);
            return;
        }
        @Nullable var service = host.queryCapability(GlobalShortcutCapability.class);
        if (service == null) {
            status.set(StudioMessages::dkNoHotkeys);
            return;
        }
        registering = true;
        status.set(StudioMessages::dkHotkeyRequest);
        service.registerShortcut(new GlobalShortcut("capture", state.messages().dkHotkeyLabel(), 6, ShortcutKey.F9),
                        this::showAndCapture)
                .whenComplete((key, error) -> {
                    if (closed) {
                        if (key != null) key.close();
                        return;
                    }
                    post(() -> {
                        registering = false;
                        if (closed) {
                            if (key != null) key.close();
                            return;
                        }
                        shortcut = key;
                        status.set(key == null ? StudioMessages::dkHotkeyDenied : StudioMessages::dkHotkeyActive);
                    });
                });
    }

    /// Hides the window and hibernates GPU resources after the system tray confirms readiness.
    void hideToTray() {
        if (!interactive) return;
        @Nullable var service = host.queryCapability(TrayCapability.class);
        @Nullable var lifecycle = window.queryCapability(HibernationCapability.class);
        if (service == null || lifecycle == null) {
            status.set(StudioMessages::dkNoTray);
            return;
        }
        if (tray != null || capturing) return;
        var m = state.messages();
        var spec = new TrayIconSpec("oruto", "Oruto Gallery", badge(), List.of(
                new TrayMenuItem.Action("show", m.dkShow(), true, null, this::show),
                new TrayMenuItem.Action("capture", m.dkCapture(), true, null, this::showAndCapture),
                new TrayMenuItem.Separator(),
                new TrayMenuItem.Action("quit", m.dkQuit(), true, null, host.eventLoop()::requestExit)),
                this::show);
        TrayHandle handle;
        try {
            handle = service.createTrayIcon(spec);
        } catch (RuntimeException failure) {
            status.set(StudioMessages::dkTrayError);
            return;
        }
        tray = handle;
        status.set(StudioMessages::dkTrayWait);
        handle.ready().whenComplete((ready, error) -> host.eventLoop().post(() -> {
            if (closed || tray != handle) return;
            if (!Boolean.TRUE.equals(ready)) {
                handle.close();
                tray = null;
                post(() -> status.set(StudioMessages::dkTrayUnavailable));
                return;
            }
            window.setVisible(false);
            lifecycle.hibernate();
        }));
    }

    /// Opens the Oruto architecture documentation directory in the system browser.
    void openDocs() {
        @Nullable var service = host.queryCapability(DesktopLaunchCapability.class);
        if (service != null) launched(service.openURI(URI.create("https://github.com/oruto-ui/oruto/tree/main/docs")));
    }

    /// Reveals the working directory in the system file manager.
    void revealWorkingDir() {
        @Nullable var service = host.queryCapability(DesktopLaunchCapability.class);
        if (service != null) launched(service.revealInFileManager(Path.of(".")));
    }

    /// Pulses the first rumble-capable controller briefly.
    void testRumble(ControllerInfo info) {
        if (owner == null) return;
        @Nullable var driver = owner.driverFor(info.id());
        if (driver != null) driver.setRumble(info.id(), 0.22f, 0.40f, 180);
    }

    /// Reports asynchronous shell launch failures.
    private void launched(CompletableFuture<Boolean> result) {
        result.whenComplete((ok, error) -> {
            if (error != null || !Boolean.TRUE.equals(ok)) post(() -> status.set(StudioMessages::dkNoLaunch));
        });
    }

    /// Restores the main window and releases the tray icon.
    private void show() {
        if (closed) return;
        @Nullable var lifecycle = window.queryCapability(HibernationCapability.class);
        if (lifecycle != null) lifecycle.resume();
        window.setVisible(true);
        if (tray != null) {
            tray.close();
            tray = null;
            post(() -> status.set(StudioMessages::dkRestored));
        }
    }

    /// Captures a frame before restoring the main window.
    private void showAndCapture() {
        post(() -> capture(true));
    }

    /// Creates a 16x16 RGBA tray icon badge matching the gallery identity.
    static TrayIconImage badge() {
        byte[] rgba = new byte[16 * 16 * 4];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int dist = (2 * x - 15) * (2 * x - 15) + (2 * y - 15) * (2 * y - 15);
                if (dist > 225) continue;
                int p = (y * 16 + x) * 4;
                rgba[p] = (byte) (dist < 49 ? 20 : 24);
                rgba[p + 1] = (byte) (dist < 49 ? 85 : 210);
                rgba[p + 2] = (byte) (dist < 49 ? 216 : 196);
                rgba[p + 3] = (byte) 255;
            }
        }
        return new TrayIconImage(16, 16, rgba);
    }

    /// Displays controller-specific navigation hints while gamepad input is active.
    org.glavo.oruto.core.component.WidgetSpec promptBar() {
        return org.glavo.oruto.core.widgets.Show.when(() -> inputMode.get() == InputModality.GAMEPAD, () -> {
            var bar = org.glavo.oruto.core.widgets.Box.of(
                    org.glavo.oruto.core.widgets.Text.of(
                            org.glavo.oruto.base.reactive.Signal.computed(this::prompt))
                            .color(Color.WHITE))
                    .background(Color.argb8(0xff192337))
                    .padding(12f, 10f);
            return state.vertical() ? bar.height(136f) : bar;
        });
    }

    /// Formats localized glyph button names for the most recently used gamepad.
    private String prompt() {
        var m = state.messages();
        return switch (glyphs.get()) {
            case PLAYSTATION -> m.dkPrompt("[×]", "[○]", "[L1/R1]");
            case NINTENDO -> m.dkPrompt("[B]", "[A]", "[L/R]");
            case STEAM_DECK -> m.dkPrompt("[A]", "[B]", "[L1/R1]");
            case XBOX -> m.dkPrompt("[A]", "[B]", "[LB/RB]");
            case GENERIC -> m.dkPrompt(m.dkPadSouth(), m.dkPadEast(), "[L/R]");
        };
    }

    /// Releases tray icon, shortcut, floating pin, and pinned snapshot resources.
    @Override
    public void close() {
        closed = true;
        if (displays != null) displays.setListener(null);
        try {
            if (tray != null) tray.close();
        } finally {
            tray = null;
            try {
                if (shortcut != null) shortcut.close();
            } finally {
                shortcut = null;
                try {
                    closePin();
                } finally {
                    if (current != null) tracker.unpin(ResourceKey.of(current.id()));
                    tracker.collectReclaimable();
                }
            }
        }
    }

    /// Immutable 320x200 snapshot preview with optional vector highlight outline.
    @NotNullByDefault
    static final class Picture extends Widget implements OverlayPainter {
        /// Image resource identifier.
        private final ImageResourceId id;
        /// Whether to draw the amber highlight rectangle.
        private final boolean highlight;

        /// Creates a preview painting the given image resource.
        Picture(ImageResourceId id, boolean highlight) {
            this.id = id;
            this.highlight = highlight;
            focusable(false);
        }

        /// Reserves a fixed 320x200 logical frame.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(320f, 200f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the image and optional selection box.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            canvas.drawImage(id, new Rect(0f, 0f, area.width(), area.height()));
            if (highlight) {
                float sx = area.width() / 320f;
                float sy = area.height() / 200f;
                canvas.strokeRoundedRect(RoundedRect.of(56f * sx, 42f * sy, 208f * sx, 116f * sy, 0f),
                        2f, Brush.solid(Color.argb8(0xffffb200)));
            }
        }
    }
}
