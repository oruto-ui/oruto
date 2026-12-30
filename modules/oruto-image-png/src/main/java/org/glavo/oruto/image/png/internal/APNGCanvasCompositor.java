package org.glavo.oruto.image.png.internal;

import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.glavo.oruto.image.png.internal.PNG.*;

/// Stateful APNG canvas compositor supporting 8-bit and 16-bit RGBA, all three dispose ops,
/// both blend ops, lazy previous-region backup, and forward/backward random-access frame seeking.
@NotNullByDefault
public final class APNGCanvasCompositor implements AutoCloseable {
    /// Root container metadata.
    private final PNGMetadata metadata;
    /// Output destination policy.
    private final PNGOutput output;
    /// Ordered animation frames.
    private final List<APNGFrameControl> frames;
    /// Working canvas format ({@code RGBA8_UNORM} or {@code RGBA16_UNORM}).
    private final PixelFormat workFormat;
    /// Bytes per channel (1 for 8-bit, 2 for 16-bit).
    private final int channelBytes;
    /// Working full-size canvas buffer.
    private @Nullable PixelBuffer canvas;
    /// Lazy backup buffer for {@code DISPOSE_OP_PREVIOUS}.
    private @Nullable PixelBuffer previousBackup;
    /// Next frame index to render onto {@link #canvas}.
    private int nextIndex;
    /// Whether the most recently rendered frame had a pending disposal action.
    private @Nullable APNGFrameControl pendingDispose;

    /// Initializes the compositor for an animated PNG stream.
    public APNGCanvasCompositor(PNGMetadata metadata, PNGOutput output) {
        this.metadata = metadata;
        this.output = output;
        this.frames = metadata.apngFrames();
        this.workFormat = metadata.depth == 16 ? PixelFormat.RGBA16_UNORM : PixelFormat.RGBA8_UNORM;
        this.channelBytes = workFormat == PixelFormat.RGBA16_UNORM ? 2 : 1;
        this.canvas = PixelBuffer.allocateHeap(
                metadata.width, metadata.height, workFormat, AlphaMode.STRAIGHT, output.space());
    }

    /// Resets the canvas to transparent black and rewinds to frame 0.
    public void reset() {
        var c = requireCanvas();
        c.segment().fill((byte) 0);
        nextIndex = 0;
        pendingDispose = null;
    }

    /// Decodes and returns the frame at {@code targetIndex}, seeking forward or replaying from 0.
    public ImageFrame decodeFrame(MemorySegment source, int targetIndex) {
        if (targetIndex < 0 || targetIndex >= frames.size()) {
            throw new IndexOutOfBoundsException(targetIndex);
        }
        if (targetIndex < nextIndex) {
            reset();
        }
        while (nextIndex < targetIndex) {
            applyFrame(source, frames.get(nextIndex++), false);
        }
        return java.util.Objects.requireNonNull(applyFrame(source, frames.get(nextIndex++), true));
    }

    /// Decodes one frame, optionally snapshotting the composited canvas into a caller-owned frame.
    private @Nullable ImageFrame applyFrame(MemorySegment source, APNGFrameControl fc, boolean emitSnapshot) {
        check(output.options().cancellationToken());
        var c = requireCanvas();

        // Apply disposal from the previous frame before rendering the new frame.
        if (pendingDispose != null) {
            applyDisposal(c, pendingDispose);
            pendingDispose = null;
        }

        // Save the sub-rect if this frame requests DISPOSE_PREVIOUS (except frame 0 -> BACKGROUND per spec).
        if (fc.disposeOp == DISPOSE_PREVIOUS && fc.index > 0) {
            savePrevious(c, fc);
        }

        // Decode subframe pixels directly into a straight RGBA working buffer.
        var subMeta = metadata.subframe(fc.width, fc.height);
        var subOpts = DecodeOptions.builder()
                .preferredPixelFormat(workFormat)
                .preferredAlphaMode(AlphaMode.STRAIGHT)
                .maxDimension(output.options().maxDimension())
                .maxPixelBytes(output.options().maxPixelBytes())
                .cancellationToken(output.options().cancellationToken())
                .build();
        var subOutput = new PNGOutput(subOpts, new IntRect(0, 0, fc.width, fc.height),
                workFormat, AlphaMode.STRAIGHT, output.space());
        try (var rows = new PNGRows(subMeta, subOutput, false)) {
            for (var range : fc.dataRanges()) {
                int fed = 0;
                while (fed < range.payloadLength()) {
                    fed += rows.supply(source, range.payloadOffset() + fed, range.payloadLength() - fed);
                    rows.pump();
                }
            }
            rows.verifyEnd();
            try (var subFrame = rows.takeFrame()) {
                composite(c, subFrame.pixels(), fc);
            }
        }

        pendingDispose = fc;
        if (!emitSnapshot) {
            return null;
        }
        return snapshot(c, fc);
    }

    /// Ensures the working canvas has not been closed.
    private PixelBuffer requireCanvas() {
        if (canvas == null) {
            throw new IllegalStateException("APNG compositor closed");
        }
        return canvas;
    }

    /// Snapshots {@code fc}'s canvas region before compositing so {@code DISPOSE_PREVIOUS} can restore it.
    private void savePrevious(PixelBuffer c, APNGFrameControl fc) {
        if (previousBackup == null
                || previousBackup.width() != c.width() || previousBackup.height() != c.height()) {
            if (previousBackup != null) previousBackup.close();
            previousBackup = PixelBuffer.allocateHeap(
                    c.width(), c.height(), workFormat, AlphaMode.STRAIGHT, output.space());
        }
        long copyBytes = (long) fc.width * workFormat.bytesPerPixel();
        long xOff = (long) fc.xOffset * workFormat.bytesPerPixel();
        for (int y = 0; y < fc.height; y++) {
            long off = c.rowOffset(fc.yOffset + y) + xOff;
            MemorySegment.copy(c.segment(), off, previousBackup.segment(), off, copyBytes);
        }
    }

    /// Applies post-frame disposal to the working canvas.
    private void applyDisposal(PixelBuffer c, APNGFrameControl fc) {
        long rowBytes = (long) fc.width * workFormat.bytesPerPixel();
        long xOff = (long) fc.xOffset * workFormat.bytesPerPixel();
        if (fc.disposeOp == DISPOSE_PREVIOUS && fc.index > 0 && previousBackup != null) {
            for (int y = 0; y < fc.height; y++) {
                long off = c.rowOffset(fc.yOffset + y) + xOff;
                MemorySegment.copy(previousBackup.segment(), off, c.segment(), off, rowBytes);
            }
        } else if (fc.disposeOp == DISPOSE_BACKGROUND
                || (fc.disposeOp == DISPOSE_PREVIOUS && fc.index == 0)) {
            for (int y = 0; y < fc.height; y++) {
                long off = c.rowOffset(fc.yOffset + y) + xOff;
                c.segment().asSlice(off, rowBytes).fill((byte) 0);
            }
        }
    }

    /// Composites {@code src} onto {@code dst} at {@code (fc.xOffset, fc.yOffset)}.
    private void composite(PixelBuffer dst, PixelBuffer src, APNGFrameControl fc) {
        int bpp = workFormat.bytesPerPixel();
        long copyBytes = (long) fc.width * bpp;
        long dstXOff = (long) fc.xOffset * bpp;
        var dstSeg = dst.segment();
        var srcSeg = src.segment();
        if (fc.blendOp == BLEND_SOURCE) {
            for (int y = 0; y < fc.height; y++) {
                MemorySegment.copy(srcSeg, src.rowOffset(y),
                        dstSeg, dst.rowOffset(fc.yOffset + y) + dstXOff, copyBytes);
            }
            return;
        }
        // BLEND_OP_OVER (Porter-Duff Source-Over in straight RGBA).
        if (channelBytes == 1) {
            for (int y = 0; y < fc.height; y++) {
                long dRow = dst.rowOffset(fc.yOffset + y) + dstXOff;
                long sRow = src.rowOffset(y);
                for (int x = 0; x < fc.width; x++) {
                    long doff = dRow + (long) x * 4;
                    long soff = sRow + (long) x * 4;
                    int sa = srcSeg.get(JAVA_BYTE, soff + 3) & 255;
                    if (sa == 0) continue;
                    if (sa == 255) {
                        MemorySegment.copy(srcSeg, soff, dstSeg, doff, 4);
                        continue;
                    }
                    int sr = srcSeg.get(JAVA_BYTE, soff) & 255;
                    int sg = srcSeg.get(JAVA_BYTE, soff + 1) & 255;
                    int sb = srcSeg.get(JAVA_BYTE, soff + 2) & 255;
                    int dr = dstSeg.get(JAVA_BYTE, doff) & 255;
                    int dg = dstSeg.get(JAVA_BYTE, doff + 1) & 255;
                    int db = dstSeg.get(JAVA_BYTE, doff + 2) & 255;
                    int da = dstSeg.get(JAVA_BYTE, doff + 3) & 255;
                    double saF = sa / 255.0, daF = da / 255.0;
                    double outA = saF + daF * (1.0 - saF);
                    double inv = outA > 0.0 ? 1.0 / outA : 0.0;
                    int or = clamp8((sr * saF + dr * daF * (1.0 - saF)) * inv);
                    int og = clamp8((sg * saF + dg * daF * (1.0 - saF)) * inv);
                    int ob = clamp8((sb * saF + db * daF * (1.0 - saF)) * inv);
                    int oa = clamp8(outA * 255.0);
                    dstSeg.set(JAVA_BYTE, doff, (byte) or);
                    dstSeg.set(JAVA_BYTE, doff + 1, (byte) og);
                    dstSeg.set(JAVA_BYTE, doff + 2, (byte) ob);
                    dstSeg.set(JAVA_BYTE, doff + 3, (byte) oa);
                }
            }
        } else {
            var shortLayout = java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;
            for (int y = 0; y < fc.height; y++) {
                long dRow = dst.rowOffset(fc.yOffset + y) + dstXOff;
                long sRow = src.rowOffset(y);
                for (int x = 0; x < fc.width; x++) {
                    long doff = dRow + (long) x * 8;
                    long soff = sRow + (long) x * 8;
                    int sa = Short.toUnsignedInt(srcSeg.get(shortLayout, soff + 6));
                    if (sa == 0) continue;
                    if (sa == 65535) {
                        MemorySegment.copy(srcSeg, soff, dstSeg, doff, 8);
                        continue;
                    }
                    int sr = Short.toUnsignedInt(srcSeg.get(shortLayout, soff));
                    int sg = Short.toUnsignedInt(srcSeg.get(shortLayout, soff + 2));
                    int sb = Short.toUnsignedInt(srcSeg.get(shortLayout, soff + 4));
                    int dr = Short.toUnsignedInt(dstSeg.get(shortLayout, doff));
                    int dg = Short.toUnsignedInt(dstSeg.get(shortLayout, doff + 2));
                    int db = Short.toUnsignedInt(dstSeg.get(shortLayout, doff + 4));
                    int da = Short.toUnsignedInt(dstSeg.get(shortLayout, doff + 6));
                    double saF = sa / 65535.0, daF = da / 65535.0;
                    double outA = saF + daF * (1.0 - saF);
                    double inv = outA > 0.0 ? 1.0 / outA : 0.0;
                    dstSeg.set(shortLayout, doff, (short) clamp16((sr * saF + dr * daF * (1.0 - saF)) * inv));
                    dstSeg.set(shortLayout, doff + 2, (short) clamp16((sg * saF + dg * daF * (1.0 - saF)) * inv));
                    dstSeg.set(shortLayout, doff + 4, (short) clamp16((sb * saF + db * daF * (1.0 - saF)) * inv));
                    dstSeg.set(shortLayout, doff + 6, (short) clamp16(outA * 65535.0));
                }
            }
        }
    }

    /// Snapshots the requested region, format, and alpha mode from the working canvas.
    private ImageFrame snapshot(PixelBuffer c, APNGFrameControl fc) {
        var crop = output.crop();
        var dst = output.allocate();
        try {
            var srcSeg = c.segment();
            var dstSeg = dst.segment();
            boolean sameFormat = output.format() == workFormat && output.alpha() == AlphaMode.STRAIGHT;
            if (sameFormat) {
                long copyBytes = (long) crop.width() * workFormat.bytesPerPixel();
                long srcXOff = (long) crop.x() * workFormat.bytesPerPixel();
                for (int y = 0; y < crop.height(); y++) {
                    MemorySegment.copy(srcSeg, c.rowOffset(crop.y() + y) + srcXOff,
                            dstSeg, dst.rowOffset(y), copyBytes);
                }
            } else if (workFormat == PixelFormat.RGBA8_UNORM
                    && (output.format() == PixelFormat.RGBA8_UNORM || output.format() == PixelFormat.BGRA8_UNORM)) {
                int red = output.format() == PixelFormat.RGBA8_UNORM ? 0 : 2;
                boolean premult = output.alpha() == AlphaMode.PREMULTIPLIED;
                for (int y = 0; y < crop.height(); y++) {
                    long sRow = c.rowOffset(crop.y() + y) + (long) crop.x() * 4;
                    long dRow = dst.rowOffset(y);
                    for (int x = 0; x < crop.width(); x++) {
                        long s = sRow + (long) x * 4;
                        long d = dRow + (long) x * 4;
                        int r = srcSeg.get(JAVA_BYTE, s) & 255;
                        int g = srcSeg.get(JAVA_BYTE, s + 1) & 255;
                        int b = srcSeg.get(JAVA_BYTE, s + 2) & 255;
                        int a = srcSeg.get(JAVA_BYTE, s + 3) & 255;
                        if (premult) {
                            r = (r * a + 127) / 255;
                            g = (g * a + 127) / 255;
                            b = (b * a + 127) / 255;
                        }
                        dstSeg.set(JAVA_BYTE, d + red, (byte) r);
                        dstSeg.set(JAVA_BYTE, d + 1, (byte) g);
                        dstSeg.set(JAVA_BYTE, d + 2 - red, (byte) b);
                        dstSeg.set(JAVA_BYTE, d + 3, (byte) a);
                    }
                }
            } else {
                // General fallback for RGBA16 <-> RGBA8 conversions.
                var shortLayout = java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;
                int red = output.format() == PixelFormat.BGRA8_UNORM ? 2 : 0;
                boolean dst16 = output.format() == PixelFormat.RGBA16_UNORM;
                boolean premult = output.alpha() == AlphaMode.PREMULTIPLIED;
                for (int y = 0; y < crop.height(); y++) {
                    long sRow = c.rowOffset(crop.y() + y) + (long) crop.x() * workFormat.bytesPerPixel();
                    long dRow = dst.rowOffset(y);
                    for (int x = 0; x < crop.width(); x++) {
                        long s = sRow + (long) x * workFormat.bytesPerPixel();
                        int r, g, b, a;
                        if (channelBytes == 2) {
                            r = Short.toUnsignedInt(srcSeg.get(shortLayout, s));
                            g = Short.toUnsignedInt(srcSeg.get(shortLayout, s + 2));
                            b = Short.toUnsignedInt(srcSeg.get(shortLayout, s + 4));
                            a = Short.toUnsignedInt(srcSeg.get(shortLayout, s + 6));
                        } else {
                            r = (srcSeg.get(JAVA_BYTE, s) & 255) * 257;
                            g = (srcSeg.get(JAVA_BYTE, s + 1) & 255) * 257;
                            b = (srcSeg.get(JAVA_BYTE, s + 2) & 255) * 257;
                            a = (srcSeg.get(JAVA_BYTE, s + 3) & 255) * 257;
                        }
                        if (premult) {
                            r = (int) (((long) r * a + 32767) / 65535);
                            g = (int) (((long) g * a + 32767) / 65535);
                            b = (int) (((long) b * a + 32767) / 65535);
                        }
                        long d = dRow + (long) x * output.format().bytesPerPixel();
                        if (dst16) {
                            dstSeg.set(shortLayout, d, (short) r);
                            dstSeg.set(shortLayout, d + 2, (short) g);
                            dstSeg.set(shortLayout, d + 4, (short) b);
                            dstSeg.set(shortLayout, d + 6, (short) a);
                        } else {
                            dstSeg.set(JAVA_BYTE, d + red, (byte) ((r + 128) / 257));
                            dstSeg.set(JAVA_BYTE, d + 1, (byte) ((g + 128) / 257));
                            dstSeg.set(JAVA_BYTE, d + 2 - red, (byte) ((b + 128) / 257));
                            dstSeg.set(JAVA_BYTE, d + 3, (byte) ((a + 128) / 257));
                        }
                    }
                }
            }
            return new ImageFrame(dst, fc.durationNanos, fc.index);
        } catch (RuntimeException | Error failure) {
            dst.close();
            throw failure;
        }
    }

    private static int clamp8(double v) {
        return Math.clamp(Math.round((float) v), 0, 255);
    }

    private static int clamp16(double v) {
        return Math.clamp(Math.round((float) v), 0, 65535);
    }

    /// Releases working canvas and backup buffers.
    @Override
    public void close() {
        if (previousBackup != null) {
            previousBackup.close();
            previousBackup = null;
        }
        if (canvas != null) {
            canvas.close();
            canvas = null;
        }
    }
}
