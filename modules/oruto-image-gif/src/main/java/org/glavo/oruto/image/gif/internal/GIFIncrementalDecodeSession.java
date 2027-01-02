package org.glavo.oruto.image.gif.internal;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.DecodeStepResult;
import org.glavo.oruto.image.ImageColorInfo;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.ImageOrientation;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.spi.IncrementalDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.image.DecodeStepKind.*;

/// Streaming incremental GIF87a/GIF89a decoder emitting {@code HEADER_READY}, each {@code FRAME_COMPLETE}
/// as soon as its sub-block chain completes, and {@code END_OF_IMAGE} at the trailer or end of stream.
@NotNullByDefault
public final class GIFIncrementalDecodeSession implements IncrementalDecodeSession {
    /// Decode options enforcing limits and cancellation.
    private final DecodeOptions options;
    /// Cumulative read-only input prefix.
    private MemorySegment source = MemorySegment.NULL;
    /// Parsed Logical Screen Descriptor once header bytes arrive.
    private @Nullable GIFParser.ScreenDescriptor screen;
    /// Reusable canvas compositor created once screen header is ready.
    private @Nullable GIFCanvasCompositor compositor;
    /// Latest metadata snapshot.
    private @Nullable ImageHeader header;
    /// Completed frames seen so far.
    private final List<GIFParser.FrameDescriptor> frames = new ArrayList<>();
    /// Current byte offset inside {@link #source}.
    private long cursor;
    /// Current animation loop count discovered so far.
    private int loopCount = 1;
    /// Pending Graphic Control Extension for the next frame.
    private GIFParser.GraphicControl pendingGCE = GIFParser.GraphicControl.DEFAULT;
    /// Whether the final prefix has been supplied.
    private boolean sealed;
    /// Whether the stream has reached completion.
    private boolean complete;
    /// Whether the session has been closed.
    private boolean closed;

    /// Creates a new incremental session waiting for initial bytes.
    public GIFIncrementalDecodeSession(DecodeOptions options) {
        this.options = Objects.requireNonNull(options);
    }

    /// Replaces the cumulative prefix segment without retaining prior segments.
    @Override
    public void updateData(MemorySegment prefix, boolean endOfStream) {
        checkActive();
        Objects.requireNonNull(prefix);
        if (sealed || complete || prefix.byteSize() < source.byteSize()) {
            throw new IllegalStateException("Input sealed or prefix shortened");
        }
        source = prefix.asReadOnly();
        sealed = endOfStream;
    }

    /// Returns the latest available metadata header, or {@code null} before {@code HEADER_READY}.
    @Override
    public @Nullable ImageHeader header() {
        return header;
    }

    /// Advances the streaming parser by one observable decode step.
    @Override
    public DecodeStepResult stepDecode() {
        checkActive();
        if (complete) {
            return new DecodeStepResult(END_OF_IMAGE, 0, 0, false, header, null);
        }
        try {
            if (screen == null) {
                var parsed = GIFParser.readScreenDescriptor(source, options, !sealed);
                if (parsed == null) {
                    return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, null, null);
                }
                screen = parsed;
                cursor = parsed.firstBlockOffset();
                header = new ImageHeader(
                        ImageFormat.GIF,
                        ContainerKind.SINGLE,
                        parsed.canvasWidth(),
                        parsed.canvasHeight(),
                        PixelFormat.RGBA8_UNORM,
                        AlphaMode.STRAIGHT,
                        ImageOrientation.NORMAL,
                        ImageColorInfo.SRGB,
                        1,
                        loopCount,
                        List.of(),
                        List.of()
                );
                compositor = new GIFCanvasCompositor(
                        parsed.canvasWidth(),
                        parsed.canvasHeight(),
                        options,
                        AlphaMode.STRAIGHT
                );
                return new DecodeStepResult(HEADER_READY, 0, 0, false, header, null);
            }

            long size = source.byteSize();
            while (true) {
                GIFParser.checkCancelled(options.cancellationToken());
                if (cursor >= size) {
                    if (sealed) {
                        if (frames.isEmpty()) {
                            throw new CorruptImageException("Truncated GIF: no image frames");
                        }
                        complete = true;
                        header = GIFParser.buildHeader(screen, loopCount, frames);
                        return new DecodeStepResult(END_OF_IMAGE, screen.canvasHeight(), 0, false, header, null);
                    }
                    return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                }

                int introducer = GIFParser.u8(source, cursor);
                if (introducer == GIFParser.TRAILER) {
                    if (frames.isEmpty()) {
                        throw new CorruptImageException("GIF contains no image frames");
                    }
                    cursor++;
                    complete = true;
                    header = GIFParser.buildHeader(screen, loopCount, frames);
                    return new DecodeStepResult(END_OF_IMAGE, screen.canvasHeight(), 0, false, header, null);
                }

                if (introducer == GIFParser.EXTENSION_INTRODUCER) {
                    if (cursor + 1 >= size) {
                        if (sealed) {
                            throw new CorruptImageException("Truncated GIF extension label");
                        }
                        return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                    }
                    int label = GIFParser.u8(source, cursor + 1);
                    if (label == GIFParser.GCE_LABEL) {
                        var parsed = GIFParser.readGCE(source, cursor + 2, !sealed);
                        if (parsed == null) {
                            return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                        }
                        pendingGCE = parsed.control();
                        cursor = parsed.nextOffset();
                    } else if (label == GIFParser.APP_EXTENSION_LABEL) {
                        var parsed = GIFParser.readApplicationExtension(source, cursor + 2, loopCount, !sealed);
                        if (parsed == null) {
                            return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                        }
                        loopCount = parsed.loopCount();
                        cursor = parsed.nextOffset();
                    } else {
                        long next = GIFParser.skipSubBlocks(source, cursor + 2, !sealed);
                        if (next < 0) {
                            return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                        }
                        cursor = next;
                    }
                    continue;
                }

                if (introducer == GIFParser.IMAGE_DESCRIPTOR) {
                    if (frames.size() >= options.maxFrameCount()) {
                        throw new ImageLimitExceededException(
                                "GIF frame count exceeds limit of " + options.maxFrameCount());
                    }
                    var frameDesc = GIFParser.readFrameDescriptor(
                            source, cursor + 1, frames.size(), pendingGCE, options, !sealed);
                    if (frameDesc == null) {
                        return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
                    }
                    pendingGCE = GIFParser.GraphicControl.DEFAULT;
                    cursor = frameDesc.dataEndOffset();

                    GIFCanvasCompositor active = Objects.requireNonNull(compositor);
                    ImageFrame frame = Objects.requireNonNull(
                            active.renderFrame(source, frameDesc, screen.globalColorTable(), true));
                    frames.add(frameDesc);
                    header = GIFParser.buildHeader(screen, loopCount, frames);
                    return new DecodeStepResult(
                            FRAME_COMPLETE, screen.canvasHeight(), 0, false, header, frame);
                }

                throw new CorruptImageException("Invalid GIF block introducer: 0x" + Integer.toHexString(introducer));
            }
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Checks session lifetime and cooperative cancellation.
    private void checkActive() {
        if (closed) {
            throw new IllegalStateException("GIF incremental session closed");
        }
        GIFParser.checkCancelled(options.cancellationToken());
    }

    /// Releases compositor buffers while leaving all returned frames valid.
    @Override
    public void close() {
        closed = true;
        source = MemorySegment.NULL;
        if (compositor != null) {
            compositor.close();
            compositor = null;
        }
    }
}
