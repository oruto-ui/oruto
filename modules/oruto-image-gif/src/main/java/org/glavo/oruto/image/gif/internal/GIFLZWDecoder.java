package org.glavo.oruto.image.gif.internal;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.CorruptImageException;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Hardened, reusable flat-array GIF LZW decoder supporting deferred clear codes,
/// sub-block boundary straddling, 4-pass interlacing, and strict corruption detection.
@NotNullByDefault
public final class GIFLZWDecoder {
    /// Maximum GIF LZW dictionary size (12-bit codes).
    private static final int MAX_CODES = 4096;
    /// Starting row offsets for the four GIF interlacing passes.
    private static final int[] INTERLACE_START = {0, 4, 2, 1};
    /// Row stride increments for the four GIF interlacing passes.
    private static final int[] INTERLACE_STEP = {8, 8, 4, 2};
    /// Packed opaque black fallback when a code references a missing palette entry.
    private static final int FALLBACK_BLACK = 0x000000FF;

    /// Dictionary parent code links reused across frames.
    private final short[] prefix = new short[MAX_CODES];
    /// Dictionary suffix bytes reused across frames.
    private final byte[] suffix = new byte[MAX_CODES];
    /// Reverse emission stack reused across frames.
    private final byte[] stack = new byte[MAX_CODES];

    /// Creates a decoder with pre-allocated 4096-entry primitive LZW tables.
    public GIFLZWDecoder() {}

    /// Decodes one frame's LZW sub-block chain directly onto the packed {@code 0xRRGGBBAA} canvas.
    /// Pixels outside {@code [0, canvasWidth) x [0, canvasHeight)} are clipped safely, and extra
    /// trailing pixels past {@code frame.width() * frame.height()} are clamped without overflow.
    public void decodeFrame(
            MemorySegment source,
            GIFParser.FrameDescriptor frame,
            int[] palette,
            int[] canvas,
            int canvasWidth,
            int canvasHeight,
            CancellationToken cancellationToken
    ) {
        int minCodeSize = frame.lzwMinCodeSize();
        if (minCodeSize < 2 || minCodeSize > 8) {
            throw new CorruptImageException("Invalid GIF LZW minimum code size: " + minCodeSize);
        }

        int clearCode = 1 << minCodeSize;
        int eoiCode = clearCode + 1;
        int codeSize = minCodeSize + 1;
        int nextCode = eoiCode + 1;
        int prevCode = -1;
        int firstChar = 0;

        for (int i = 0; i < clearCode; i++) {
            prefix[i] = -1;
            suffix[i] = (byte) i;
        }

        int frameWidth = frame.width();
        int frameHeight = frame.height();
        int frameLeft = frame.left();
        int frameTop = frame.top();
        boolean interlaced = frame.interlaced();
        boolean hasTransparency = frame.hasTransparency();
        int transparentIndex = frame.transparentIndex();
        long totalPixels = (long) frameWidth * (long) frameHeight;

        int x = 0;
        int y = 0;
        int pass = 0;
        long pixelsWritten = 0;
        int cancelCheckCounter = 0;

        // Sub-block bit reader state.
        long pos = frame.dataStartOffset();
        long end = frame.dataEndOffset();
        int blockRemaining = 0;
        boolean subBlocksDone = false;
        int bitBuffer = 0;
        int bitCount = 0;

        while (true) {
            while (bitCount < codeSize) {
                if (blockRemaining == 0) {
                    if (subBlocksDone) {
                        break;
                    }
                    if (pos >= end) {
                        throw new CorruptImageException("Unexpected EOF inside GIF LZW sub-block stream");
                    }
                    int blockSize = source.get(JAVA_BYTE, pos++) & 0xFF;
                    if (blockSize == 0) {
                        subBlocksDone = true;
                        break;
                    }
                    if (pos + blockSize > end) {
                        throw new CorruptImageException("Truncated GIF LZW sub-block");
                    }
                    blockRemaining = blockSize;
                }
                int b = source.get(JAVA_BYTE, pos++) & 0xFF;
                blockRemaining--;
                bitBuffer |= (b << bitCount);
                bitCount += 8;
            }

            if (bitCount < codeSize) {
                if (pixelsWritten < totalPixels) {
                    throw new CorruptImageException("Premature end of GIF LZW image data");
                }
                break;
            }

            int code = bitBuffer & ((1 << codeSize) - 1);
            bitBuffer >>>= codeSize;
            bitCount -= codeSize;

            if (code == clearCode) {
                codeSize = minCodeSize + 1;
                nextCode = eoiCode + 1;
                prevCode = -1;
                continue;
            }
            if (code == eoiCode) {
                break;
            }

            int inCode = code;
            int stackTop = 0;

            if (code == nextCode) {
                if (prevCode == -1) {
                    throw new CorruptImageException("Invalid LZW code: KwKwK without previous code");
                }
                stack[stackTop++] = (byte) firstChar;
                code = prevCode;
            } else if (code > nextCode) {
                throw new CorruptImageException("Invalid LZW code " + code + " > nextCode " + nextCode);
            }

            while (code >= clearCode) {
                if (code >= nextCode) {
                    throw new CorruptImageException("Corrupt LZW dictionary reference: " + code);
                }
                if (stackTop >= MAX_CODES) {
                    throw new CorruptImageException("LZW stack overflow or dictionary cycle");
                }
                stack[stackTop++] = suffix[code];
                int p = prefix[code];
                if (p < 0) {
                    throw new CorruptImageException("Corrupt LZW dictionary prefix");
                }
                code = p;
            }

            firstChar = code;
            stack[stackTop++] = (byte) firstChar;

            // Emit decoded palette indices from top of stack down to bottom.
            while (stackTop > 0) {
                int colorIndex = stack[--stackTop] & 0xFF;
                if (pixelsWritten < totalPixels) {
                    if (!hasTransparency || colorIndex != transparentIndex) {
                        int dstX = frameLeft + x;
                        int dstY = frameTop + y;
                        if (dstX >= 0 && dstX < canvasWidth && dstY >= 0 && dstY < canvasHeight) {
                            int rgba = colorIndex < palette.length ? palette[colorIndex] : FALLBACK_BLACK;
                            canvas[dstY * canvasWidth + dstX] = rgba;
                        }
                    }
                    pixelsWritten++;
                    x++;
                    if (x == frameWidth) {
                        x = 0;
                        if (interlaced) {
                            y += INTERLACE_STEP[pass];
                            while (y >= frameHeight && pass < 3) {
                                pass++;
                                y = INTERLACE_START[pass];
                            }
                        } else {
                            y++;
                        }
                    }
                }
                if ((++cancelCheckCounter & 0xFFF) == 0) {
                    GIFParser.checkCancelled(cancellationToken);
                }
            }

            // Deferred clear: once nextCode reaches 4096, hold at 12-bit codes until explicit clearCode or EOI.
            if (prevCode != -1 && nextCode < MAX_CODES) {
                prefix[nextCode] = (short) prevCode;
                suffix[nextCode] = (byte) firstChar;
                nextCode++;
                if (nextCode == (1 << codeSize) && codeSize < 12) {
                    codeSize++;
                }
            }
            prevCode = inCode;
        }
    }
}
