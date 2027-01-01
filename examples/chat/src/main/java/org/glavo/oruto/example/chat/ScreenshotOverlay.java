package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.chat.CaptureStage.CaptureSnapshot;
import org.glavo.oruto.example.chat.ScreenshotCompositor.CompositedImage;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.example.common.ExamplePresenter;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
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
import org.glavo.oruto.spi.surface.OverlayCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// QQ-style fullscreen screenshot overlay with magnifier loupe, live vector/mosaic annotations, and floating pin windows.
@NotNullByDefault
final class ScreenshotOverlay implements AutoCloseable {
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
        @Nullable var s = delay;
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
            var stage = new CaptureStage(snap, bgId, messages,
                    () -> closeOverlay(true, restoreMain),
                    (action, result) -> finishCapture(action, result, restoreMain));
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
                            new FocusTarget(stage), true);
                }
            });
        } catch (RuntimeException failure) {
            closeOverlay(true, restoreMain);
            onNotify.accept(messages.get().toastScreenshotFailed());
        }
    }

    /// Registers a completed selection and transfers or releases ownership for its destination.
    private void finishCapture(CaptureStage.Action action, CompositedImage result, boolean restoreMain) {
        var image = ctx.images().registerPixels(result.width(), result.height(), result.strideBytes(),
                result.bgra() ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.STRAIGHT, result.pixels());
        switch (action) {
            case SEND -> {
                closeOverlay(false, restoreMain);
                onSendImage.accept(image);
            }
            case COPY -> {
                boolean copied = writeClipboardPNG(image.pngBytes());
                ctx.images().release(image.id());
                closeOverlay(false, restoreMain);
                var m = messages.get();
                onNotify.accept(copied ? m.toastScreenshotCopied() : m.toastClipboardCopyUnavailable());
            }
            case PIN -> {
                closeOverlay(false, restoreMain);
                pinImage(image.id(), image.width(), image.height(), messages.get().btnPin(), true);
            }
            case SAVE -> {
                byte[] png = image.pngBytes();
                ctx.images().release(image.id());
                closeOverlay(false, restoreMain);
                savePNGWithDialog(ctx.window(), png, "oruto-screenshot.png", () -> {});
            }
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
            var stage = new PinStage(target, imageId, width, height, () -> {
                boolean copied = writeClipboardPNG(png);
                var m = messages.get();
                onNotify.accept(copied ? m.toastPinCopied() : m.toastClipboardCopyUnavailable());
            }, closeThis);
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
        @Nullable var root = owner.lifecycleState() == SurfaceLifecycleState.CLOSED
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
                            Files.write(path, png);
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
}
