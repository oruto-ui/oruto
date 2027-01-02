package org.glavo.oruto.platform.web.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebPlatformHostProvider;
import org.glavo.oruto.platform.web.WebRasterCompressionMode;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.internal.protocol.WebRasterEncoder;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Tests parallel multi-rect encoding parity, unified {@code WebRegionStreamer} output,
/// and {@code AUTO} adaptive {@code PLANAR_LZ4} <-> {@code PLANAR_DEFLATE} switching.
@NotNullByDefault
final class WebParallelEncodeAndAdaptiveModeTest {
    /// Verifies parallel multi-rect encoding matches serial output bit-for-bit.
    @Test void parallelBatchMatchesSerialBitForBit() {
        var config = WebServerConfig.builder()
                .webGPUEnabled(false)
                .webGL2Enabled(false)
                .rasterCompressionMode(WebRasterCompressionMode.FAST)
                .build();
        try (var host = new WebPlatformHost(config);
             var window = host.createWindow(new WindowDescriptor("Parallel", new Size(640, 360), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            // Trigger initial baseline so backing store matches.
            try (var f = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                f.pixels().fill((byte) 0x22);
                f.present();
            }
            var rects = new IntRect[]{
                    new IntRect(0, 0, 128, 64),
                    new IntRect(200, 10, 128, 64),
                    new IntRect(0, 200, 128, 64),
                    new IntRect(400, 260, 128, 64)
            };
            int totalBytes = 0;
            int[] offsets = new int[rects.length];
            for (int i = 0; i < rects.length; i++) {
                offsets[i] = totalBytes;
                totalBytes += rects[i].width() * rects[i].height() * 4;
            }
            byte[] rows = new byte[totalBytes];
            var rng = new Random(99L);
            for (int i = 0; i < rows.length; i += 4) {
                rows[i] = (byte) ((i / 64) & 0xFF);
                rows[i + 1] = (byte) (((i / 64) + 16) & 0xFF);
                rows[i + 2] = (byte) (rng.nextInt(4) == 0 ? 128 : 32);
                rows[i + 3] = (byte) 255;
            }
            var seg = MemorySegment.ofArray(rows);
            var encoderA = new WebRasterEncoder();
            var encoderB = new WebRasterEncoder();
            var serialRects = new java.util.ArrayList<WebRasterEncoder.EncodedRect>(rects.length);
            for (int i = 0; i < rects.length; i++) {
                var r = rects[i];
                serialRects.add(encoderA.encodeRect(seg, offsets[i], r.width() * 4,
                        r.x(), r.y(), r.width(), r.height(), WebRasterEncoder.ENCODING_PLANAR_LZ4, 1));
            }
            byte[] serialPacket = WebRasterEncoder.assemblePacket(
                    window.surfaceId(), 77L, 640, 360, false, List.of(), serialRects);

            // Also confirm live multi-rect frame over WebSocket decodes identically via parallel path.
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    var baseline = RasterTestDecoder.decode(tab.tile());
                    baseline.ack(tab);

                    try (var f = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                        var mem = f.pixels();
                        for (int i = 0; i < rects.length; i++) {
                            var r = rects[i];
                            for (int row = 0; row < r.height(); row++) {
                                MemorySegment.copy(seg, (long) offsets[i] + (long) row * r.width() * 4,
                                        mem, ((long) (r.y() + row) * 640 + r.x()) * 4, r.width() * 4L);
                            }
                        }
                        f.present(IntDamageRegion.of(List.of(rects)));
                    }
                    byte[] livePacket = tab.tile();
                    var liveDecoded = RasterTestDecoder.decode(livePacket);
                    assertEquals(4, liveDecoded.rects().size());
                    // Compare per-rect payloads & encodings against deterministic serial encoding.
                    var serialDecoded = RasterTestDecoder.decode(serialPacket);
                    for (int i = 0; i < 4; i++) {
                        assertEquals(serialDecoded.rects().get(i).rect(), liveDecoded.rects().get(i).rect());
                        assertEquals(serialDecoded.rects().get(i).encoding(), liveDecoded.rects().get(i).encoding());
                        assertArrayEquals(serialDecoded.rects().get(i).rgba(), liveDecoded.rects().get(i).rgba());
                    }
                    // Verify raw packet bodies match byte-for-byte after the 8-byte frameId field.
                    assertEquals(serialPacket.length, livePacket.length);
                    for (int i = 17; i < serialPacket.length; i++) {
                        assertEquals(serialPacket[i], livePacket[i], "Byte mismatch at offset " + i);
                    }
                    liveDecoded.ack(tab);
                }
            });
            // Keep encoderB referenced to confirm independent encoder reuse works identically.
            var check = encoderB.encodeRect(seg, 0, rects[0].width() * 4, 0, 0, rects[0].width(), rects[0].height(),
                    WebRasterEncoder.ENCODING_PLANAR_LZ4, 1);
            assertArrayEquals(serialRects.getFirst().payload(), check.payload());
        }
    }

    /// Verifies {@code WebRegionStreamer} emits valid unified Opcode 1 packets under {@code FAST} and {@code COMPACT}.
    @Test void regionStreamerEmitsUnifiedOpcode1() {
        var config = WebServerConfig.builder()
                .webGPUEnabled(false)
                .webGL2Enabled(false)
                .rasterCompressionMode(WebRasterCompressionMode.FAST)
                .build();
        try (var host = new WebPlatformHost(config);
             var window = host.createWindow(new WindowDescriptor("Region", new Size(128, 128), true, true))) {
            var regions = Objects.requireNonNull(window.queryCapability(SoftwareRegionPresentCapability.class));
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    try (var session = Objects.requireNonNull(regions.beginFrame(128, 128))) {
                        var r = Objects.requireNonNull(session.acquireRegion(new IntRect(0, 0, 128, 128)));
                        try (r) {
                            r.pixels().fill((byte) 0x80);
                            r.present();
                        }
                        session.commitFrame(IntDamageRegion.of(new IntRect(0, 0, 128, 128)));
                    }
                    var pkt = RasterTestDecoder.decode(tab.tile());
                    assertTrue(pkt.copyRects().isEmpty());
                    assertEquals(1, pkt.rects().size());
                    assertEquals(WebRasterEncoder.ENCODING_PLANAR_LZ4, pkt.rects().getFirst().encoding());
                    assertEquals(0x80808080, pkt.rects().getFirst().pixel(0, 0));
                }
            });
        }
    }

    /// Verifies {@code AUTO} mode switches large rects to {@code PLANAR_DEFLATE} under sustained low throughput
    /// and recovers to {@code PLANAR_LZ4} once throughput improves, even when GPU and WebGL2 are disabled.
    @Test void autoModeAdaptsBetweenLz4AndDeflate() {
        var config = WebServerConfig.builder()
                .webGPUEnabled(false)
                .webGL2Enabled(false)
                .rasterCompressionMode(WebRasterCompressionMode.AUTO)
                .deflateCompressionLevel(1)
                .build();
        try (var host = new WebPlatformHost(config);
             var window = host.createWindow(new WindowDescriptor("Adaptive", new Size(128, 128), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var f = Objects.requireNonNull(frames.acquireFrame(128, 128))) {
                fillGradient(f.pixels(), 128, 128, 0);
                f.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    // Advertise deflateRaw capability with GPU and WebGL2 both disabled.
                    tab.send("""
                            {"type":"client_caps","webgpu":false,"webgl2":false,"gpuApi":"raster","deflateRaw":true}
                            """);
                    var p1 = RasterTestDecoder.decode(tab.tile());
                    assertEquals(WebRasterEncoder.ENCODING_PLANAR_LZ4, p1.rects().getFirst().encoding());

                    // Simulate 3 slow multi-frame ACK backlogs to enter compact mode deterministically.
                    for (int step = 1; step <= 3; step++) {
                        final int s = step;
                        try (var f = Objects.requireNonNull(frames.acquireFrame(128, 128))) {
                            fillGradient(f.pixels(), 128, 128, s * 17);
                            f.present(IntDamageRegion.of(new IntRect(0, 0, 128, 128)));
                        }
                    }
                    // ACK p1 -> should deliver coalesced frame using PLANAR_DEFLATE (128*128 = 16384 >= 4096 px).
                    p1.ack(tab);
                    var pCompact = RasterTestDecoder.decode(tab.tile());
                    assertEquals(WebRasterEncoder.ENCODING_PLANAR_DEFLATE, pCompact.rects().getFirst().encoding(),
                            "AUTO mode should switch large rects to PLANAR_DEFLATE under backlog");
                    pCompact.ack(tab);

                    // Deliver several fast high-throughput frames to recover back to PLANAR_LZ4.
                    // Note: local loopback delivers ~16KB in <1ms (>16 MB/s >> 2.5 MB/s recovery threshold).
                    boolean recovered = false;
                    for (int i = 0; i < 8 && !recovered; i++) {
                        final int seed = 100 + i;
                        try (var f = Objects.requireNonNull(frames.acquireFrame(128, 128))) {
                            fillGradient(f.pixels(), 128, 128, seed);
                            f.present(IntDamageRegion.of(new IntRect(0, 0, 128, 128)));
                        }
                        var pkt = RasterTestDecoder.decode(tab.tile());
                        if (pkt.rects().getFirst().encoding() == WebRasterEncoder.ENCODING_PLANAR_LZ4) {
                            recovered = true;
                        }
                        pkt.ack(tab);
                    }
                    assertTrue(recovered, "AUTO mode should return to PLANAR_LZ4 once throughput recovers");
                }
            });
        }
    }

    /// Verifies {@code web.rasterCompression} option parsing on {@link WebPlatformHostProvider}.
    @Test void providerParsesRasterCompressionOption() {
        var provider = new WebPlatformHostProvider();
        for (String mode : List.of("auto", "fast", "compact")) {
            try (var host = provider.create(Map.of("web.mode", "raster", "web.rasterCompression", mode))) {
                assertNotNull(host.config().rasterCompressionMode());
            }
        }
        assertThrows(IllegalArgumentException.class, () ->
                provider.create(Map.of("web.mode", "raster", "web.rasterCompression", "invalid")));
    }

    /// Fills a 128x128 RGBA8 buffer with a deterministic compressible UI gradient pattern.
    private static void fillGradient(MemorySegment pixels, int w, int h, int seed) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long off = ((long) y * w + x) * 4;
                pixels.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off, (byte) ((x + seed) & 0xFF));
                pixels.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 1, (byte) ((y + seed) & 0xFF));
                pixels.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 2, (byte) (((x ^ y) + seed) & 0xFF));
                pixels.set(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
            }
        }
    }
}
