package org.glavo.oruto.example.benchmark;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebRasterCompressionMode;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Measures end-to-end unified Opcode 1 wire bytes, server encode latency, and decode latency
/// across {@code Planar+LZ4}, {@code Planar+LZ4 + CopyRect}, and {@code Planar+Deflate}.
@NotNullByDefault
public final class WebRasterCodecBenchmark {
    /// Logical and physical viewport width.
    private static final int WIDTH = 960;
    /// Logical and physical viewport height.
    private static final int HEIGHT = 540;
    /// Scroll step in physical pixels per measured frame.
    private static final int SCROLL_STEP = 28;
    /// Number of measured iterations per scenario.
    private static final int ITERATIONS = 10;

    /// Result summary for one codec/workload benchmark row.
    @NotNullByDefault
    public record CodecResult(String name, double avgEncodeMs, double avgDecodeMs, long avgWireBytes) {}

    /// Utility entry point only.
    private WebRasterCodecBenchmark() {}

    /// Runs the codec comparison benchmark and prints a Markdown table.
    public static void main(String[] args) {
        var results = runAll();
        System.out.println("| Scenario | Avg Encode (ms) | Avg Decode (ms) | Avg Wire Bytes |");
        System.out.println("| --- | ---: | ---: | ---: |");
        for (var r : results) {
            System.out.printf(java.util.Locale.ROOT, "| %s | %.3f | %.3f | %d |%n",
                    r.name(), r.avgEncodeMs(), r.avgDecodeMs(), r.avgWireBytes());
        }
    }

    /// Executes dense-UI and scrolling benchmarks for {@code Planar+LZ4}, {@code Planar+LZ4 + CopyRect},
    /// and {@code Planar+Deflate}.
    public static List<CodecResult> runAll() {
        var content = buildDenseRows();
        var results = new ArrayList<CodecResult>(4);
        results.add(measure("Dense UI (Planar+LZ4)", WebRasterCompressionMode.FAST, content, false, false));
        results.add(measure("Dense UI (Planar+Deflate)", WebRasterCompressionMode.COMPACT, content, false, false));
        results.add(measure("Scroll (Planar+LZ4 full)", WebRasterCompressionMode.FAST, content, true, false));
        results.add(measure("Scroll (Planar+LZ4 + CopyRect)", WebRasterCompressionMode.FAST, content, true, true));
        return List.copyOf(results);
    }

    /// Measures one scenario end-to-end through {@link WebPlatformHost} over loopback WebSocket.
    private static CodecResult measure(String name, WebRasterCompressionMode mode, GroupNode content,
                                       boolean scroll, boolean allowCopyRect) {
        var config = WebServerConfig.builder()
                .webGPUEnabled(false)
                .webGL2Enabled(false)
                .rasterCompressionMode(mode)
                .deflateCompressionLevel(1)
                .build();
        try (var host = new WebPlatformHost(config);
             var window = host.createWindow(new WindowDescriptor("Bench", new Size(WIDTH, HEIGHT), true, true));
             var http = HttpClient.newHttpClient()) {
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            var packets = new LinkedBlockingQueue<byte[]>();
            var ws = openProbe(host, http, packets);
            var result = new CompletableFuture<CodecResult>();
            Thread.startVirtualThread(() -> {
                try {
                    ws.sendText("""
                            {"type":"client_caps","surfaceId":%d,"webgpu":false,"webgl2":false,"gpuApi":"raster","deflateRaw":true}
                            """.formatted(window.surfaceId()), true).join();
                    Scene prev = Scene.of(1, new Size(WIDTH, HEIGHT), 1f, Color.srgb8(245, 247, 250, 255),
                            new ScrollNode(10L, new Rect(0, 0, WIDTH, HEIGHT), 0, 0, content));
                    presenter.present(window, prev, (DamageRegion) null);
                    ack(ws, window.surfaceId(), takePacket(packets));

                    long totalEncodeNanos = 0L;
                    long totalDecodeNanos = 0L;
                    long totalBytes = 0L;
                    for (int i = 1; i <= ITERATIONS; i++) {
                        double offset = scroll ? (i * SCROLL_STEP) : 0;
                        Scene next = Scene.of(i + 1L, new Size(WIDTH, HEIGHT), 1f,
                                Color.srgb8(245, 247, 250, 255),
                                new ScrollNode(10L, new Rect(0, 0, WIDTH, HEIGHT), 0, offset, content));
                        @Nullable DamageRegion damage = (scroll && allowCopyRect)
                                ? SceneDamage.computeDamageRegion(prev, next)
                                : null;
                        long t0 = System.nanoTime();
                        presenter.present(window, next, damage);
                        byte[] pkt = takePacket(packets);
                        long t1 = System.nanoTime();
                        totalEncodeNanos += (t1 - t0);
                        totalBytes += pkt.length;
                        long d0 = System.nanoTime();
                        decodePacketBytes(pkt);
                        totalDecodeNanos += (System.nanoTime() - d0);
                        ack(ws, window.surfaceId(), pkt);
                        prev = next;
                    }
                    result.complete(new CodecResult(name,
                            totalEncodeNanos / (ITERATIONS * 1_000_000.0),
                            totalDecodeNanos / (ITERATIONS * 1_000_000.0),
                            totalBytes / ITERATIONS));
                } catch (Throwable ex) {
                    result.completeExceptionally(ex);
                } finally {
                    ws.sendClose(1000, "").join();
                    host.eventLoop().requestExit();
                }
            });
            host.eventLoop().runLoop();
            return result.join();
        }
    }

    /// Builds a dense multi-row UI panel representing chrome, cards, and text-like stripes.
    private static GroupNode buildDenseRows() {
        var rows = new ArrayList<org.glavo.oruto.scene.tree.SceneNode>(64);
        for (int i = 0; i < 64; i++) {
            final int row = i;
            var dl = DisplayList.record(c -> {
                float y = row * 28f;
                int bg = (row & 1) == 0 ? 248 : 238;
                c.fillRect(new Rect(0, y, WIDTH, 26), Brush.solid(Color.srgb8(bg, bg + 2, Math.min(255, bg + 5), 255)));
                c.fillRect(new Rect(16, y + 6, 180, 14), Brush.solid(Color.srgb8(32, 41, 59, 255)));
                for (int col = 0; col < 10; col++) {
                    int x = 220 + col * 72;
                    c.fillRect(new Rect(x, y + 7, 52, 12),
                            Brush.solid(Color.srgb8(40 + ((row * 17 + col * 29) & 0x7F), 110, 190, 255)));
                }
            });
            rows.add(new DisplayListNode(100L + i, Point.ZERO, dl));
        }
        return new GroupNode(20L, rows);
    }

    /// Connects a loopback WebSocket client collecting complete binary raster packets.
    private static WebSocket openProbe(WebPlatformHost host, HttpClient http, BlockingQueue<byte[]> packets) {
        var base = Objects.requireNonNull(host.baseURI());
        var wsUri = URI.create("ws://" + base.getRawAuthority() + "/ws");
        var buf = new ByteArrayOutputStream();
        var builder = http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .header("Origin", base.getScheme() + "://" + base.getRawAuthority());
        if (host.authToken() != null) {
            builder.header("Cookie", "oruto_session=" + host.authToken());
        }
        return builder.buildAsync(wsUri, new WebSocket.Listener() {
            @Override public @Nullable CompletionStage<?> onBinary(WebSocket ws, ByteBuffer part, boolean last) {
                var chunk = new byte[part.remaining()];
                part.get(chunk);
                buf.writeBytes(chunk);
                if (last) {
                    packets.add(buf.toByteArray());
                    buf.reset();
                }
                ws.request(1);
                return null;
            }
        }).orTimeout(5, TimeUnit.SECONDS).join();
    }

    /// Awaits the next binary packet from the WebSocket queue.
    private static byte[] takePacket(BlockingQueue<byte[]> packets) {
        try {
            @Nullable byte[] pkt = packets.poll(5, TimeUnit.SECONDS);
            if (pkt == null) throw new IllegalStateException("Timed out waiting for raster packet");
            return pkt;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    /// Acknowledges one unified Opcode 1 packet.
    private static void ack(WebSocket ws, long surfaceId, byte[] packet) {
        long frameId = ByteBuffer.wrap(packet).getLong(9);
        ws.sendText("""
                {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                """.formatted(surfaceId, frameId), true).join();
    }

    /// Decompresses all dirty-rectangle payloads in a unified Opcode 1 packet to measure decode latency.
    private static void decodePacketBytes(byte[] packet) {
        var b = ByteBuffer.wrap(packet);
        b.position(26);
        int copyCount = Short.toUnsignedInt(b.getShort());
        int rectCount = Short.toUnsignedInt(b.getShort());
        b.position(b.position() + copyCount * 24);
        for (int i = 0; i < rectCount; i++) {
            b.position(b.position() + 16);
            int enc = Byte.toUnsignedInt(b.get());
            int len = b.getInt();
            int start = b.position();
            if (enc == 1) {
                int uncomp = ByteBuffer.wrap(packet, start + 1, 4).getInt();
                decodeLZ4(packet, start + 5, len - 5, new byte[uncomp]);
            } else if (enc == 2) {
                int uncomp = ByteBuffer.wrap(packet, start + 1, 4).getInt();
                var inf = new Inflater(true);
                try {
                    inf.setInput(packet, start + 5, len - 5);
                    inf.inflate(new byte[uncomp]);
                } catch (DataFormatException ex) {
                    throw new IllegalStateException(ex);
                } finally {
                    inf.end();
                }
            }
            b.position(start + len);
        }
    }

    /// Minimal LZ4 block decoder matching {@code client/raster.js}.
    private static void decodeLZ4(byte[] src, int offset, int length, byte[] dst) {
        int sp = offset;
        int end = offset + length;
        int dp = 0;
        while (sp < end) {
            int token = src[sp++] & 0xFF;
            int lit = token >>> 4;
            if (lit == 15) {
                int ext;
                do {
                    ext = src[sp++] & 0xFF;
                    lit += ext;
                } while (ext == 255);
            }
            System.arraycopy(src, sp, dst, dp, lit);
            sp += lit;
            dp += lit;
            if (sp == end) break;
            int off = (src[sp] & 0xFF) | ((src[sp + 1] & 0xFF) << 8);
            sp += 2;
            int ml = (token & 0x0F) + 4;
            if ((token & 0x0F) == 15) {
                int ext;
                do {
                    ext = src[sp++] & 0xFF;
                    ml += ext;
                } while (ext == 255);
            }
            int ref = dp - off;
            for (int i = 0; i < ml; i++) dst[dp++] = dst[ref++];
        }
    }
}
