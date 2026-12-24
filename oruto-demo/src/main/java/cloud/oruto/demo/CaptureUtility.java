package cloud.oruto.demo;
import cloud.oruto.widgets.ToastController;
import cloud.oruto.widgets.ToastRequest;

import cloud.oruto.core.input.InputModality;
import cloud.oruto.spi.controller.*;
import org.jetbrains.annotations.*;
import cloud.oruto.base.color.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.*;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.*;
import cloud.oruto.image.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.spi.capture.*;
import cloud.oruto.spi.clipboard.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.resource.*;
import cloud.oruto.spi.shortcut.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.spi.tray.*;
import cloud.oruto.text.TextDirection;
import cloud.oruto.widgets.*;
import java.lang.foreign.*;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Function;

/// In-memory captures shared by the studio and an independently pinned preview.
@NotNullByDefault
final class CaptureUtility implements ImageResourceResolver, AutoCloseable {
    /// Last active input family.
    private final Signal<InputModality> inputMode = Signal.of(InputModality.MOUSE_KEYBOARD);
    /// Device-dependent prompt layout.
    private final Signal<ControllerGlyphStyle> glyphs = Signal.of(ControllerGlyphStyle.GENERIC);
    /// Connected gamepads for live diagnostics.
    private final Signal<@Unmodifiable List<ControllerInfo>> controllers = Signal.of(List.of());

    /// Resolves the active translation for retained desktop state.
    private final StudioState state;
    /// Desktop services.
    private final PlatformHost host;
    /// Studio window.
    private final WindowSurface window;
    /// Shared font collection.
    private final DemoFonts fonts;
    /// Studio resource lifetime.
    private final ResourceLifecycleTracker tracker;
    /// Prevents unattended registration or capture.
    private final boolean interactive;
    /// Live topology, when supported.
    private final @Nullable DisplayTopologyCapability displays;
    /// Status line.
    private final Signal<Function<StudioMessages, String>> status = Signal.of(StudioMessages::deskCaptureDescription);
    /// Live display labels.
    private final Signal<@Unmodifiable List<DisplayInfo>> monitors = Signal.of(List.of());
    /// Preview slot for the current tab.
    private @Nullable Box preview;
    /// Most recent immutable snapshot.
    private volatile @Nullable Snapshot current;
    /// Reactive readiness flag driving the status badge.
    private final Signal<Boolean> hasSnapshot = Signal.of(false);
    /// Scenes retain older snapshots until the last presentation lease expires.
    private final ConcurrentMap<ImageResourceId, ImageView> images = new ConcurrentHashMap<>();
    /// Unique texture identities.
    private long sequence;
    /// Highlight visibility.
    private boolean marked;
    /// Only one pending OS authorization.
    private boolean capturing;
    /// Secondary session.
    private @Nullable WindowHostSession pin;
    /// Notification area ownership.
    private @Nullable TrayHandle tray;
    /// Optional user-initiated registration.
    private @Nullable GlobalShortcutHandle shortcut;
    /// Pending shortcut authorization.
    private boolean registering;
    /// Lifetime guard for async completions.
    private volatile boolean closed;
    /// Reveals captures triggered outside the card.
    private Runnable selectTab=()->{};
    /// Main session.
    private @Nullable WindowHostSession owner;
    /// Screenshot encoding executor.
    private @Nullable Executor jobs;

    /// Keeps captured images off disk.
    CaptureUtility(PlatformHost host, WindowSurface window, DemoFonts fonts, ResourceLifecycleTracker tracker,
                   boolean interactive, StudioState state) {
        this.state = state;
        this.host=host;
        this.window=window;
        this.fonts=fonts;
        this.tracker=tracker;
        this.interactive=interactive;
        displays=host.queryCapability(DisplayTopologyCapability.class);
    }

    /// Listens once per host, independent of tab mount state.
    void attach(WindowHostSession session,Executor jobs,Runnable selectTab) {
        this.selectTab=selectTab;
        this.owner=session;
        power.set(session.systemPowerState());
        session.setPowerStateListener(power::set);
        session.observeClipboardChanges(clipboardCount::inc);
        controllers.set(session.connectedControllers());
        session.setInputModalityListener(mode -> {
            inputMode.set(mode);
            glyphs.set(session.controllerGlyphStyle());
        });
        session.setControllerListener(new ControllerListener() {
            /// Refreshes the list when a device arrives.
            @Override public void onConnected(ControllerInfo info) { controllers.set(session.connectedControllers()); }
            /// Retires unavailable motors.
            @Override public void onDisconnected(long id) { controllers.set(session.connectedControllers()); }
        });
        this.jobs=jobs;
        if (displays!=null) {
            updateMonitors();
            displays.setListener(() -> post(this::updateMonitors));
        }
    }

    /// Publishes asynchronous changes through the mounted runtime.
    private void post(Runnable action) {
        if (closed) return;
        host.eventLoop().post(() -> {
            if (closed || owner==null || owner.runtime().root()==null) return;
            owner.runtime().root().environment().get(Environment.UI_EXECUTOR).execute(() -> {
                if (!closed) action.run();
            });
        });
    }

    /// Retains the latest host topology independently of the selected language.
    private void updateMonitors() {
        if (displays != null) monitors.set(displays.displays());
    }

    /// Summarizes connected screens in desktop points.
    private String describeMonitors() {
        var messages = state.messages();
        var screens = monitors.get();
        if (screens.isEmpty()) return messages.deskNoDisplays();
        return screens.stream().map(d -> d.name() + (d.primary() ? "  [" + messages.deskPrimary() + "]" : "")
                + "   " + Math.round(d.logicalBounds().width()) + " × " + Math.round(d.logicalBounds().height())
                + "   " + d.scaleFactor() + "×").collect(java.util.stream.Collectors.joining("\n"));
    }

    /// Builds the Desktop & System page without requesting screen access or global keys.
    Widget card() {
        var messages = state.messages();
        preview = Box.create().size(320, 200);
        refresh();
        var captureCard = StudioComponents.card(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(messages.deskSnapshotTitle(),
                        messages.deskSnapshotDetails(),
                        cloud.oruto.core.component.Switch.of(hasSnapshot, ready -> StudioComponents.staticBadge(
                                ready ? messages.deskSnapshotReady() : messages.deskEmpty(),
                                ready ? StudioComponents.BadgeTone.POSITIVE : StudioComponents.BadgeTone.NEUTRAL))),
                Row.create().gap(20).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        preview,
                        FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(10)
                                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                cloud.oruto.widgets.ActionButton.of(messages.deskCaptureRegion(), this::capture)
                                        .variant(cloud.oruto.widgets.theme.ControlVariant.ACCENT),
                                ToggleSwitch.of(messages.deskHighlight(), marked).onChange(value -> {
                                    marked = value;
                                    refresh();
                                }),
                                cloud.oruto.widgets.ActionButton.of(messages.deskCopyPng(), this::copy)
                                        .variant(cloud.oruto.widgets.theme.ControlVariant.SECONDARY)
                                        .controlStyle(cloud.oruto.widgets.theme.ControlStyle.OUTLINE),
                                cloud.oruto.widgets.ActionButton.of(messages.deskPin(), this::pin)
                                        .variant(cloud.oruto.widgets.theme.ControlVariant.SECONDARY)
                                        .controlStyle(cloud.oruto.widgets.theme.ControlStyle.OUTLINE)))),
                StudioComponents.subtleCard(TextWidget.bind(() -> status.get().apply(state.messages())).maxLines(2).style(s -> s.fontSize(12.5f)))));

        var lifecycleCard = StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(messages.deskLifecycleTitle(),
                        messages.deskLifecycleDetails(), null),
                StudioComponents.subtleCard(TextWidget.bind(this::describeMonitors).maxLines(4).style(s -> s.fontSize(12.5f))),
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        cloud.oruto.widgets.ActionButton.of(messages.deskHide(), this::hide)
                                .variant(cloud.oruto.widgets.theme.ControlVariant.SECONDARY)
                                .controlStyle(cloud.oruto.widgets.theme.ControlStyle.OUTLINE),
                        cloud.oruto.widgets.ActionButton.of(messages.deskToggleHotkey(), this::toggleShortcut)
                                .variant(cloud.oruto.widgets.theme.ControlVariant.SECONDARY)
                                .controlStyle(cloud.oruto.widgets.theme.ControlStyle.OUTLINE))));

        return Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(captureCard, lifecycleCard, desktopServices());
    }

    /// A new widget records each annotation state as a vector overlay.
    private void refresh() {
        if (preview == null) return;
        @Nullable var shot = current;
        if (shot == null) {
            var empty = Box.create().size(320, 200).child(
                    Stack.create().alignment(Alignment.CENTER).children(
                            Flex.create(FlexDirection.BLOCK).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                    TextWidget.of(state.messages().deskEmptyTitle()).style(s -> s.fontSize(13f).fontWeight(600)),
                                    TextWidget.of(state.messages().deskEmptyDetails()).style(s -> s.fontSize(11.5f)))));
            empty.style(s -> s.rounded(12).borderWidth(1)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                            cloud.oruto.widgets.theme.Theme.from(empty.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () ->
                            cloud.oruto.widgets.theme.Theme.from(empty.environment()).palette().border()));
            preview.child(empty);
        } else {
            preview.child(new Picture(shot.id(), marked));
        }
    }

    /// Resolves retained snapshots for native and mirror presenters.
    @Override public @Nullable ImageView resolve(ImageResourceId id) {
        return images.get(id);
    }

    /// Copies the native lease once before releasing its OS memory.
    @NotNullByDefault
    private record Snapshot(ImageResourceId id,ImageView view,byte @Unmodifiable [] png) {}

    /// Encodes a straight-alpha snapshot for the clipboard.
    private static byte[] encode(ImageView image) {
        var format=image.pixelFormat()==CpuPixelFormat.BGRA8_UNORM ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
        try (var pixels=PixelBuffer.wrapBorrowed(image.segment(),image.width(),image.height(),image.strideBytes(),
                format,AlphaMode.STRAIGHT,ColorSpace.SRGB)) {
            return ImageCodecRegistry.withBuiltins().encodeToBytes(ImageFormat.PNG,pixels,EncodeOptions.defaults());
        }
    }

    /// Converts the capture on a worker and closes its lease even on encoder failure.
    private static @Nullable Snapshot snapshot(ImageResourceId id,@Nullable CapturedFrame frame) {
        if (frame==null) return null;
        try (frame) {
            var bytes=frame.pixels().toArray(ValueLayout.JAVA_BYTE);
            var view=new ImageView(MemorySegment.ofArray(bytes),frame.width(),frame.height(),frame.strideBytes(),
                    frame.bgraOrder()?CpuPixelFormat.BGRA8_UNORM:CpuPixelFormat.RGBA8_UNORM,CpuAlphaMode.STRAIGHT,ColorSpace.SRGB);
            return new Snapshot(id,view,encode(view));
        }
    }

    /// Exercises the real preview and PNG paths without desktop access.
    void checkPreview() {
        if (interactive) throw new IllegalStateException("Expected smoke mode");
        var frame=CapturedFrame.allocate(320,200,true,1);
        frame.pixels().fill((byte)255);
        var shot=Objects.requireNonNull(snapshot(new ImageResourceId(++sequence),frame));
        if (frame.pixels().scope().isAlive() || annotated(shot.view()).length==0)
            throw new IllegalStateException("Invalid screenshot preview");
        marked=true;
        publish(shot);
    }

    /// Pins the new image before retiring the old scene's reference.
    private void publish(Snapshot shot) {
        @Nullable var previous=current;
        var id = shot.id();
        images.put(id, shot.view());
        tracker.registerBorrowed(ResourceKey.of(id), () -> images.remove(id));
        tracker.pin(ResourceKey.of(shot.id()));
        current=shot;
        hasSnapshot.set(true);
        if (previous!=null) tracker.unpin(ResourceKey.of(previous.id()));
        tracker.collectReclaimable();
        refresh();
    }

    /// Captures only after an explicit command.
    private void capture() { capture(false); }

    /// Waits for the desktop pixels before restoring a hidden window.
    private void capture(boolean restore) {
        if (!interactive || capturing || closed) return;
        @Nullable var service=host.queryCapability(ScreenCaptureCapability.class);
        if (service==null || displays==null || displays.displays().isEmpty()) {
            if (restore) show();
            status.set(StudioMessages::deskNoCapture);
            return;
        }
        var display=displays.displays().stream().filter(DisplayInfo::primary).findFirst().orElse(displays.displays().getFirst());
        var bounds=display.logicalBounds();
        var id=new ImageResourceId(++sequence);
        status.set(StudioMessages::deskCapturing);
        capturing=true;
        var result=new CompletableFuture<@Nullable Snapshot>();
        result.whenComplete((shot,error) -> post(() -> {
            capturing=false;
            if (restore) { selectTab.run(); show(); }
            if (error!=null || shot==null) { status.set(StudioMessages::deskCaptureDenied); return; }
            publish(shot);
            String dimensions = shot.view().width() + " × " + shot.view().height();
            status.set(m -> m.deskCaptured(dimensions));
        }));
        try {
            service.captureRegion(new Rect(bounds.x(),bounds.y(),320,200)).whenComplete((frame,error)->{
                if (frame==null) { result.complete(null); return; }
                try {
                    Objects.requireNonNull(jobs).execute(()->{
                        try { result.complete(snapshot(id,frame)); }
                        catch (RuntimeException failure) { result.completeExceptionally(failure); }
                    });
                } catch (RejectedExecutionException stopped) {
                    frame.close();
                    result.complete(null);
                }
            });
        } catch (RuntimeException failure) { result.completeExceptionally(failure); }
    }

    /// Flattens the same two-point highlight into a disposable clipboard copy.
    private static byte[] annotated(ImageView view) {
        var bytes=view.segment().toArray(ValueLayout.JAVA_BYTE);
        for (int y=0;y<view.height();y++) for (int x=0;x<view.width();x++) {
            double dx=Math.abs((x+0.5)*320/view.width()-160);
            double dy=Math.abs((y+0.5)*200/view.height()-100);
            if (dx>105 || dy>59 || dx<103 && dy<57) continue;
            int p=y*view.strideBytes()+x*4;
            boolean bgra=view.pixelFormat()==CpuPixelFormat.BGRA8_UNORM;
            bytes[p]=(byte)(bgra?0:255);
            bytes[p+1]=(byte)178;
            bytes[p+2]=(byte)(bgra?255:0);
            bytes[p+3]=(byte)255;
        }
        return encode(new ImageView(MemorySegment.ofArray(bytes),view.width(),view.height(),view.strideBytes(),
                view.pixelFormat(),view.alphaMode(),view.colorSpace()));
    }

    /// Writes only when the user selects Copy.
    private void copy() {
        @Nullable var shot=current;
        @Nullable var board=host.queryCapability(ClipboardCapability.class);
        if (shot == null) { status.set(StudioMessages::deskNeedCopy); return; }
        if (board == null) { status.set(StudioMessages::deskNoClipboard); return; }
        try {
            board.write(DataTransfer.builder().putBytes(DataTransfer.IMAGE_PNG,
                    marked?annotated(shot.view()):shot.png()).build());
            status.set(StudioMessages::deskCopied);
            notifications.show(ToastRequest.success(state.messages().deskCopied()));
        } catch (RuntimeException error) { status.set(StudioMessages::deskNoClipboard); }
    }

    /// The pin owns a separate resource ledger, preserving its image across new captures.
    private void pin() {
        @Nullable var shot=current;
        if (shot==null) { status.set(StudioMessages::deskNeedPin); return; }
        closePin();
        var messages = state.messages();
        var target = host.createWindow(new WindowDescriptor(messages.deskPinnedTitle(), new Size(320, 248), false, false));
        var ledger = new ResourceLifecycleTracker();
        var chain = fonts.chain(messages.locale());
        for (var font:chain.entries()) ledger.registerBorrowed(ResourceKey.of(font.id()),()->{});
        ledger.registerBorrowed(ResourceKey.of(shot.id()),()->{});
        var cpu=new CpuSurfacePresenter(fonts.resources(id -> id.equals(shot.id())?shot.view():null));
        var session=new WindowHostSession(host,target,new UiRuntime(),cpu::present,ledger,RenderThreadingMode.INLINE);
        pin=session;
        try {
            @Nullable var overlay=target.queryCapability(OverlayCapability.class);
            if (overlay!=null) overlay.setAlwaysOnTop(true);
            @Nullable var placement=target.queryCapability(WindowPlacementCapability.class);
            if (placement!=null && displays!=null && !displays.displays().isEmpty()) {
                var work=displays.displays().stream().filter(DisplayInfo::primary).findFirst()
                        .orElse(displays.displays().getFirst()).logicalWorkArea();
                placement.setScreenBounds(new Rect(work.maxX()-344,work.y()+24,320,248));
            }
            session.setCloseHandler(this::closePin);
            session.setBackgroundColor(Color.WHITE);
            session.mount(Column.create().gap(6).children(new Picture(shot.id(),marked),
                    ActionButton.of(messages.deskClose(),()->host.eventLoop().post(this::closePin))),
                    Environment.empty().with(TextWidget.FONTS, chain)
                            .with(Environment.LOCALE, messages.locale())
                            .with(Environment.TEXT_DIRECTION, messages.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR));
            target.setVisible(true);
            status.set(StudioMessages::deskPinned);
        } catch (RuntimeException failure) { closePin(); status.set(StudioMessages::deskNoPin); }
    }

    /// Closes the old pin before replacing it.
    private void closePin() {
        @Nullable var previous=pin;
        pin=null;
        if (previous!=null) previous.close();
    }

    /// User-triggered optional capture key.
    private void toggleShortcut() {
        if (!interactive || registering) return;
        if (shortcut!=null && shortcut.isActive()) {
            shortcut.close();
            shortcut=null;
            status.set(StudioMessages::deskHotkeyReleased);
            return;
        }
        @Nullable var service=host.queryCapability(GlobalShortcutCapability.class);
        if (service==null) { status.set(StudioMessages::deskNoHotkeys); return; }
        registering=true;
        status.set(StudioMessages::deskHotkeyRequest);
        service.registerShortcut(new GlobalShortcut("capture",state.messages().deskHotkeyLabel(),6,ShortcutKey.F9),this::showAndCapture)
                .whenComplete((key,error)->{
                    if (closed) {
                        if (key!=null) key.close();
                        return;
                    }
                    post(()->{
                        registering=false;
                        if (closed) {
                            if (key!=null) key.close();
                            return;
                        }
                        shortcut=key;
                        status.set(key == null ? StudioMessages::deskHotkeyDenied : StudioMessages::deskHotkeyActive);
                    });
                });
    }

    /// A small transparent badge with a teal ring.
    static TrayIconImage badge() {
        byte[] rgba=new byte[16*16*4];
        for (int y=0;y<16;y++) for (int x=0;x<16;x++) {
            int n=(2*x-15)*(2*x-15)+(2*y-15)*(2*y-15);
            if (n>225) continue;
            int p=(y*16+x)*4;
            rgba[p]=(byte)(n<49?19:22);
            rgba[p+1]=(byte)(n<49?34:207);
            rgba[p+2]=(byte)(n<49?61:178);
            rgba[p+3]=(byte)255;
        }
        return new TrayIconImage(16,16,rgba);
    }

    /// Never hide the last window before a shell accepts the icon.
    private void hide() {
        if (!interactive) return;
        @Nullable var service=host.queryCapability(TrayCapability.class);
        @Nullable var lifecycle=window.queryCapability(HibernationCapability.class);
        if (service==null || lifecycle==null) { status.set(StudioMessages::deskNoTray); return; }
        if (tray!=null || capturing) return;
        var spec=new TrayIconSpec("oruto","Oruto Studio",badge(),List.of(
                new TrayMenuItem.Action("show",state.messages().deskShow(),true,null,this::show),
                new TrayMenuItem.Action("capture",state.messages().deskCapture(),true,null,this::showAndCapture),
                new TrayMenuItem.Separator(),
                new TrayMenuItem.Action("quit",state.messages().deskQuit(),true,null,host.eventLoop()::requestExit)),this::show);
        TrayHandle handle;
        try { handle=service.createTrayIcon(spec); }
        catch (RuntimeException failure) { status.set(StudioMessages::deskTrayError); return; }
        tray=handle;
        status.set(StudioMessages::deskTrayWait);
        handle.ready().whenComplete((ready,error)->host.eventLoop().post(()->{
            if (closed || tray!=handle) return;
            if (!Boolean.TRUE.equals(ready)) {
                handle.close();
                tray=null;
                post(()->status.set(StudioMessages::deskTrayUnavailable));
                return;
            }
            window.setVisible(false);
            lifecycle.hibernate();
        }));
    }

    /// Restores the main session before removing its recovery command.
    private void show() {
        if (closed) return;
        @Nullable var lifecycle=window.queryCapability(HibernationCapability.class);
        if (lifecycle!=null) lifecycle.resume();
        window.setVisible(true);
        if (tray!=null) { tray.close(); tray=null; post(()->status.set(StudioMessages::deskRestored)); }
    }

    /// Captures before restoring a hidden window.
    private void showAndCapture() {
        post(()->capture(true));
    }

    /// Releases user registrations before closing the platform host.
    @Override public void close() {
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

    /// Immutable preview with an optional logical vector outline.
    @NotNullByDefault
    private static final class Picture extends Widget implements OverlayPainter {
        /// Image resource.
        final ImageResourceId id;
        /// Highlight state.
        final boolean marked;
        /// Snapshots the preview.
        Picture(ImageResourceId id,boolean marked) { this.id=id; this.marked=marked; }
        /// Fixed logical preview size.
        @Override public LayoutMetrics measure(LayoutContext cx,BoxConstraints limits) {
            var size=limits.constrain(new Size(320,200));
            return LayoutMetrics.of(size.width(),size.height());
        }
        /// Draws the native image and the highlight as separate operations.
        @Override public void paintOverlay(Canvas canvas,Rect area) {
            canvas.drawImage(id,new Rect(0,0,320,200));
            if (marked) canvas.strokeRoundedRect(RoundedRect.of(56,42,208,116,0),2,Brush.solid(Color.argb8(0xffffb200)));
        }
    }

    /// Power readout shared across tab remounts.
    private final Signal<SystemPowerState> power = Signal.of(SystemPowerState.UNKNOWN);
    /// Number of platform notifications during this session.
    private final cloud.oruto.base.reactive.IntSignal clipboardCount = Signal.ofInt(0);

    /// Human-readable energy status.
    private String describePower() {
        var messages = state.messages();
        var snapshot = power.get();
        String source = switch (snapshot.powerSource()) {
            case AC_LINE -> messages.deskAc();
            case BATTERY -> messages.deskBattery();
            case NO_BATTERY -> messages.deskNoBattery();
            case UNKNOWN -> messages.deskUnknown();
        };
        return source + (snapshot.batteryPercent() < 0 ? "" : " " + snapshot.batteryPercent() + "%")
                + (snapshot.charging() ? " · " + messages.deskCharging() : "")
                + (snapshot.powerSaver() ? " · " + messages.deskSavingPower() : "");
    }

    /// External handlers run only in response to an explicit button action.
    private Widget desktopServices() {
        var messages = state.messages();
        @Nullable var service = host.queryCapability(DesktopLaunchCapability.class);
        var docs = ActionButton.of(messages.deskDocs(), () -> {
            if (service != null) launched(service.openUri(java.net.URI.create("https://github.com/oruto-ui/oruto/tree/main/docs")));
        });
        var reveal = ActionButton.of(messages.deskReveal(), () -> {
            if (service != null) launched(service.revealInFileManager(java.nio.file.Path.of(".")));
        });
        docs.disabled(service == null);
        reveal.disabled(service == null);
        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(messages.deskServicesTitle(),
                        messages.deskServicesDetails(), null),
                Row.create().gap(10).children(
                        StudioComponents.metricTile(messages.deskPower(), this::describePower, StudioComponents.BadgeTone.NEUTRAL),
                        StudioComponents.metricTile(messages.deskClipboard(), () -> String.valueOf(clipboardCount.get()),
                                StudioComponents.BadgeTone.INFORMATIVE),
                        StudioComponents.metricTile(messages.deskControllers(), () -> String.valueOf(controllers.get().size()),
                                StudioComponents.BadgeTone.POSITIVE),
                        StudioComponents.metricTile(messages.deskInput(), () -> switch (inputMode.get()) {
                            case MOUSE_KEYBOARD -> messages.deskMouse();
                            case GAMEPAD -> messages.deskPad();
                            case TOUCH -> messages.deskTouch();
                        },
                                StudioComponents.BadgeTone.ACCENT)),
                Row.create().gap(8).children(docs, reveal,
                        cloud.oruto.core.component.Switch.of(controllers, devices -> {
                            var pad = devices.stream().filter(ControllerInfo::hasRumble).findFirst();
                            return ActionButton.of(messages.deskRumble(), () -> pad.ifPresent(info -> {
                                if (owner == null) return;
                                @Nullable var driver = owner.driverFor(info.id());
                                if (driver != null) driver.setRumble(info.id(), .22f, .4f, 180);
                            })).disabled(pad.isEmpty());
                        }))));
    }

    /// Reports failures after asynchronous desktop requests.
    private void launched(CompletableFuture<Boolean> result) {
        result.whenComplete((ok, error) -> {
            if (error != null || !Boolean.TRUE.equals(ok)) post(() -> status.set(StudioMessages::deskNoLaunch));
        });
    }

    /// Displays controller-specific prompts only during gamepad navigation.
    Widget promptBar() {
        return cloud.oruto.core.component.Show.when(() -> inputMode.get() == InputModality.GAMEPAD, () -> {
            var bar = Box.create().child(TextWidget.bind(this::prompt).style(s -> s.foreground(Color.WHITE)));
            if (state.vertical()) bar.height(136);
            return bar.style(s -> s.bg(Color.argb8(0xff192337)).paddingInline(12).paddingBlock(10));
        });
    }

    /// Localized button names follow the most recently used gamepad.
    private String prompt() {
        var messages = state.messages();
        return switch (glyphs.get()) {
            case PLAYSTATION -> messages.deskPrompt("[×]", "[○]", "[L1/R1]");
            case NINTENDO -> messages.deskPrompt("[B]", "[A]", "[L/R]");
            case STEAM_DECK -> messages.deskPrompt("[A]", "[B]", "[L1/R1]");
            case XBOX -> messages.deskPrompt("[A]", "[B]", "[LB/RB]");
            case GENERIC -> messages.deskPrompt(messages.deskPadSouth(), messages.deskPadEast(), "[L/R]");
        };
    }

    /// Receives successful clipboard notifications.
    ToastController notifications = new ToastController();
}
