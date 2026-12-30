package org.glavo.oruto.example.chat;

import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.chat.ScreenshotCompositor.*;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.example.common.ExamplePresenter;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.capture.CapturedFrame;
import org.glavo.oruto.spi.capture.ScreenCaptureCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.OverlayCapability;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// QQ-style fullscreen screenshot overlay with magnifier loupe, live vector/mosaic annotations, and floating pin windows.
@NotNullByDefault
final class ScreenshotOverlay implements AutoCloseable {
    /// Available annotation palette colors matching familiar QQ/Telegram markup defaults.
    private static final int[] PALETTE = {0xffff3b30, 0xffffcc00, 0xff34c759, 0xff1e88ff, 0xffffffff};
    /// Available stroke widths in logical pixels.
    private static final float[] WIDTHS = {2f, 4f, 7f};

    /// Frozen desktop snapshot backing one active capture session.
    @NotNullByDefault
    private record CaptureSnapshot(byte[] pixels, int width, int height, int stride, boolean bgra,
                                   Rect screenBounds, float scaleX, float scaleY) {}

    /// Action entry rendered inside the floating screenshot toolbar.
    @NotNullByDefault
    private record ToolbarButton(String id, ChatIcons.Icon icon, String tooltip, Rect bounds, boolean active, boolean primary) {}

    /// Host context shared across the main chat window, overlays, and pins.
    private final ExampleAppContext ctx;
    /// Callback delivering a finished screenshot directly into the chat composer/timeline.
    private final Consumer<ExampleImageRegistry.RegisteredImage> onSendImage;
    /// Toast feedback consumer.
    private final Consumer<String> onNotify;
    /// Supplier returning the active localized message bundle.
    private final Supplier<ChatMessages> messages;
    /// Scheduler created lazily on first delayed capture so idle apps spawn zero background threads.
    private @Nullable ScheduledExecutorService delay;
    /// Currently open floating always-on-top pin window sessions.
    private final List<WindowHostSession> pins = new ArrayList<>();
    /// Active fullscreen capture overlay session, or null when idle.
    private @Nullable WindowHostSession overlaySession;
    /// Active presenter backing the fullscreen capture overlay.
    private @Nullable ExamplePresenter overlayPresenter;
    /// Prevents overlapping capture attempts.
    private boolean capturing;
    /// True once the owning chat application begins shutting down.
    private boolean closed;

    /// Creates the screenshot controller bound to the main chat context.
    ScreenshotOverlay(ExampleAppContext ctx, Supplier<ChatMessages> messages,
                      Consumer<ExampleImageRegistry.RegisteredImage> onSendImage,
                      Consumer<String> onNotify) {
        this.ctx = ctx;
        this.messages = messages;
        this.onSendImage = onSendImage;
        this.onNotify = onNotify;
    }

    /// Launches a fullscreen capture session, optionally hiding the main window first.
    void startCapture(boolean hideMainWindow) {
        if (closed || capturing || overlaySession != null) return;
        capturing = true;
        @Nullable var captureCap = ctx.host().queryCapability(ScreenCaptureCapability.class);
        @Nullable var displayCap = ctx.host().queryCapability(DisplayTopologyCapability.class);
        if (captureCap == null || displayCap == null || displayCap.displays().isEmpty()) {
            // Fall back to a synthetic desktop so the entire capture & annotation UX still works on Web/headless.
            int w = 1280;
            int h = 760;
            byte[] pixels = ChatAssets.createSyntheticDesktop(w, h);
            capturing = false;
            openOverlay(new CaptureSnapshot(pixels, w, h, w * 4, false, new Rect(0, 0, w, h), 1f, 1f), false);
            return;
        }
        DisplayInfo display = displayCap.displays().stream()
                .filter(DisplayInfo::primary).findFirst().orElse(displayCap.displays().getFirst());
        Rect bounds = display.logicalBounds();
        boolean restoreMain = hideMainWindow && ctx.interactive();
        if (restoreMain) ctx.window().setVisible(false);
        long waitMs = restoreMain ? 180L : 0L;
        if (waitMs == 0L) {
            try {
                captureCap.captureDisplay(display.displayId()).whenComplete((frame, error) ->
                        ctx.host().eventLoop().post(() -> handleCaptured(frame, error, bounds, restoreMain)));
            } catch (RuntimeException failure) {
                capturing = false;
                if (restoreMain) ctx.window().setVisible(true);
                onNotify.accept(messages.get().toastScreenshotUnavailable());
            }
            return;
        }
        try {
            scheduler().schedule(() -> {
                try {
                    captureCap.captureDisplay(display.displayId()).whenComplete((frame, error) ->
                            ctx.host().eventLoop().post(() -> handleCaptured(frame, error, bounds, restoreMain)));
                } catch (RuntimeException failure) {
                    ctx.host().eventLoop().post(() -> handleCaptured(null, failure, bounds, restoreMain));
                }
            }, waitMs, TimeUnit.MILLISECONDS);
        } catch (RuntimeException failure) {
            capturing = false;
            if (restoreMain) ctx.window().setVisible(true);
            onNotify.accept(messages.get().toastScreenshotUnavailable());
        }
    }

    /// Lazily initializes the daemon scheduler used for delayed captures.
    private ScheduledExecutorService scheduler() {
        var s = delay;
        if (s == null) {
            s = Executors.newSingleThreadScheduledExecutor(r -> {
                var t = new Thread(r, "oruto-chat-capture-delay");
                t.setDaemon(true);
                return t;
            });
            delay = s;
        }
        return s;
    }

    /// Materializes a native display snapshot on the platform thread and opens the annotation overlay.
    private void handleCaptured(@Nullable CapturedFrame frame, @Nullable Throwable error,
                                Rect bounds, boolean restoreMain) {
        capturing = false;
        if (closed) {
            if (frame != null) frame.close();
            return;
        }
        if (error != null || frame == null) {
            if (restoreMain) ctx.window().setVisible(true);
            onNotify.accept(messages.get().toastScreenshotUnavailable());
            return;
        }
        CaptureSnapshot snap;
        try (frame) {
            byte[] bytes = frame.pixels().toArray(ValueLayout.JAVA_BYTE);
            snap = new CaptureSnapshot(bytes, frame.width(), frame.height(), frame.strideBytes(),
                    frame.bgraOrder(), bounds,
                    frame.width() / Math.max(1f, bounds.width()),
                    frame.height() / Math.max(1f, bounds.height()));
        }
        openOverlay(snap, restoreMain);
    }

    /// Opens the borderless always-on-top fullscreen annotation overlay.
    private void openOverlay(CaptureSnapshot snap, boolean restoreMain) {
        closeOverlay(false, restoreMain);
        var m = messages.get();
        var bounds = snap.screenBounds();
        var target = ctx.host().createWindow(new WindowDescriptor(
                m.overlayWindowTitle(), bounds.size(), false, false));
        var ledger = new ResourceLifecycleTracker();
        var bgId = new ImageResourceId(9_000_001L);
        var bgView = new SceneImageView(MemorySegment.ofArray(snap.pixels()), snap.width(), snap.height(),
                snap.stride(), snap.bgra() ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        var activeLocale = ctx.locale().peek();
        var fontChain = ctx.fonts().chain(activeLocale);
        for (var entry : fontChain.entries()) ledger.registerBorrowed(ResourceKey.of(entry.id()), () -> {});
        ledger.registerBorrowed(ResourceKey.of(bgId), () -> {});
        ledger.pin(ResourceKey.of(bgId));
        long atlasBudget = Math.max(48L << 20, (long) snap.width() * snap.height() * 4L + (24L << 20));
        var presenter = ctx.createWindowPresenter(target,
                ctx.fonts().resources(id -> id.equals(bgId) ? bgView : null), atlasBudget);
        overlayPresenter = presenter;
        var session = new WindowHostSession(ctx.host(), target, new UIRuntime(), presenter,
                ledger, RenderThreadingMode.INLINE);
        overlaySession = session;
        try {
            @Nullable var overlay = target.queryCapability(OverlayCapability.class);
            if (overlay != null) overlay.setAlwaysOnTop(true);
            @Nullable var placement = target.queryCapability(WindowPlacementCapability.class);
            if (placement != null) placement.setScreenBounds(bounds);
            session.setCloseHandler(() -> closeOverlay(true, restoreMain));
            session.setBackgroundColor(Color.argb8(0xff0b0f19));
            var stage = new CaptureStage(snap, bgId, restoreMain);
            var env = Environment.empty()
                    .with(TextWidget.FONTS, fontChain)
                    .with(Environment.LOCALE, activeLocale)
                    .with(Environment.TEXT_DIRECTION, ctx.textDirection())
                    .with(Environment.WRITING_MODE, ctx.writingMode());
            session.mount(stage, env);
            target.setVisible(true);
            session.runtime().scheduleAfterCommit(() -> {
                if (stage.isMounted()) {
                    session.runtime().focusManager().requestFocus(
                            new org.glavo.oruto.core.focus.FocusTarget(stage), true);
                }
            });
        } catch (RuntimeException failure) {
            closeOverlay(true, restoreMain);
            onNotify.accept(messages.get().toastScreenshotFailed());
        }
    }

    /// Closes the active capture overlay and optionally restores the main chat window.
    private void closeOverlay(boolean notifyCancel, boolean restoreMain) {
        @Nullable var previous = overlaySession;
        @Nullable var prevPresenter = overlayPresenter;
        overlaySession = null;
        overlayPresenter = null;
        if (previous != null) previous.close();
        if (prevPresenter != null) prevPresenter.close();
        if (restoreMain && !closed) ctx.window().setVisible(true);
        if (notifyCancel) onNotify.accept(messages.get().toastScreenshotCancelled());
    }

    /// Opens an always-on-top borderless floating window displaying any image or screenshot.
    void pinImage(ImageResourceId imageId, int width, int height, String title) {
        pinImage(imageId, width, height, title, false);
    }

    /// Opens a floating pin window, releasing `imageId` on close when `ownsImage` is true.
    private void pinImage(ImageResourceId imageId, int width, int height, String title, boolean ownsImage) {
        byte @Nullable [] png = ctx.images().pngBytes(imageId);
        if (png == null) {
            if (ownsImage) ctx.images().release(imageId);
            return;
        }
        float maxW = 520f;
        float maxH = 380f;
        float ratio = Math.min(1f, Math.min(maxW / Math.max(1, width), maxH / Math.max(1, height)));
        float winW = Math.max(180f, Math.round(width * ratio));
        float winH = Math.max(140f, Math.round(height * ratio));
        var target = ctx.host().createWindow(new WindowDescriptor(title, new Size(winW, winH), false, true));
        var ledger = new ResourceLifecycleTracker();
        var activeLocale = ctx.locale().peek();
        var fontChain = ctx.fonts().chain(activeLocale);
        for (var entry : fontChain.entries()) ledger.registerBorrowed(ResourceKey.of(entry.id()), () -> {});
        ledger.registerBorrowed(ResourceKey.of(imageId), () -> {});
        var presenter = new CPUSurfacePresenter(ctx.fonts().resources(ctx.images()));
        var session = new WindowHostSession(ctx.host(), target, new UIRuntime(), SurfacePresenter.of(presenter),
                ledger, RenderThreadingMode.INLINE);
        pins.add(session);
        Runnable closeThis = () -> {
            if (pins.remove(session)) {
                try {
                    session.close();
                } finally {
                    if (ownsImage) ctx.images().release(imageId);
                }
            }
        };
        try {
            @Nullable var overlay = target.queryCapability(OverlayCapability.class);
            if (overlay != null) overlay.setAlwaysOnTop(true);
            @Nullable var placement = target.queryCapability(WindowPlacementCapability.class);
            @Nullable var displayCap = ctx.host().queryCapability(DisplayTopologyCapability.class);
            if (placement != null && displayCap != null && !displayCap.displays().isEmpty()) {
                var work = displayCap.displays().stream()
                        .filter(DisplayInfo::primary).findFirst()
                        .orElse(displayCap.displays().getFirst()).logicalWorkArea();
                int offset = (pins.size() - 1) * 24;
                placement.setScreenBounds(new Rect(work.maxX() - winW - 36f - offset,
                        work.y() + 48f + offset, winW, winH));
            }
            session.setCloseHandler(closeThis);
            session.setBackgroundColor(Color.argb8(0xff111827));
            var stage = new PinStage(target, imageId, width, height, png, closeThis);
            var env = Environment.empty()
                    .with(TextWidget.FONTS, fontChain)
                    .with(Environment.LOCALE, activeLocale)
                    .with(Environment.TEXT_DIRECTION, ctx.textDirection())
                    .with(Environment.WRITING_MODE, ctx.writingMode());
            session.mount(stage, env);
            target.setVisible(true);
        } catch (RuntimeException failure) {
            closeThis.run();
            onNotify.accept(messages.get().toastPinFailed());
        }
    }

    /// Writes PNG bytes to clipboard if supported by the active platform host.
    private boolean writeClipboardPNG(byte[] png) {
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (board == null) return false;
        try {
            board.write(DataTransfer.builder().putBytes(DataTransfer.IMAGE_PNG, png).build());
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    /// Saves composited PNG bytes using an asynchronous OS save dialog.
    private void savePNGWithDialog(WindowSurface owner, byte[] png, String defaultName, Runnable afterSave) {
        var root = owner.lifecycleState() == org.glavo.oruto.spi.surface.SurfaceLifecycleState.CLOSED
                ? null : ctx.session().runtime().root();
        if (root == null) {
            afterSave.run();
            return;
        }
        @Nullable var dialogs = root.environment().get(Environment.FILE_DIALOG);
        var m = messages.get();
        if (dialogs == null) {
            onNotify.accept(m.toastSaveUnavailable());
            afterSave.run();
            return;
        }
        var filter = new FileFilter(m.dlgFilterPng(), List.of("png"));
        dialogs.showFileDialog(owner, FileDialogRequest.save(m.dlgSaveScreenshot(), defaultName, filter))
                .whenComplete((files, error) -> {
                    if (error != null || files.isEmpty()) {
                        ctx.host().eventLoop().post(afterSave);
                        return;
                    }
                    var path = files.getFirst();
                    ctx.jobs().execute(() -> {
                        boolean ok = false;
                        try {
                            java.nio.file.Files.write(path, png);
                            ok = true;
                        } catch (IOException ignored) {
                            // Report failure toast on the UI thread below.
                        }
                        boolean saved = ok;
                        ctx.host().eventLoop().post(() -> {
                            var active = messages.get();
                            @Nullable var fileName = path.getFileName();
                            onNotify.accept(saved
                                    ? active.toastSaved(fileName == null ? path.toString() : fileName.toString())
                                    : active.toastSaveFailed());
                            afterSave.run();
                        });
                    });
                });
    }

    /// Closes any active overlay, floating pin windows, and background capture scheduler.
    @Override
    public void close() {
        closed = true;
        if (delay != null) {
            delay.shutdownNow();
            delay = null;
        }
        closeOverlay(false, false);
        for (var pin : List.copyOf(pins)) pin.close();
        pins.clear();
    }

    /// Interactive borderless canvas supporting selection, 8-handle resizing, loupe, annotations, and floating toolbar.
    @NotNullByDefault
    private final class CaptureStage extends Widget implements OverlayPainter {
        /// Handle hit-test radius in logical units.
        private static final float HANDLE_HALF = 6f;
        /// Frozen snapshot rendered behind the selection scrim.
        private final CaptureSnapshot snap;
        /// Registered resource ID for the frozen desktop frame.
        private final ImageResourceId bgId;
        /// Whether closing restores the main window.
        private final boolean restoreMain;
        /// Committed annotations drawn inside the crop.
        private final List<Annotation> annotations = new ArrayList<>();
        /// Active annotation tool.
        private Tool tool = Tool.SELECT;
        /// Selected annotation color index in `PALETTE`.
        private int colorIndex;
        /// Selected stroke width index in `WIDTHS`.
        private int widthIndex = 1;
        /// Current logical cursor coordinates.
        private float mouseX;
        private float mouseY;
        /// Active logical selection rectangle, or EMPTY before dragging.
        private Rect selection = Rect.EMPTY;
        /// Current drag mode (0=none, 1=selecting, 2=moving selection, 3=resizing handle, 4=annotating).
        private int dragMode;
        /// Active resize handle bits (1=L, 2=R, 4=T, 8=B).
        private int resizeEdges;
        /// Anchor point where the current drag started.
        private float anchorX;
        private float anchorY;
        /// Snapshot of `selection` captured when move/resize began.
        private Rect startSelection = Rect.EMPTY;
        /// Freehand points accumulated while dragging brush or mosaic.
        private final List<Point> draftPoints = new ArrayList<>();
        /// Current toolbar button layout computed during paint for 1:1 hit testing.
        private List<ToolbarButton> toolbarButtons = List.of();
        /// Current toolbar bounding panel.
        private Rect toolbarBounds = Rect.EMPTY;
        /// Color swatch hit boxes inside the toolbar.
        private final List<Rect> colorBoxes = new ArrayList<>();
        /// Stroke width hit boxes inside the toolbar.
        private final List<Rect> widthBoxes = new ArrayList<>();
        /// Last press timestamp for double-click-to-send inside the selection.
        private long lastClickNanos;
        /// Reusable text shaping engine for overlay labels and cached hint layout.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();
        /// Cached hint banner text matching `cachedHintLayout`.
        private @Nullable String cachedHintText;
        /// Cached writing mode matching `cachedHintLayout`.
        private @Nullable WritingMode cachedHintMode;
        /// Cached base direction matching `cachedHintLayout`.
        private @Nullable TextDirection cachedHintDir;
        /// Cached shaped hint banner layout to avoid re-shaping on every pointer move.
        private @Nullable TextLayoutResult cachedHintLayout;

        /// Configures the fullscreen capture stage.
        CaptureStage(CaptureSnapshot snap, ImageResourceId bgId, boolean restoreMain) {
            this.snap = snap;
            this.bgId = bgId;
            this.restoreMain = restoreMain;
            this.mouseX = snap.screenBounds().width() * 0.5f;
            this.mouseY = snap.screenBounds().height() * 0.5f;
            focusable(true);
            style(s -> s.cursor(CursorShape.CROSSHAIR));
            onPointer(EventPhase.AT_TARGET, this::onPointerEvent);
            onKey(EventPhase.AT_TARGET, this::onKeyEvent);
        }

        /// Fills the entire fullscreen overlay window.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(snap.screenBounds().size());
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Handles selection, resizing, toolbar clicks, annotation drawing, and right-click cancel.
        private void onPointerEvent(org.glavo.oruto.core.input.RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            mouseX = e.x();
            mouseY = e.y();
            if (e.action() == PointerAction.DOWN) {
                if (e.button() == 2) {
                    closeOverlay(true, restoreMain);
                    return;
                }
                if (handleToolbarClick(e.x(), e.y())) {
                    markDirty(DirtyDomain.PAINT);
                    return;
                }
                if (selection.isEmpty()) {
                    dragMode = 1;
                    anchorX = e.x();
                    anchorY = e.y();
                    selection = new Rect(e.x(), e.y(), 0f, 0f);
                } else if (tool != Tool.SELECT && selection.contains(e.x(), e.y())) {
                    dragMode = 4;
                    anchorX = e.x();
                    anchorY = e.y();
                    draftPoints.clear();
                    draftPoints.add(new Point(e.x(), e.y()));
                } else {
                    int edges = hitResizeEdges(selection, e.x(), e.y());
                    if (edges != 0) {
                        dragMode = 3;
                        resizeEdges = edges;
                        anchorX = e.x();
                        anchorY = e.y();
                        startSelection = selection;
                    } else if (selection.contains(e.x(), e.y())) {
                        long now = e.timestampNanos();
                        if (lastClickNanos > 0 && now - lastClickNanos < 380_000_000L) {
                            commitSend();
                            return;
                        }
                        lastClickNanos = now;
                        dragMode = 2;
                        anchorX = e.x();
                        anchorY = e.y();
                        startSelection = selection;
                    } else {
                        annotations.clear();
                        dragMode = 1;
                        anchorX = e.x();
                        anchorY = e.y();
                        selection = new Rect(e.x(), e.y(), 0f, 0f);
                    }
                }
                cx.preventDefault();
                markDirty(DirtyDomain.PAINT);
            } else if (e.action() == PointerAction.MOVE) {
                if (dragMode == 1) {
                    selection = normalize(anchorX, anchorY, e.x(), e.y());
                } else if (dragMode == 2) {
                    float dx = e.x() - anchorX;
                    float dy = e.y() - anchorY;
                    float maxW = snap.screenBounds().width();
                    float maxH = snap.screenBounds().height();
                    float nx = Math.clamp(startSelection.x() + dx, 0f, Math.max(0f, maxW - startSelection.width()));
                    float ny = Math.clamp(startSelection.y() + dy, 0f, Math.max(0f, maxH - startSelection.height()));
                    selection = new Rect(nx, ny, startSelection.width(), startSelection.height());
                } else if (dragMode == 3) {
                    selection = resizeRect(startSelection, resizeEdges, e.x() - anchorX, e.y() - anchorY);
                } else if (dragMode == 4 && (tool == Tool.BRUSH || tool == Tool.MOSAIC)) {
                    draftPoints.add(new Point(e.x(), e.y()));
                }
                if (selection.isEmpty() || dragMode != 0) markDirty(DirtyDomain.PAINT);
            } else if (e.action() == PointerAction.UP) {
                if (dragMode == 4) {
                    commitAnnotation(e.x(), e.y());
                } else if (dragMode == 1 && (selection.width() < 6f || selection.height() < 6f)) {
                    selection = Rect.EMPTY;
                }
                dragMode = 0;
                draftPoints.clear();
                markDirty(DirtyDomain.PAINT);
            }
        }

        /// Handles Escape cancel, Enter send, and Ctrl+Z undo shortcuts.
        private void onKeyEvent(org.glavo.oruto.core.input.RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() == KeyAction.UP) return;
            if (e.physicalKey() == PhysicalKey.ESCAPE) {
                closeOverlay(true, restoreMain);
                cx.preventDefault();
            } else if (e.physicalKey() == PhysicalKey.ENTER && !selection.isEmpty()) {
                commitSend();
                cx.preventDefault();
            } else if (e.physicalKey() == PhysicalKey.Z && (e.modifiersMask() & (KeyEvent.CTRL | KeyEvent.META)) != 0) {
                if (!annotations.isEmpty()) {
                    annotations.removeLast();
                    markDirty(DirtyDomain.PAINT);
                }
                cx.preventDefault();
            }
        }

        /// Checks toolbar action buttons, color swatches, and stroke width selectors.
        private boolean handleToolbarClick(float x, float y) {
            if (selection.isEmpty() || !toolbarBounds.contains(x, y)) return false;
            for (var btn : toolbarButtons) {
                if (!btn.bounds().contains(x, y)) continue;
                switch (btn.id()) {
                    case "rect" -> tool = Tool.RECT;
                    case "ellipse" -> tool = Tool.ELLIPSE;
                    case "arrow" -> tool = Tool.ARROW;
                    case "brush" -> tool = Tool.BRUSH;
                    case "mosaic" -> tool = Tool.MOSAIC;
                    case "undo" -> { if (!annotations.isEmpty()) annotations.removeLast(); }
                    case "pin" -> commitPin();
                    case "save" -> commitSave();
                    case "copy" -> commitCopy();
                    case "cancel" -> closeOverlay(true, restoreMain);
                    case "send" -> commitSend();
                    default -> {}
                }
                return true;
            }
            for (int i = 0; i < colorBoxes.size(); i++) {
                if (colorBoxes.get(i).contains(x, y)) {
                    colorIndex = i;
                    return true;
                }
            }
            for (int i = 0; i < widthBoxes.size(); i++) {
                if (widthBoxes.get(i).contains(x, y)) {
                    widthIndex = i;
                    return true;
                }
            }
            return true;
        }

        /// Appends the completed draft annotation to the immutable history list.
        private void commitAnnotation(float endX, float endY) {
            int argb = PALETTE[colorIndex];
            float sw = WIDTHS[widthIndex];
            switch (tool) {
                case RECT -> {
                    var r = normalize(anchorX, anchorY, endX, endY);
                    if (r.width() >= 2f || r.height() >= 2f) annotations.add(new RectAnnotation(r, argb, sw));
                }
                case ELLIPSE -> {
                    var r = normalize(anchorX, anchorY, endX, endY);
                    if (r.width() >= 2f || r.height() >= 2f) annotations.add(new EllipseAnnotation(r, argb, sw));
                }
                case ARROW -> {
                    if (Math.hypot(endX - anchorX, endY - anchorY) >= 4f) {
                        annotations.add(new ArrowAnnotation(new Point(anchorX, anchorY), new Point(endX, endY), argb, sw));
                    }
                }
                case BRUSH -> {
                    if (!draftPoints.isEmpty()) annotations.add(new BrushAnnotation(draftPoints, argb, sw));
                }
                case MOSAIC -> {
                    if (!draftPoints.isEmpty()) annotations.add(new MosaicAnnotation(draftPoints, 14f + sw * 2f, 10));
                }
                case SELECT -> {}
            }
        }

        /// Crops and composites the current selection into a registered image.
        private ExampleImageRegistry.RegisteredImage renderResult() {
            var comp = ScreenshotCompositor.cropAndComposite(
                    snap.pixels(), snap.width(), snap.height(), snap.stride(), snap.bgra(),
                    snap.scaleX(), snap.scaleY(), selection, List.copyOf(annotations));
            return ctx.images().registerPixels(comp.width(), comp.height(), comp.strideBytes(),
                    comp.bgra() ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT, comp.pixels());
        }

        /// Sends the finished screenshot directly into the active chat conversation.
        private void commitSend() {
            if (selection.isEmpty()) return;
            var registered = renderResult();
            closeOverlay(false, restoreMain);
            onSendImage.accept(registered);
        }

        /// Copies the finished screenshot PNG to the system clipboard and closes the overlay.
        private void commitCopy() {
            if (selection.isEmpty()) return;
            var registered = renderResult();
            boolean copied = writeClipboardPNG(registered.pngBytes());
            ctx.images().release(registered.id());
            closeOverlay(false, restoreMain);
            var m = messages.get();
            onNotify.accept(copied ? m.toastScreenshotCopied() : m.toastClipboardCopyUnavailable());
        }

        /// Pins the finished screenshot in a floating always-on-top desktop window.
        private void commitPin() {
            if (selection.isEmpty()) return;
            var registered = renderResult();
            closeOverlay(false, restoreMain);
            var m = messages.get();
            pinImage(registered.id(), registered.width(), registered.height(), m.btnPin(), true);
        }

        /// Opens a PNG save dialog for the finished screenshot.
        private void commitSave() {
            if (selection.isEmpty()) return;
            var registered = renderResult();
            byte[] png = registered.pngBytes();
            ctx.images().release(registered.id());
            closeOverlay(false, restoreMain);
            savePNGWithDialog(ctx.window(), png, "oruto-screenshot.png", () -> {});
        }

        /// Renders the frozen screen, selection scrim, live annotations, magnifier loupe, and floating toolbar.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            canvas.drawImage(bgId, area, null, ImageSampling.NEAREST, 1f);
            var scrim = Brush.solid(Color.argb8(0x78070b14));
            if (selection.isEmpty()) {
                canvas.fillRect(area, scrim);
                paintHintPill(canvas, area);
                paintLoupe(canvas, area);
                return;
            }
            // Four crisp scrim strips leave the interior selection untouched.
            if (selection.y() > 0f) canvas.fillRect(new Rect(0f, 0f, area.width(), selection.y()), scrim);
            if (selection.maxY() < area.height()) {
                canvas.fillRect(new Rect(0f, selection.maxY(), area.width(), area.height() - selection.maxY()), scrim);
            }
            if (selection.x() > 0f) {
                canvas.fillRect(new Rect(0f, selection.y(), selection.x(), selection.height()), scrim);
            }
            if (selection.maxX() < area.width()) {
                canvas.fillRect(new Rect(selection.maxX(), selection.y(),
                        area.width() - selection.maxX(), selection.height()), scrim);
            }

            canvas.withClip(selection, clip -> {
                for (var ann : annotations) paintAnnotation(clip, ann);
                if (dragMode == 4) paintDraftAnnotation(clip);
            });

            var accent = Color.argb8(0xff1e88ff);
            canvas.strokeRoundedRect(RoundedRect.of(selection.x(), selection.y(),
                    selection.width(), selection.height(), 0f), 1.5f, Brush.solid(accent));
            for (var handle : handles(selection)) {
                canvas.fillRect(handle, Brush.solid(Color.WHITE));
                canvas.strokeRoundedRect(RoundedRect.of(handle.x(), handle.y(), handle.width(), handle.height(), 0f),
                        1f, Brush.solid(accent));
            }
            paintSizePill(canvas, selection);
            if (dragMode != 1) paintToolbar(canvas, area, selection);
        }

        /// Draws one committed vector or mosaic annotation in logical coordinates.
        private void paintAnnotation(Canvas canvas, Annotation ann) {
            switch (ann) {
                case RectAnnotation r -> canvas.strokeRoundedRect(
                        RoundedRect.of(r.bounds().x(), r.bounds().y(), r.bounds().width(), r.bounds().height(), 0f),
                        r.strokeWidth(), Brush.solid(Color.argb8(r.argb())));
                case EllipseAnnotation e -> paintEllipse(canvas, e.bounds(), e.strokeWidth(), Color.argb8(e.argb()));
                case ArrowAnnotation a -> paintArrow(canvas, a.start(), a.end(), a.argb(), a.strokeWidth());
                case BrushAnnotation b -> paintPolyline(canvas, b.points(), b.argb(), b.strokeWidth());
                case MosaicAnnotation m -> paintMosaicPreview(canvas, m.points(), m.radius(), m.blockSize());
            }
        }

        /// Draws the live in-progress annotation while the user drags.
        private void paintDraftAnnotation(Canvas canvas) {
            int argb = PALETTE[colorIndex];
            float sw = WIDTHS[widthIndex];
            switch (tool) {
                case RECT -> {
                    var r = normalize(anchorX, anchorY, mouseX, mouseY);
                    canvas.strokeRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(), 0f),
                            sw, Brush.solid(Color.argb8(argb)));
                }
                case ELLIPSE -> {
                    var r = normalize(anchorX, anchorY, mouseX, mouseY);
                    paintEllipse(canvas, r, sw, Color.argb8(argb));
                }
                case ARROW -> paintArrow(canvas, new Point(anchorX, anchorY), new Point(mouseX, mouseY), argb, sw);
                case BRUSH -> paintPolyline(canvas, draftPoints, argb, sw);
                case MOSAIC -> paintMosaicPreview(canvas, draftPoints, 14f + sw * 2f, 10);
                case SELECT -> {}
            }
        }

        /// Strokes a true axis-aligned ellipse matching ScreenshotCompositor's exported geometry.
        private static void paintEllipse(Canvas canvas, Rect r, float strokeW, Color color) {
            if (r.width() <= 0f || r.height() <= 0f) return;
            float rx = r.width() * 0.5f;
            float ry = r.height() * 0.5f;
            float cx = r.centerX();
            float cy = r.centerY();
            float kx = rx * 0.55228475f;
            float ky = ry * 0.55228475f;
            var path = Path.builder();
            path.moveTo(cx, cy - ry);
            path.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy);
            path.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry);
            path.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy);
            path.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry);
            path.closePath();
            canvas.strokePath(path.build(), Stroke.width(strokeW), Brush.solid(color));
        }

        /// Draws a crisp arrow preview using shaft stroke and triangular arrowhead fill.
        private static void paintArrow(Canvas canvas, Point start, Point end, int argb, float strokeW) {
            float dx = end.x() - start.x();
            float dy = end.y() - start.y();
            float len = (float) Math.hypot(dx, dy);
            if (len < 2f) return;
            float ux = dx / len;
            float uy = dy / len;
            float headLen = Math.min(len * 0.6f, Math.max(12f, strokeW * 4.2f));
            float headHalf = headLen * 0.44f;
            float bx = end.x() - ux * headLen;
            float by = end.y() - uy * headLen;
            var brush = Brush.solid(Color.argb8(argb));
            var shaft = Path.builder();
            shaft.moveTo(start.x(), start.y());
            shaft.lineTo(bx + ux * 2f, by + uy * 2f);
            canvas.strokePath(shaft.build(),
                    Stroke.width(strokeW).cap(LineCap.ROUND).join(LineJoin.ROUND), brush);
            var head = Path.builder();
            head.moveTo(end.x(), end.y());
            head.lineTo(bx - uy * headHalf, by + ux * headHalf);
            head.lineTo(bx + uy * headHalf, by - ux * headHalf);
            head.closePath();
            canvas.fillPath(head.build(), FillRule.NON_ZERO, brush);
        }

        /// Draws a freehand polyline preview.
        private static void paintPolyline(Canvas canvas, List<Point> points, int argb, float strokeW) {
            if (points.isEmpty()) return;
            var b = Path.builder();
            b.moveTo(points.getFirst().x(), points.getFirst().y());
            for (int i = 1; i < points.size(); i++) b.lineTo(points.get(i).x(), points.get(i).y());
            canvas.strokePath(b.build(), Stroke.width(strokeW).cap(LineCap.ROUND).join(LineJoin.ROUND),
                    Brush.solid(Color.argb8(argb)));
        }

        /// Draws sampled opaque block previews deduplicating cells hit repeatedly by long strokes.
        private void paintMosaicPreview(Canvas canvas, List<Point> points, float radius, int cell) {
            var seen = new java.util.HashSet<Long>();
            for (var p : points) {
                int bx0 = Math.floorDiv((int) (p.x() - radius), cell) * cell;
                int by0 = Math.floorDiv((int) (p.y() - radius), cell) * cell;
                for (int y = by0; y <= p.y() + radius; y += cell) {
                    for (int x = bx0; x <= p.x() + radius; x += cell) {
                        if (Math.hypot(x + cell * 0.5f - p.x(), y + cell * 0.5f - p.y()) > radius) continue;
                        long key = (((long) x) << 32) | (y & 0xffffffffL);
                        if (!seen.add(key)) continue;
                        int argb = ScreenshotCompositor.sampleColor(
                                snap.pixels(), snap.width(), snap.height(), snap.stride(), snap.bgra(),
                                Math.round((x + cell * 0.5f) * snap.scaleX()),
                                Math.round((y + cell * 0.5f) * snap.scaleY()));
                        canvas.fillRect(new Rect(x, y, cell, cell), Brush.solid(Color.argb8(argb)));
                    }
                }
            }
        }

        /// Draws the pre-selection crosshair and 11x11 pixel magnifier loupe with coordinates and hex readout.
        private void paintLoupe(Canvas canvas, Rect area) {
            var guide = Brush.solid(Color.argb8(0x8838bdf8));
            canvas.fillRect(new Rect(0f, mouseY, area.width(), 1f), guide);
            canvas.fillRect(new Rect(mouseX, 0f, 1f, area.height()), guide);

            float lw = 154f;
            float lh = 166f;
            float lx = mouseX + 20f + lw > area.width() ? mouseX - 20f - lw : mouseX + 20f;
            float ly = mouseY + 20f + lh > area.height() ? mouseY - 20f - lh : mouseY + 20f;
            var card = RoundedRect.of(lx, ly, lw, lh, 10f);
            canvas.fillRoundedRect(card, Brush.solid(Color.argb8(0xe8111827)));
            canvas.strokeRoundedRect(card, 1f, Brush.solid(Color.argb8(0x66ffffff)));

            int grid = 11;
            int half = grid / 2;
            float cell = 11f;
            float gx = lx + (lw - grid * cell) * 0.5f;
            float gy = ly + 10f;
            int px = Math.round(mouseX * snap.scaleX());
            int py = Math.round(mouseY * snap.scaleY());
            if (px - half >= 0 && py - half >= 0 && px + half < snap.width() && py + half < snap.height()) {
                canvas.drawImage(bgId,
                        new Rect(gx, gy, grid * cell, grid * cell),
                        new Rect(px - half, py - half, grid, grid),
                        ImageSampling.NEAREST, 1f);
            } else {
                for (int r = -half; r <= half; r++) {
                    for (int c = -half; c <= half; c++) {
                        int argb = ScreenshotCompositor.sampleColor(
                                snap.pixels(), snap.width(), snap.height(), snap.stride(), snap.bgra(), px + c, py + r);
                        canvas.fillRect(new Rect(gx + (c + half) * cell, gy + (r + half) * cell, cell, cell),
                                Brush.solid(Color.argb8(argb)));
                    }
                }
            }
            canvas.strokeRoundedRect(RoundedRect.of(gx + half * cell, gy + half * cell, cell, cell, 0f),
                    1.5f, Brush.solid(Color.argb8(0xff1e88ff)));
            int centerColor = ScreenshotCompositor.sampleColor(
                    snap.pixels(), snap.width(), snap.height(), snap.stride(), snap.bgra(), px, py) & 0xffffff;
            drawLabel(canvas, px + ", " + py + "  #" + String.format(Locale.ROOT, "%06X", centerColor),
                    lx + 10f, gy + grid * cell + 10f, 11.5f, Color.WHITE);
        }

        /// Draws the instruction banner horizontally at top-center or vertically along the left edge for Mongolian.
        private void paintHintPill(Canvas canvas, Rect area) {
            var env = environment();
            String hint = messages.get().overlayHint();
            var mode = env.get(Environment.WRITING_MODE);
            var dir = env.get(Environment.TEXT_DIRECTION);
            var layout = cachedHintLayout;
            if (layout == null || !hint.equals(cachedHintText) || mode != cachedHintMode || dir != cachedHintDir) {
                var style = TextStyle.builder(env.get(TextWidget.FONTS), 12.5f).build().withWeight(500f);
                layout = textEngine.layout(TextParagraph.of(hint, style),
                        new TextLayoutConstraints(Float.POSITIVE_INFINITY, mode, dir, TextAlign.START, 0, 1));
                cachedHintText = hint;
                cachedHintMode = mode;
                cachedHintDir = dir;
                cachedHintLayout = layout;
            }
            float padX = 14f;
            float padY = 8f;
            float w = layout.extent().width() + padX * 2f;
            float h = layout.extent().height() + padY * 2f;
            float px = mode.isVertical() ? 18f : (area.width() - w) * 0.5f;
            float py = mode.isVertical() ? 24f : 22f;
            var pill = RoundedRect.of(px, py, w, h, 8f);
            canvas.fillRoundedRect(pill, Brush.solid(Color.argb8(0xdc111827)));
            canvas.strokeRoundedRect(pill, 1f, Brush.solid(Color.argb8(0x44ffffff)));
            canvas.drawGlyphRuns(layout.glyphRuns(), px + padX, py + padY, Brush.solid(Color.WHITE));
        }

        /// Draws the compact top-left selection dimensions badge.
        private void paintSizePill(Canvas canvas, Rect r) {
            int pw = Math.max(1, Math.round(r.width() * snap.scaleX()));
            int ph = Math.max(1, Math.round(r.height() * snap.scaleY()));
            String text = messages.get().overlaySize(pw, ph);
            float pillW = Math.max(76f, text.length() * 7.2f + 16f);
            float py = r.y() >= 30f ? r.y() - 28f : r.y() + 6f;
            float px = r.x();
            var pill = RoundedRect.of(px, py, pillW, 22f, 6f);
            canvas.fillRoundedRect(pill, Brush.solid(Color.argb8(0xde111827)));
            drawLabel(canvas, text, px + 8f, py + 4f, 11.5f, Color.WHITE);
        }

        /// Draws the docked dark QQ-style annotation and action toolbar.
        private void paintToolbar(Canvas canvas, Rect area, Rect sel) {
            var m = messages.get();
            float barW = 540f;
            float barH = 42f;
            float bx = Math.clamp(sel.maxX() - barW, 8f, Math.max(8f, area.width() - barW - 8f));
            float by = sel.maxY() + 10f + barH <= area.height()
                    ? sel.maxY() + 10f
                    : sel.y() - barH - 10f >= 8f ? sel.y() - barH - 10f : sel.maxY() - barH - 10f;
            toolbarBounds = new Rect(bx, by, barW, barH);
            var bar = RoundedRect.of(bx, by, barW, barH, 10f);
            canvas.fillRoundedRect(bar, Brush.solid(Color.argb8(0xf0171d2a)));
            canvas.strokeRoundedRect(bar, 1f, Brush.solid(Color.argb8(0x44ffffff)));

            var buttons = new ArrayList<ToolbarButton>();
            float x = bx + 8f;
            float y = by + 6f;
            float bs = 30f;
            buttons.add(new ToolbarButton("rect", ChatIcons.Icon.RECT, m.toolRect(), new Rect(x, y, bs, bs), tool == Tool.RECT, false)); x += 33f;
            buttons.add(new ToolbarButton("ellipse", ChatIcons.Icon.ELLIPSE, m.toolEllipse(), new Rect(x, y, bs, bs), tool == Tool.ELLIPSE, false)); x += 33f;
            buttons.add(new ToolbarButton("arrow", ChatIcons.Icon.ARROW, m.toolArrow(), new Rect(x, y, bs, bs), tool == Tool.ARROW, false)); x += 33f;
            buttons.add(new ToolbarButton("brush", ChatIcons.Icon.BRUSH, m.toolBrush(), new Rect(x, y, bs, bs), tool == Tool.BRUSH, false)); x += 33f;
            buttons.add(new ToolbarButton("mosaic", ChatIcons.Icon.MOSAIC, m.toolMosaic(), new Rect(x, y, bs, bs), tool == Tool.MOSAIC, false)); x += 39f;

            colorBoxes.clear();
            for (int i = 0; i < PALETTE.length; i++) {
                var cb = new Rect(x, y + 6f, 18f, 18f);
                colorBoxes.add(cb);
                canvas.fillCircle(cb.centerX(), cb.centerY(), i == colorIndex ? 8f : 6.5f, Brush.solid(Color.argb8(PALETTE[i])));
                if (i == colorIndex) {
                    canvas.strokeCircle(cb.centerX(), cb.centerY(), 8.8f, 1.5f, Brush.solid(Color.WHITE));
                }
                x += 22f;
            }
            x += 4f;
            widthBoxes.clear();
            for (int i = 0; i < WIDTHS.length; i++) {
                var wb = new Rect(x, y + 4f, 20f, 22f);
                widthBoxes.add(wb);
                if (i == widthIndex) {
                    canvas.fillRoundedRect(RoundedRect.of(wb.x(), wb.y(), wb.width(), wb.height(), 5f),
                            Brush.solid(Color.argb8(0x33ffffff)));
                }
                canvas.fillCircle(wb.centerX(), wb.centerY(), WIDTHS[i] * 0.65f + 1f, Brush.solid(Color.WHITE));
                x += 22f;
            }
            x += 6f;
            buttons.add(new ToolbarButton("undo", ChatIcons.Icon.UNDO, m.toolUndo(), new Rect(x, y, bs, bs), false, false)); x += 32f;
            buttons.add(new ToolbarButton("pin", ChatIcons.Icon.PIN, m.toolPin(), new Rect(x, y, bs, bs), false, false)); x += 32f;
            buttons.add(new ToolbarButton("save", ChatIcons.Icon.SAVE, m.toolSave(), new Rect(x, y, bs, bs), false, false)); x += 32f;
            buttons.add(new ToolbarButton("copy", ChatIcons.Icon.COPY, m.toolCopy(), new Rect(x, y, bs, bs), false, false)); x += 32f;
            buttons.add(new ToolbarButton("cancel", ChatIcons.Icon.CLOSE, m.toolCancel(), new Rect(x, y, bs, bs), false, false)); x += 32f;
            buttons.add(new ToolbarButton("send", ChatIcons.Icon.CHECK, m.toolSend(), new Rect(x, y, 36f, bs), false, true));

            toolbarButtons = List.copyOf(buttons);
            for (var btn : toolbarButtons) {
                var r = btn.bounds();
                if (btn.primary()) {
                    canvas.fillRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(), 7f),
                            Brush.solid(Color.argb8(0xff1e88ff)));
                } else if (btn.active()) {
                    canvas.fillRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(), 7f),
                            Brush.solid(Color.argb8(0x3b1e88ff)));
                }
                ChatIcons.paint(canvas, btn.icon(), r.inset(7f, 7f),
                        btn.active() ? Color.argb8(0xff60a5fa) : Color.WHITE, 1.55f);
            }
        }

        /// Draws crisp single-line numeric/hex label text horizontally inside the capture overlay.
        private void drawLabel(Canvas canvas, String text, float x, float y, float fontSize, Color color) {
            var env = environment();
            var style = TextStyle.builder(env.get(TextWidget.FONTS), fontSize).build().withWeight(600f);
            var layout = textEngine.layout(TextParagraph.of(text, style),
                    new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                            TextDirection.LTR, TextAlign.START, 0, 1));
            canvas.drawGlyphRuns(layout.glyphRuns(), x, y, Brush.solid(color));
        }

        /// Returns the 8 resize handle rectangles around `sel`.
        private static List<Rect> handles(Rect sel) {
            float s = 7f;
            float h = s * 0.5f;
            return List.of(
                    new Rect(sel.x() - h, sel.y() - h, s, s),
                    new Rect(sel.centerX() - h, sel.y() - h, s, s),
                    new Rect(sel.maxX() - h, sel.y() - h, s, s),
                    new Rect(sel.maxX() - h, sel.centerY() - h, s, s),
                    new Rect(sel.maxX() - h, sel.maxY() - h, s, s),
                    new Rect(sel.centerX() - h, sel.maxY() - h, s, s),
                    new Rect(sel.x() - h, sel.maxY() - h, s, s),
                    new Rect(sel.x() - h, sel.centerY() - h, s, s));
        }

        /// Computes edge bitmask (1=left, 2=right, 4=top, 8=bottom) hit by a pointer press.
        private static int hitResizeEdges(Rect sel, float x, float y) {
            int edges = 0;
            if (Math.abs(x - sel.x()) <= HANDLE_HALF && y >= sel.y() - HANDLE_HALF && y <= sel.maxY() + HANDLE_HALF) edges |= 1;
            if (Math.abs(x - sel.maxX()) <= HANDLE_HALF && y >= sel.y() - HANDLE_HALF && y <= sel.maxY() + HANDLE_HALF) edges |= 2;
            if (Math.abs(y - sel.y()) <= HANDLE_HALF && x >= sel.x() - HANDLE_HALF && x <= sel.maxX() + HANDLE_HALF) edges |= 4;
            if (Math.abs(y - sel.maxY()) <= HANDLE_HALF && x >= sel.x() - HANDLE_HALF && x <= sel.maxX() + HANDLE_HALF) edges |= 8;
            return edges;
        }

        /// Applies resize deltas to a base rectangle while enforcing a 16x16 minimum extent.
        private static Rect resizeRect(Rect base, int edges, float dx, float dy) {
            float l = base.x() + ((edges & 1) != 0 ? dx : 0f);
            float r = base.maxX() + ((edges & 2) != 0 ? dx : 0f);
            float t = base.y() + ((edges & 4) != 0 ? dy : 0f);
            float b = base.maxY() + ((edges & 8) != 0 ? dy : 0f);
            return new Rect(Math.min(l, r - 16f), Math.min(t, b - 16f),
                    Math.max(16f, Math.abs(r - l)), Math.max(16f, Math.abs(b - t)));
        }

        /// Normalizes any drag pair into a non-negative width/height rectangle.
        private static Rect normalize(float x0, float y0, float x1, float y1) {
            float l = Math.min(x0, x1);
            float t = Math.min(y0, y1);
            return new Rect(l, t, Math.abs(x1 - x0), Math.abs(y1 - y0));
        }
    }

    /// Always-on-top draggable and zoomable floating screenshot pin window.
    @NotNullByDefault
    private final class PinStage extends Widget implements OverlayPainter {
        /// Owning pin window surface.
        private final WindowSurface window;
        /// Pinned image resource identifier.
        private final ImageResourceId imageId;
        /// Original image dimensions.
        private final int imgW;
        private final int imgH;
        /// Cached PNG bytes for quick copy.
        private final byte[] png;
        /// Closes this pin window.
        private final Runnable closeAction;
        /// Current zoom scale factor clamped between 0.5 and 2.5.
        private float zoom = 1f;
        /// Base window origin captured at drag start.
        private boolean dragging;
        private float dragStartX;
        private float dragStartY;
        private Rect startBounds = Rect.EMPTY;
        /// Compact footer button hit rectangles updated during paint.
        private Rect copyRect = Rect.EMPTY;
        private Rect closeRect = Rect.EMPTY;

        /// Configures the floating pin stage.
        PinStage(WindowSurface window, ImageResourceId imageId, int imgW, int imgH,
                 byte[] png, Runnable closeAction) {
            this.window = window;
            this.imageId = imageId;
            this.imgW = imgW;
            this.imgH = imgH;
            this.png = png;
            this.closeAction = closeAction;
            focusable(true);
            style(s -> s.cursor(CursorShape.GRAB));
            onPointer(EventPhase.AT_TARGET, this::onPointerEvent);
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                    closeAction.run();
                    cx.preventDefault();
                }
            });
        }

        /// Fills the pin window.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(window.metrics().logicalSize());
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Supports drag-anywhere moving, wheel zooming, and copy/close action clicks.
        private void onPointerEvent(org.glavo.oruto.core.input.RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            @Nullable var placement = window.queryCapability(WindowPlacementCapability.class);
            if (e.action() == PointerAction.SCROLL && placement != null) {
                float factor = e.scrollDeltaY() < 0 ? 1.1f : 0.9f;
                float nextZoom = Math.clamp(zoom * factor, 0.5f, 2.5f);
                if (nextZoom != zoom) {
                    zoom = nextZoom;
                    var bounds = placement.screenBounds();
                    placement.setScreenBounds(new Rect(bounds.x(), bounds.y(),
                            Math.max(140f, Math.round(imgW * nextZoom)),
                            Math.max(110f, Math.round(imgH * nextZoom))));
                }
                cx.preventDefault();
            } else if (e.action() == PointerAction.DOWN) {
                if (copyRect.contains(e.x(), e.y())) {
                    boolean ok = writeClipboardPNG(png);
                    var m = messages.get();
                    onNotify.accept(ok ? m.toastPinCopied() : m.toastClipboardCopyUnavailable());
                    return;
                }
                if (closeRect.contains(e.x(), e.y())) {
                    closeAction.run();
                    return;
                }
                if (placement != null) {
                    dragging = true;
                    dragStartX = e.x();
                    dragStartY = e.y();
                    startBounds = placement.screenBounds();
                }
            } else if (e.action() == PointerAction.MOVE && dragging && placement != null) {
                // Rebase against current bounds because e.x()/e.y() are relative to the moving window.
                var cur = placement.screenBounds();
                placement.setScreenBounds(new Rect(
                        cur.x() + (e.x() - dragStartX),
                        cur.y() + (e.y() - dragStartY),
                        cur.width(), cur.height()));
            } else if (e.action() == PointerAction.UP) {
                dragging = false;
            }
        }

        /// Draws the pinned image, subtle frame border, and compact bottom action pill.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            canvas.drawImage(imageId, area, null, ImageSampling.LINEAR, 1f);
            canvas.strokeRoundedRect(RoundedRect.of(0.5f, 0.5f, area.width() - 1f, area.height() - 1f, 0f),
                    1.5f, Brush.solid(Color.argb8(0xff3b82f6)));
            float pw = 74f;
            float ph = 30f;
            float px = area.width() - pw - 8f;
            float py = area.height() - ph - 8f;
            var pill = RoundedRect.of(px, py, pw, ph, 8f);
            canvas.fillRoundedRect(pill, Brush.solid(Color.argb8(0xd8111827)));
            copyRect = new Rect(px + 6f, py + 3f, 28f, 24f);
            closeRect = new Rect(px + 40f, py + 3f, 28f, 24f);
            ChatIcons.paint(canvas, ChatIcons.Icon.COPY, copyRect.inset(5f, 4f), Color.WHITE, 1.5f);
            ChatIcons.paint(canvas, ChatIcons.Icon.CLOSE, closeRect.inset(5f, 4f), Color.WHITE, 1.5f);
        }
    }
}
