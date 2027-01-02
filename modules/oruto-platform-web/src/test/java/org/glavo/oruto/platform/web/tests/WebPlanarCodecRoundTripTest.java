package org.glavo.oruto.platform.web.tests;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.glavo.oruto.platform.web.internal.protocol.WebRasterEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Cross-language round-trip tests validating Java {@link WebRasterEncoder} against {@code client/raster.js} in Node.js.
@NotNullByDefault
final class WebPlanarCodecRoundTripTest {
    /// Verifies bit-exact RGBA reconstruction across codecs, predictors, and workloads using Node.js.
    @Test void javaToNodeRoundTripAndMalformedRejection(@TempDir Path tempDir) throws Exception {
        Path rasterJs = locateRasterJs();
        var encoder = new WebRasterEncoder();

        // Build diverse synthetic workloads: UI text stripes, smooth gradient, translucent overlay, tiny rect, random noise.
        var workloads = List.of(
                new Workload("text_ui", 128, 64, makeTextUI(128, 64)),
                new Workload("gradient", 96, 64, makeGradient(96, 64)),
                new Workload("translucent", 80, 48, makeTranslucentOverlay(80, 48)),
                new Workload("tiny", 16, 16, makeGradient(16, 16)),
                new Workload("noise", 64, 64, makeNoise(64, 64))
        );

        var script = new StringBuilder();
        script.append("import assert from 'node:assert/strict';\n");
        script.append("import fs from 'node:fs';\n");
        script.append("import zlib from 'node:zlib';\n");
        script.append("import {pathToFileURL} from 'node:url';\n");
        script.append("const raster = await import(pathToFileURL(")
                .append(jsString(rasterJs.toAbsolutePath().toString()))
                .append(").href);\n");

        int caseIndex = 0;
        int[] predictors = {
                WebRasterEncoder.PREDICTOR_NONE,
                WebRasterEncoder.PREDICTOR_SUB_LEFT,
                WebRasterEncoder.PREDICTOR_UP_PREV_ROW
        };
        int[] encodings = {
                WebRasterEncoder.ENCODING_RAW_RGBA,
                WebRasterEncoder.ENCODING_PLANAR_LZ4,
                WebRasterEncoder.ENCODING_PLANAR_DEFLATE
        };

        for (var wl : workloads) {
            byte[] srcBytes = wl.rgba;
            var seg = MemorySegment.ofArray(srcBytes);
            Path rawPath = tempDir.resolve(wl.name + ".raw");
            Files.write(rawPath, srcBytes);

            for (int enc : encodings) {
                for (boolean greenDec : new boolean[]{false, true}) {
                    for (int pred : predictors) {
                        if (enc == WebRasterEncoder.ENCODING_RAW_RGBA && (greenDec || pred != WebRasterEncoder.PREDICTOR_NONE)) {
                            continue;
                        }
                        var encoded = encoder.encodeRect(seg, 0L, wl.width * 4, 0, 0, wl.width, wl.height,
                                enc, greenDec, pred, 1);
                        if (wl.width * wl.height <= WebRasterEncoder.TINY_RECT_MAX_PIXELS) {
                            assertEquals(WebRasterEncoder.ENCODING_RAW_RGBA, encoded.encoding(),
                                    "Tiny rects must use RAW_RGBA");
                        }
                        if (wl.name.equals("noise") && enc == WebRasterEncoder.ENCODING_PLANAR_LZ4) {
                            assertEquals(WebRasterEncoder.ENCODING_RAW_RGBA, encoded.encoding(),
                                    "Incompressible noise must fall back to RAW_RGBA");
                        }
                        byte[] packet = WebRasterEncoder.assemblePacket(
                                42L, caseIndex + 1L, wl.width, wl.height, true, List.of(), List.of(encoded));
                        Path pktPath = tempDir.resolve("case-" + caseIndex + ".bin");
                        Files.write(pktPath, packet);
                        // Also cross-check with our independent Java decoder.
                        var javaDecoded = RasterTestDecoder.decode(packet);
                        assertArrayEquals(srcBytes, javaDecoded.rects().getFirst().rgba(),
                                "Java mismatch for " + wl.name + " enc=" + enc + " green=" + greenDec + " pred=" + pred);

                        script.append("{ const pktBuf = fs.readFileSync(").append(jsString(pktPath.toString())).append(");\n")
                                .append("  const expected = new Uint8Array(fs.readFileSync(").append(jsString(rawPath.toString())).append("));\n")
                                .append("  const ab = pktBuf.buffer.slice(pktBuf.byteOffset, pktBuf.byteOffset + pktBuf.byteLength);\n")
                                .append("  const pkt = raster.decodeRasterPacket(ab);\n")
                                .append("  assert.ok(pkt, 'decodeRasterPacket failed for case ").append(caseIndex).append("');\n")
                                .append("  assert.equal(pkt.rects.length, 1);\n")
                                .append("  const r = pkt.rects[0];\n")
                                .append("  assert.equal(r.encoding, ").append(encoded.encoding()).append(");\n")
                                .append("  const out = new Uint8Array(r.w * r.h * 4);\n")
                                .append("  if (r.encoding === raster.ENCODING_RAW_RGBA) {\n")
                                .append("    out.set(r.payload);\n")
                                .append("  } else if (r.encoding === raster.ENCODING_PLANAR_LZ4) {\n")
                                .append("    const planar = new Uint8Array(r.uncompressedBytes);\n")
                                .append("    assert.equal(raster.decodeLZ4Block(r.payload, planar, r.uncompressedBytes), true);\n")
                                .append("    assert.equal(raster.unfilterPlanarToRGBA(planar, r.w, r.h, r.planarFlags, out), true);\n")
                                .append("  } else if (r.encoding === raster.ENCODING_PLANAR_DEFLATE) {\n")
                                .append("    const planar = new Uint8Array(zlib.inflateRawSync(r.payload));\n")
                                .append("    assert.equal(planar.length, r.uncompressedBytes);\n")
                                .append("    assert.equal(raster.unfilterPlanarToRGBA(planar, r.w, r.h, r.planarFlags, out), true);\n")
                                .append("  }\n")
                                .append("  assert.deepEqual(out, expected, 'pixel mismatch case ").append(caseIndex).append("');\n")
                                .append("}\n");
                        caseIndex++;
                    }
                }
            }
        }

        // Verify strict rejection of truncated packet, trailing garbage, and malicious LZ4 back-references.
        script.append("assert.equal(raster.decodeLZ4Block(new Uint8Array([0x10, 1, 0, 0]), new Uint8Array(8), 8), false);\n");
        script.append("assert.equal(raster.decodeLZ4Block(new Uint8Array([0x10, 1, 5, 0]), new Uint8Array(8), 8), false);\n");
        script.append("assert.equal(raster.decodeLZ4Block(new Uint8Array([0x53, 1, 2, 3, 4, 5, 1, 0]), new Uint8Array(11), 11), false);\n");
        script.append("console.log('ROUND_TRIP_OK:' + ").append(caseIndex).append(");\n");

        Path scriptPath = tempDir.resolve("roundtrip.mjs");
        Files.writeString(scriptPath, script.toString(), StandardCharsets.UTF_8);

        var process = new ProcessBuilder("node", scriptPath.toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Node.js round-trip timed out");
        assertEquals(0, process.exitValue(), "Node.js verification failed:\n" + output);
        assertTrue(output.contains("ROUND_TRIP_OK:" + caseIndex), "Unexpected output:\n" + output);
    }

    /// Named RGBA8 pixel workload for round-trip verification.
    @NotNullByDefault
    private record Workload(String name, int width, int height, byte[] rgba) {}

    /// Locates {@code client/raster.js} relative to the module working directory.
    private static Path locateRasterJs() throws IOException {
        for (String candidate : List.of(
                "src/main/resources/org/glavo/oruto/platform/web/client/raster.js",
                "modules/oruto-platform-web/src/main/resources/org/glavo/oruto/platform/web/client/raster.js")) {
            Path p = Path.of(candidate);
            if (Files.isRegularFile(p)) return p;
        }
        throw new IOException("Cannot locate client/raster.js from " + Path.of("").toAbsolutePath());
    }

    /// Quotes a file path as a JavaScript string literal.
    private static String jsString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /// Builds a high-contrast opaque UI panel with neutral chrome and text-like stripes.
    private static byte[] makeTextUI(int w, int h) {
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean stripe = (y % 12 >= 3 && y % 12 <= 7) && (x % 7 >= 2 && x % 7 <= 4);
                int c = stripe ? 32 : (y < 16 ? 238 : 248);
                int off = (y * w + x) * 4;
                rgba[off] = (byte) c;
                rgba[off + 1] = (byte) c;
                rgba[off + 2] = (byte) (c + (stripe ? 4 : 0));
                rgba[off + 3] = (byte) 255;
            }
        }
        return rgba;
    }

    /// Builds a smooth opaque color gradient.
    private static byte[] makeGradient(int w, int h) {
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int off = (y * w + x) * 4;
                rgba[off] = (byte) ((x * 255) / Math.max(1, w - 1));
                rgba[off + 1] = (byte) ((y * 255) / Math.max(1, h - 1));
                rgba[off + 2] = (byte) (((x + y) * 127) / Math.max(1, w + h - 2));
                rgba[off + 3] = (byte) 255;
            }
        }
        return rgba;
    }

    /// Builds a translucent RGBA overlay with varying alpha values.
    private static byte[] makeTranslucentOverlay(int w, int h) {
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int off = (y * w + x) * 4;
                rgba[off] = (byte) (40 + (x % 60));
                rgba[off + 1] = (byte) (80 + (y % 40));
                rgba[off + 2] = (byte) 180;
                rgba[off + 3] = (byte) ((x < w / 2) ? 140 : 255);
            }
        }
        return rgba;
    }

    /// Builds deterministic pseudo-random incompressible RGBA bytes.
    private static byte[] makeNoise(int w, int h) {
        byte[] rgba = new byte[w * h * 4];
        new Random(0x5EED1234L).nextBytes(rgba);
        return rgba;
    }
}
