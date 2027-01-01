package org.glavo.oruto.image.system.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.ByteOrder;
import java.util.List;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Windows Imaging Component ({@code windowscodecs.dll}) FFM backend with balanced COM lifetime management.
@NotNullByDefault
final class Win32WICBackend implements SystemImageBackend {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final int COINIT_MULTITHREADED = 0x0;
    private static final int S_OK = 0;
    private static final int S_FALSE = 1;
    private static final int RPC_E_CHANGED_MODE = 0x80010106;
    private static final int CLSCTX_INPROC_SERVER = 0x1;
    private static final int WIC_DECODE_METADATA_CACHE_ON_LOAD = 0x1;

    /// CLSID_WICImagingFactory {CACAF262-9370-4615-A13B-9F5539DA4C0A}.
    private static final byte[] CLSID_WIC_FACTORY = guid(
            0xCACAF262, 0x9370, 0x4615, 0xA1, 0x3B, 0x9F, 0x55, 0x39, 0xDA, 0x4C, 0x0A);
    /// IID_IWICImagingFactory {EC5EC8A9-C395-4314-9C77-54D7A935FF70}.
    private static final byte[] IID_WIC_FACTORY = guid(
            0xEC5EC8A9, 0xC395, 0x4314, 0x9C, 0x77, 0x54, 0xD7, 0xA9, 0x35, 0xFF, 0x70);
    /// GUID_WICPixelFormat32bppRGBA {F5C7AD2D-6A8D-43DD-A7A8-A29935261AE9}.
    private static final byte[] GUID_RGBA32 = guid(
            0xF5C7AD2D, 0x6A8D, 0x43DD, 0xA7, 0xA8, 0xA2, 0x99, 0x35, 0x26, 0x1A, 0xE9);
    /// GUID_WICPixelFormat32bppPRGBA {3CC4A650-A527-4D37-A916-3142C7EBEDBA}.
    private static final byte[] GUID_PRGBA32 = guid(
            0x3CC4A650, 0xA527, 0x4D37, 0xA9, 0x16, 0x31, 0x42, 0xC7, 0xEB, 0xED, 0xBA);
    /// GUID_WICPixelFormat32bppBGRA {6FDDC324-4E03-4BFE-B185-3D77768DC90F}.
    private static final byte[] GUID_BGRA32 = guid(
            0x6FDDC324, 0x4E03, 0x4BFE, 0xB1, 0x85, 0x3D, 0x77, 0x76, 0x8D, 0xC9, 0x0F);
    /// GUID_WICPixelFormat32bppPBGRA {6FDDC324-4E03-4BFE-B185-3D77768DC910}.
    private static final byte[] GUID_PBGRA32 = guid(
            0x6FDDC324, 0x4E03, 0x4BFE, 0xB1, 0x85, 0x3D, 0x77, 0x76, 0x8D, 0xC9, 0x10);

    private static final @Unmodifiable List<ImageFormat> FORMATS = List.of(
            ImageFormat.BMP, ImageFormat.ICO, ImageFormat.GIF, ImageFormat.WEBP,
            ImageFormat.AVIF, ImageFormat.HEIF, ImageFormat.JXL, ImageFormat.JPEG, ImageFormat.PNG);

    private final MethodHandle coInitializeEx;
    private final MethodHandle coUninitialize;
    private final MethodHandle coCreateInstance;

    private static final FunctionDescriptor DESC_RELEASE =
            FunctionDescriptor.of(JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_CREATE_OUT =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
    private static final FunctionDescriptor DESC_INIT_MEM =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor DESC_CREATE_DECODER_STREAM =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_GET_FRAME =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_GET_SIZE =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor DESC_CONV_INIT =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_DOUBLE, JAVA_INT);
    private static final FunctionDescriptor DESC_COPY_PIXELS =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS);

    /// Cached unbound COM vtable downcalls honoring Windows stdcall options on 32-bit x86.
    @NotNullByDefault
    private static final class COMCalls {
        private static final Linker.Option[] OPTIONS = WindowsABI.options();
        static final MethodHandle RELEASE = LINKER.downcallHandle(DESC_RELEASE, OPTIONS);
        static final MethodHandle CREATE_OUT = LINKER.downcallHandle(DESC_CREATE_OUT, OPTIONS);
        static final MethodHandle INIT_MEM = LINKER.downcallHandle(DESC_INIT_MEM, OPTIONS);
        static final MethodHandle CREATE_DECODER_STREAM = LINKER.downcallHandle(DESC_CREATE_DECODER_STREAM, OPTIONS);
        static final MethodHandle GET_FRAME = LINKER.downcallHandle(DESC_GET_FRAME, OPTIONS);
        static final MethodHandle GET_SIZE = LINKER.downcallHandle(DESC_GET_SIZE, OPTIONS);
        static final MethodHandle CONV_INIT = LINKER.downcallHandle(DESC_CONV_INIT, OPTIONS);
        static final MethodHandle COPY_PIXELS = LINKER.downcallHandle(DESC_COPY_PIXELS, OPTIONS);
    }

    private Win32WICBackend(MethodHandle coInitializeEx, MethodHandle coUninitialize, MethodHandle coCreateInstance) {
        this.coInitializeEx = coInitializeEx;
        this.coUninitialize = coUninitialize;
        this.coCreateInstance = coCreateInstance;
    }

    /// Attempts to bind {@code ole32.dll} COM entry points on Windows.
    static @Nullable Win32WICBackend tryCreate() {
        try {
            if (!WindowsABI.isSupported()) {
                return null;
            }
            var options = WindowsABI.options();
            var arena = Arena.global();
            var ole32 = SymbolLookup.libraryLookup("ole32.dll", arena);
            var wic = SymbolLookup.libraryLookup("windowscodecs.dll", arena);
            if (wic.find("WICCreateImagingFactory_Proxy").isEmpty() && ole32.find("CoCreateInstance").isEmpty()) {
                return null;
            }
            var coInit = LINKER.downcallHandle(ole32.findOrThrow("CoInitializeEx"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT), options);
            var coUninit = LINKER.downcallHandle(ole32.findOrThrow("CoUninitialize"),
                    FunctionDescriptor.ofVoid(), options);
            var coCreate = LINKER.downcallHandle(ole32.findOrThrow("CoCreateInstance"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS), options);
            return new Win32WICBackend(coInit, coUninit, coCreate);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public @Unmodifiable List<ImageFormat> supportedFormats() {
        return FORMATS;
    }

    @Override
    public ImageHeader readHeader(ImageFormat format, MemorySegment source) {
        try (var session = open(format, source, DecodeOptions.defaults())) {
            return session.header();
        }
    }

    @Override
    public ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options) {
        return new WICSession(format, source, options);
    }

    private static byte[] guid(int d1, int d2, int d3, int... d4) {
        byte[] g = new byte[16];
        var seg = MemorySegment.ofArray(g);
        seg.set(JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 0, d1);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 4, (short) d2);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 6, (short) d3);
        for (int i = 0; i < 8; i++) g[8 + i] = (byte) d4[i];
        return g;
    }

    private static MemorySegment vtableSlot(MemorySegment comPtr, int index) {
        var self = comPtr.reinterpret(ADDRESS.byteSize());
        var vtable = self.get(ADDRESS, 0).reinterpret((index + 1L) * ADDRESS.byteSize());
        return vtable.get(ADDRESS, index * ADDRESS.byteSize());
    }

    private static void safeRelease(MemorySegment comPtr) {
        if (comPtr.equals(MemorySegment.NULL)) return;
        try {
            int ignored = (int) COMCalls.RELEASE.invokeExact(vtableSlot(comPtr, 2), comPtr);
        } catch (Throwable ignored) {
        }
    }

    /// COM-scoped decoding session holding native factory, stream, and decoder until {@link #close()}.
    @NotNullByDefault
    private final class WICSession implements ImageDecodeSession {
        private final ImageFormat format;
        private final DecodeOptions options;
        private final Arena arena;
        private final boolean uninitCom;
        private final MemorySegment factory;
        private final MemorySegment stream;
        private final MemorySegment decoder;
        private final ImageHeader header;
        private int nextIndex;
        private boolean closed;

        WICSession(ImageFormat format, MemorySegment source, DecodeOptions options) {
            this.format = format;
            this.options = options;
            this.arena = Arena.ofConfined();
            boolean shouldUninit = false;
            MemorySegment fPtr = MemorySegment.NULL;
            MemorySegment sPtr = MemorySegment.NULL;
            MemorySegment dPtr = MemorySegment.NULL;
            try {
                int hrInit = (int) coInitializeEx.invokeExact(MemorySegment.NULL, COINIT_MULTITHREADED);
                if (hrInit == S_OK || hrInit == S_FALSE) {
                    shouldUninit = true;
                } else if (hrInit != RPC_E_CHANGED_MODE) {
                    throw new UnsupportedImageFormatException("COM initialization failed: 0x" + Integer.toHexString(hrInit));
                }

                var clsidSeg = arena.allocateFrom(JAVA_BYTE, CLSID_WIC_FACTORY);
                var iidSeg = arena.allocateFrom(JAVA_BYTE, IID_WIC_FACTORY);
                var outPtr = arena.allocate(ADDRESS);
                int hr = (int) coCreateInstance.invokeExact(clsidSeg, MemorySegment.NULL, CLSCTX_INPROC_SERVER, iidSeg, outPtr);
                if (hr != S_OK) {
                    throw new UnsupportedImageFormatException("IWICImagingFactory unavailable: 0x" + Integer.toHexString(hr));
                }
                fPtr = outPtr.get(ADDRESS, 0);

                // CreateStream (vtable slot 14)
                hr = (int) COMCalls.CREATE_OUT.invokeExact(vtableSlot(fPtr, 14), fPtr, outPtr);
                if (hr != S_OK) throw new UnsupportedImageFormatException("IWICImagingFactory::CreateStream failed");
                sPtr = outPtr.get(ADDRESS, 0);

                // Copy source bytes into confined native memory for IWICStream::InitializeFromMemory (slot 16).
                long byteSize = source.byteSize();
                if (byteSize > Integer.MAX_VALUE) {
                    throw new ImageLimitExceededException("Image exceeds WIC 2 GiB memory stream limit");
                }
                var nativeBytes = arena.allocate(Math.max(1L, byteSize));
                if (byteSize > 0) MemorySegment.copy(source, 0, nativeBytes, 0, byteSize);
                hr = (int) COMCalls.INIT_MEM.invokeExact(vtableSlot(sPtr, 16), sPtr, nativeBytes, (int) byteSize);
                if (hr != S_OK) throw new CorruptImageException("IWICStream::InitializeFromMemory failed");

                // CreateDecoderFromStream (vtable slot 4)
                hr = (int) COMCalls.CREATE_DECODER_STREAM.invokeExact(
                        vtableSlot(fPtr, 4), fPtr, sPtr, MemorySegment.NULL, WIC_DECODE_METADATA_CACHE_ON_LOAD, outPtr);
                if (hr != S_OK) {
                    throw new UnsupportedImageFormatException("WIC could not decode " + format.id()
                            + " (HRESULT 0x" + Integer.toHexString(hr) + ")");
                }
                dPtr = outPtr.get(ADDRESS, 0);

                // GetFrameCount (vtable slot 12)
                var countBuf = arena.allocate(JAVA_INT);
                hr = (int) COMCalls.CREATE_OUT.invokeExact(vtableSlot(dPtr, 12), dPtr, countBuf);
                if (hr != S_OK) throw new CorruptImageException("IWICBitmapDecoder::GetFrameCount failed");
                int frameCount = Math.max(1, countBuf.get(JAVA_INT, 0));

                // Inspect frame 0 dimensions.
                int[] dims = queryFrameSize(dPtr, 0);
                var container = format.equals(ImageFormat.GIF) && frameCount > 1 ? ContainerKind.ANIMATED
                        : format.equals(ImageFormat.ICO) && frameCount > 1 ? ContainerKind.MULTI_IMAGE
                        : ContainerKind.SINGLE;

                this.uninitCom = shouldUninit;
                this.factory = fPtr;
                this.stream = sPtr;
                this.decoder = dPtr;
                this.header = new ImageHeader(format, container, dims[0], dims[1],
                        PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ImageOrientation.NORMAL,
                        ImageColorInfo.SRGB, frameCount, 0, List.of(), List.of());
            } catch (RuntimeException | Error ex) {
                safeRelease(dPtr);
                safeRelease(sPtr);
                safeRelease(fPtr);
                if (shouldUninit) {
                    try { coUninitialize.invokeExact(); } catch (Throwable ignored) {}
                }
                arena.close();
                throw ex;
            } catch (Throwable t) {
                safeRelease(dPtr);
                safeRelease(sPtr);
                safeRelease(fPtr);
                if (shouldUninit) {
                    try { coUninitialize.invokeExact(); } catch (Throwable ignored) {}
                }
                arena.close();
                var ex = new UnsupportedImageFormatException("WIC invocation failed");
                ex.initCause(t);
                throw ex;
            }
        }

        private int[] queryFrameSize(MemorySegment decPtr, int frameIndex) throws Throwable {
            var outPtr = arena.allocate(ADDRESS);
            int hr = (int) COMCalls.GET_FRAME.invokeExact(vtableSlot(decPtr, 13), decPtr, frameIndex, outPtr);
            if (hr != S_OK) throw new CorruptImageException("IWICBitmapDecoder::GetFrame failed");
            var framePtr = outPtr.get(ADDRESS, 0);
            try {
                var wBuf = arena.allocate(JAVA_INT);
                var hBuf = arena.allocate(JAVA_INT);
                hr = (int) COMCalls.GET_SIZE.invokeExact(vtableSlot(framePtr, 3), framePtr, wBuf, hBuf);
                if (hr != S_OK) throw new CorruptImageException("IWICBitmapFrameDecode::GetSize failed");
                return new int[]{wBuf.get(JAVA_INT, 0), hBuf.get(JAVA_INT, 0)};
            } finally {
                safeRelease(framePtr);
            }
        }

        @Override
        public ImageHeader header() {
            return header;
        }

        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            if (closed) throw new IllegalStateException("WIC session closed");
            if (nextIndex >= header.frameCount()) return null;
            return decodeFrame(nextIndex++);
        }

        @Override
        public ImageFrame decodeFrame(int index) {
            if (closed) throw new IllegalStateException("WIC session closed");
            if (index < 0 || index >= header.frameCount()) throw new IndexOutOfBoundsException(index);
            MemorySegment framePtr = MemorySegment.NULL;
            MemorySegment convPtr = MemorySegment.NULL;
            try (var callArena = Arena.ofConfined()) {
                var outPtr = callArena.allocate(ADDRESS);
                int hr = (int) COMCalls.GET_FRAME.invokeExact(vtableSlot(decoder, 13), decoder, index, outPtr);
                if (hr != S_OK) throw new CorruptImageException("WIC GetFrame failed");
                framePtr = outPtr.get(ADDRESS, 0);

                var wBuf = callArena.allocate(JAVA_INT);
                var hBuf = callArena.allocate(JAVA_INT);
                hr = (int) COMCalls.GET_SIZE.invokeExact(vtableSlot(framePtr, 3), framePtr, wBuf, hBuf);
                if (hr != S_OK) throw new CorruptImageException("WIC GetSize failed");
                int w = wBuf.get(JAVA_INT, 0);
                int h = hBuf.get(JAVA_INT, 0);
                if (w <= 0 || h <= 0 || w > options.maxDimension() || h > options.maxDimension()
                        || (long) w * h * 4L > options.maxPixelBytes()) {
                    throw new ImageLimitExceededException("WIC image exceeds decode limits");
                }

                // CreateFormatConverter (vtable slot 10)
                hr = (int) COMCalls.CREATE_OUT.invokeExact(vtableSlot(factory, 10), factory, outPtr);
                if (hr != S_OK) throw new UnsupportedImageFormatException("WIC CreateFormatConverter failed");
                convPtr = outPtr.get(ADDRESS, 0);

                var dstFmt = options.preferredPixelFormat() == PixelFormat.BGRA8_UNORM
                        ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;
                var dstAlpha = options.preferredAlphaMode() == AlphaMode.PREMULTIPLIED
                        ? AlphaMode.PREMULTIPLIED : AlphaMode.STRAIGHT;
                byte[] guidBytes = dstFmt == PixelFormat.BGRA8_UNORM
                        ? (dstAlpha == AlphaMode.PREMULTIPLIED ? GUID_PBGRA32 : GUID_BGRA32)
                        : (dstAlpha == AlphaMode.PREMULTIPLIED ? GUID_PRGBA32 : GUID_RGBA32);
                var guidSeg = callArena.allocateFrom(JAVA_BYTE, guidBytes);

                // IWICFormatConverter::Initialize (vtable slot 8)
                hr = (int) COMCalls.CONV_INIT.invokeExact(
                        vtableSlot(convPtr, 8), convPtr, framePtr, guidSeg, 0, MemorySegment.NULL, 0.0, 0);
                if (hr != S_OK) throw new UnsupportedImageFormatException("WIC pixel format conversion failed");

                int stride = w * 4;
                int totalBytes = Math.multiplyExact(stride, h);
                var nativePixels = callArena.allocate(totalBytes);
                // IWICFormatConverter::CopyPixels (vtable slot 7)
                hr = (int) COMCalls.COPY_PIXELS.invokeExact(
                        vtableSlot(convPtr, 7), convPtr, MemorySegment.NULL, stride, totalBytes, nativePixels);
                if (hr != S_OK) throw new CorruptImageException("WIC CopyPixels failed");

                var out = options.allocator().allocate(w, h, dstFmt, dstAlpha, ColorSpace.SRGB);
                try {
                    for (int y = 0; y < h; y++) {
                        MemorySegment.copy(nativePixels, (long) y * stride, out.segment(), out.rowOffset(y), stride);
                    }
                    long duration = format.equals(ImageFormat.GIF) ? 100_000_000L : 0L;
                    return new ImageFrame(out, duration, index);
                } catch (RuntimeException | Error ex) {
                    out.close();
                    throw ex;
                }
            } catch (RuntimeException | Error ex) {
                throw ex;
            } catch (Throwable t) {
                var ex = new CorruptImageException("WIC frame decode failed");
                ex.initCause(t);
                throw ex;
            } finally {
                safeRelease(convPtr);
                safeRelease(framePtr);
            }
        }

        @Override
        public void reset() {
            if (closed) throw new IllegalStateException("WIC session closed");
            nextIndex = 0;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            safeRelease(decoder);
            safeRelease(stream);
            safeRelease(factory);
            if (uninitCom) {
                try { coUninitialize.invokeExact(); } catch (Throwable ignored) {}
            }
            arena.close();
        }
    }
}
