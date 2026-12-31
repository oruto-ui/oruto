package org.glavo.oruto.example.gallery;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.image.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.Surface;
import java.io.*;
import java.lang.foreign.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.LockSupport;

/// Windowless, deterministic lower-third animation and live shared output.
@NotNullByDefault
final class HeadlessOutputRunner {
    /// Virtual frame interval.
    private static final long STEP = 1_000_000_000L / 60;

    /// Static launcher.
    private HeadlessOutputRunner() {}

    /// Selects output before desktop platform discovery.
    static boolean run(String @Unmodifiable [] args) throws IOException {
        @Nullable String dir = null, sender = null;
        String dimensions = "640x360";
        int count = 3;
        boolean transparent = false, smoke = false;
        for (String arg : args) {
            if (arg.startsWith("--export-frames=")) dir = arg.substring(16);
            if (arg.startsWith("--spout-sender=")) sender = arg.substring(15);
            if (arg.startsWith("--export-count=")) count = Integer.parseInt(arg.substring(15));
            if (arg.startsWith("--export-size=")) dimensions = arg.substring(14);
            if (arg.equals("--transparent")) transparent = true;
            if (arg.equals("--smoke")) smoke = true;
        }
        if (dir == null && sender == null) return false;
        if (dir != null && sender != null) throw new IllegalArgumentException("Select one output mode");
        if (count <= 0 || !dimensions.matches("[1-9][0-9]*x[1-9][0-9]*")) throw new IllegalArgumentException("Invalid export size or count");
        String @Unmodifiable [] parts = dimensions.split("x");
        int width = Integer.parseInt(parts[0]), height = Integer.parseInt(parts[1]);
        var size = new Size(width, height);
        var clock = new long[]{STEP};
        try (var host = new VirtualOutputHost(() -> clock[0], 1);
             var window = host.createWindow(new WindowDescriptor("Oruto", size, false, false))) {
            if (dir != null) {
                if (dir.isBlank()) throw new IllegalArgumentException("Missing output directory");
                var folder = Files.createDirectories(Path.of(dir));
                var codecs = ImageCodecRegistry.createDefault();
                boolean check = smoke, alpha = transparent;
                window.setFrameSink((id, w, h, stride, bgra, pixels, damage) -> {
                    var path = folder.resolve(String.format(Locale.ROOT, "frame-%04d.png", id));
                    try (var image = PixelBuffer.wrapBorrowed(pixels, w, h, stride,
                            bgra ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM,
                            alpha ? AlphaMode.PREMULTIPLIED : AlphaMode.OPAQUE, ColorSpace.SRGB)) {
                        Files.write(path, codecs.encodeToBytes(ImageFormat.PNG, image, EncodeOptions.defaults()));
                        if (check) verify(codecs, path, width, height, alpha);
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                });
                render(host, window, SurfacePresenter.of(new CPUSurfacePresenter()), clock, count, transparent);
                if (window.presentedFrameCount() != count) throw new IllegalStateException("Missing PNG frames");
            } else {
                stream(host, window, Objects.requireNonNull(sender), clock, smoke ? count : 0, transparent);
            }
        }
        return true;
    }

    /// Validate the files on disk, including corner alpha.
    private static void verify(ImageCodecRegistry codecs, Path path, int width, int height, boolean transparent) throws IOException {
        try (var decoded = codecs.decode(MemorySegment.ofArray(Files.readAllBytes(path)))) {
            if (decoded.width() != width || decoded.height() != height) throw new IOException("Incorrect PNG dimensions");
            if (transparent) {
                for (int y : new int[]{0, height - 1}) for (int x : new int[]{0, width - 1}) {
                    if (decoded.segment().get(ValueLayout.JAVA_BYTE, decoded.rowOffset(y) + x * 4L + 3) != 0)
                        throw new IOException("Expected transparent corners");
                }
            }
        }
    }

    /// Keeps protocol teardown on the render thread during JVM shutdown.
    private static void stream(VirtualOutputHost host, VirtualOutputSurface window, String name, long[] clock,
                               int count, boolean transparent) {
        var provider = ServiceLoader.load(SharedTextureOutputProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("spout2") && p.isAvailable()).findFirst()
                .orElseThrow(() -> new UnsupportedOperationException("Spout2 requires 64-bit Windows"));
        var driver = ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("d3d11") && p.isAvailable()).findFirst().orElseThrow();
        var stopped = new CountDownLatch(1);
        var owner = Thread.currentThread();
        var hook = Thread.ofPlatform().unstarted(() -> {
            owner.interrupt();
            try { stopped.await(); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        });
        if (count == 0) Runtime.getRuntime().addShutdownHook(hook);
        try (var device = driver.create().createDevice();
             var renderer = new GPURenderer(device);
             var output = new Output(device, renderer);
             var sender = provider.createSender(name)) {
            render(host, window, (surface, scene, pose, damage, id) ->
                            output.publish(sender, surface, scene, damage == null ? null : damage.bounds()),
                    clock, count, transparent);
            if (count > 0 && output.frames != count) throw new IllegalStateException("Missing shared frames");
        } finally {
            stopped.countDown();
            if (count == 0) {
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch (IllegalStateException shuttingDown) { /* Shutdown already owns the hook. */ }
            }
        }
    }

    /// Holds the current texture until a replacement has been published.
    @NotNullByDefault
    private static final class Output implements AutoCloseable {
        /// Export allocator.
        private final SharedTextureExportCapability capability;
        /// Device-local renderer.
        private final GPURenderer renderer;
        /// Published target.
        private @Nullable SharedRenderTarget current;
        /// Completed submissions.
        private int frames;

        /// Requires DXGI sharing.
        Output(GPUDevice device, GPURenderer renderer) {
            capability = Objects.requireNonNull(device.queryCapability(SharedTextureExportCapability.class));
            this.renderer = renderer;
        }

        /// Flush only inside the sender's texture lock.
        boolean publish(SharedTextureSender sender, Surface surface, Scene scene, @Nullable Rect damage) {
            var size = surface.metrics().physicalSize();
            @Nullable var old = current;
            boolean resize = old == null || old.texture().width() != size.width() || old.texture().height() != size.height();
            var target = resize ? capability.createSharedRenderTarget(size.width(), size.height(),
                    GPUTextureFormat.BGRA8_UNORM, "Oruto") : Objects.requireNonNull(old);
            try {
                renderer.renderToTexture(scene, target.texture(), GPURenderResources.EMPTY, resize ? null : damage);
                sender.publish(target);
            } catch (Throwable error) {
                if (resize) target.close();
                throw error;
            }
            current = target;
            if (resize && old != null) old.close();
            frames++;
            return true;
        }

        /// Sender registration is released before this image.
        @Override public void close() { if (current != null) current.close(); }
    }

    /// Advances virtual time exactly once per committed frame.
    private static void render(VirtualOutputHost host, VirtualOutputSurface window, SurfacePresenter presenter,
                               long[] clock, int count, boolean transparent) {
        try (var session = new WindowHostSession(host, window, new UIRuntime(), presenter,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.setBackgroundColor(transparent ? Color.TRANSPARENT : Color.argb8(0xffedf2fa));
            var card = new LowerThird();
            session.mount(card);
            long deadline = System.nanoTime();
            for (long frame = 1; count == 0 || frame < count; frame++) {
                if (count == 0) {
                    deadline = Math.max(deadline + STEP, System.nanoTime());
                    while (deadline > System.nanoTime() && !Thread.currentThread().isInterrupted())
                        LockSupport.parkNanos(deadline - System.nanoTime());
                    if (Thread.currentThread().isInterrupted()) break;
                }
                clock[0] += STEP;
                card.phase = frame * Math.PI / 90;
                card.markDirty(DirtyDomain.PAINT);
                session.commit();
                host.drainPending();
            }
        }
    }

    /// Scalable on-air badge with animated level bars.
    @NotNullByDefault
    private static final class LowerThird extends Widget implements OverlayPainter {
        /// Animation phase in radians.
        private double phase;
        /// Fills the output.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(640, 360));
            return LayoutMetrics.of(size.width(), size.height());
        }
        /// Draws the lower third with a clear margin on every side.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width(), h = area.height(), y = h * .76f, unit = Math.min(w, h);
            canvas.fillRoundedRect(RoundedRect.of(w * .06f, h * .64f, w * .74f, h * .24f, unit * .05f),
                    Brush.solid(Color.argb8(0xf0192545)));
            canvas.fillCircle(w * .16f, y, unit * .066f, Brush.solid(Color.argb8(0xff48e1cc)));
            canvas.fillCircle(w * .16f, y, unit * .034f, Brush.solid(Color.argb8(0xff192545)));
            for (int i = 0; i < 26; i++) {
                float half = h * (float) (.04 + .03 * Math.sin(phase * 3 + i * .51));
                canvas.fillRoundedRect(RoundedRect.of(w * (.27f + i * .019f), y - half, w * .01f, 2 * half, w * .005f),
                        Brush.solid(Color.argb8(i < 18 ? 0xfff4f8ff : 0xff64d4ff)));
            }
        }
    }
}
