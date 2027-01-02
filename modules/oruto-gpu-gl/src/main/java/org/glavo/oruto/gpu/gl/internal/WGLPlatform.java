package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.win32.abi.WindowsABI;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;

/// Windows WGL OpenGL 3.3 Core context and swapchain platform glue using pure-Java FFM.
@NotNullByDefault
final class WGLPlatform implements GLPlatform {
    // Win32 / WGL constants.
    private static final int CS_OWNDC = 0x0020;
    private static final int WS_OVERLAPPED = 0x00000000;
    private static final int PFD_DOUBLEBUFFER = 0x00000001;
    private static final int PFD_DRAW_TO_WINDOW = 0x00000004;
    private static final int PFD_SUPPORT_OPENGL = 0x00000020;
    private static final int PFD_TYPE_RGBA = 0;
    private static final int PFD_MAIN_PLANE = 0;
    private static final int ERROR_CLASS_ALREADY_EXISTS = 1410;

    private static final int WGL_DRAW_TO_WINDOW_ARB = 0x2001;
    private static final int WGL_SUPPORT_OPENGL_ARB = 0x2010;
    private static final int WGL_DOUBLE_BUFFER_ARB = 0x2011;
    private static final int WGL_PIXEL_TYPE_ARB = 0x2013;
    private static final int WGL_TYPE_RGBA_ARB = 0x202B;
    private static final int WGL_COLOR_BITS_ARB = 0x2014;
    private static final int WGL_ALPHA_BITS_ARB = 0x201B;
    private static final int WGL_FRAMEBUFFER_SRGB_CAPABLE_ARB = 0x20A9;

    private static final int WGL_CONTEXT_MAJOR_VERSION_ARB = 0x2091;
    private static final int WGL_CONTEXT_MINOR_VERSION_ARB = 0x2092;
    private static final int WGL_CONTEXT_PROFILE_MASK_ARB = 0x9126;
    private static final int WGL_CONTEXT_CORE_PROFILE_BIT_ARB = 0x00000001;

    /// Native WNDCLASSEXW layout and pointer sentinel policy.
    private static final WGLClassLayout LAYOUT = WGLClassLayout.forPointerSize((int) ADDRESS.byteSize());
    /// Hidden helper window class registered once per process.
    private static final String HELPER_CLASS = "OrutoWglHelperWindow";
    /// Shared native linker.
    private static final Linker LINKER = Linker.nativeLinker();
    /// Guards one-time helper class registration.
    private static final Object CLASS_LOCK = new Object();
    /// True once `HELPER_CLASS` has been registered successfully.
    private static volatile boolean classRegistered;

    private final SymbolLookup opengl32;
    private final MethodHandle getModuleHandleW;
    private final MethodHandle registerClassExW;
    private final MethodHandle createWindowExW;
    private final MethodHandle destroyWindow;
    private final MethodHandle getDC;
    private final MethodHandle releaseDC;
    private final MethodHandle getPixelFormat;
    private final MethodHandle choosePixelFormat;
    private final MethodHandle setPixelFormat;
    private final MethodHandle swapBuffers;
    private final MethodHandle wglCreateContext;
    private final MethodHandle wglDeleteContext;
    private final MethodHandle wglMakeCurrent;
    private final MethodHandle wglGetProcAddress;
    private final @Nullable MethodHandle wglChoosePixelFormatARB;
    private final @Nullable MethodHandle wglSwapIntervalEXT;

    /// Persistent hidden helper window owning the device's default HDC.
    private MemorySegment dummyHwnd;
    /// Persistent device HDC paired with `hglrc`.
    private MemorySegment dummyHdc;
    /// OpenGL 3.3 Core context handle shared across the device and its window swapchains.
    private MemorySegment hglrc;
    /// Currently bound HDC to skip redundant `wglMakeCurrent` calls.
    private long currentHdc;
    /// Cached swap interval state for `wglSwapIntervalEXT`.
    private int currentSwapInterval = -1;
    /// Whether this platform instance has been disposed.
    private boolean closed;

    /// Bootstraps a WGL OpenGL 3.3 Core context on a hidden dummy window.
    static WGLPlatform open() {
        WindowsABI.requireSupported();
        return new WGLPlatform();
    }

    /// Initializes system libraries, resolves WGL extension entry points, and creates the 3.3 Core context.
    private WGLPlatform() {
        var arena = Arena.global();
        opengl32 = SymbolLookup.libraryLookup(systemDll("opengl32.dll"), arena);
        var gdi32 = SymbolLookup.libraryLookup(systemDll("gdi32.dll"), arena);
        var user32 = SymbolLookup.libraryLookup(systemDll("user32.dll"), arena);
        var kernel32 = SymbolLookup.libraryLookup(systemDll("kernel32.dll"), arena);

        getModuleHandleW = bind(kernel32, "GetModuleHandleW", FunctionDescriptor.of(ADDRESS, ADDRESS));
        registerClassExW = bind(user32, "RegisterClassExW", FunctionDescriptor.of(JAVA_SHORT, ADDRESS));
        createWindowExW = bind(user32, "CreateWindowExW",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT,
                        JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        destroyWindow = bind(user32, "DestroyWindow", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getDC = bind(user32, "GetDC", FunctionDescriptor.of(ADDRESS, ADDRESS));
        releaseDC = bind(user32, "ReleaseDC", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        var defWindowProcW = user32.find("DefWindowProcW").orElseThrow();

        getPixelFormat = bind(gdi32, "GetPixelFormat", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        choosePixelFormat = bind(gdi32, "ChoosePixelFormat", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        setPixelFormat = bind(gdi32, "SetPixelFormat", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
        swapBuffers = bind(gdi32, "SwapBuffers", FunctionDescriptor.of(JAVA_INT, ADDRESS));

        wglCreateContext = bind(opengl32, "wglCreateContext", FunctionDescriptor.of(ADDRESS, ADDRESS));
        wglDeleteContext = bind(opengl32, "wglDeleteContext", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        wglMakeCurrent = bind(opengl32, "wglMakeCurrent", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        wglGetProcAddress = bind(opengl32, "wglGetProcAddress", FunctionDescriptor.of(ADDRESS, ADDRESS));

        var hInstance = invokeGetModuleHandle(MemorySegment.NULL);
        registerHelperClass(hInstance, defWindowProcW);

        // Step 1: Bootstrap legacy context on a temporary hidden window to load WGL ARB extensions.
        MemorySegment tempHwnd = createHelperWindow(hInstance);
        MemorySegment tempHdc = MemorySegment.NULL;
        MemorySegment tempCtx = MemorySegment.NULL;
        @Nullable MethodHandle chooseArb;
        @Nullable MethodHandle createAttribsArb;
        @Nullable MethodHandle swapExt;
        try {
            tempHdc = invokeGetDC(tempHwnd);
            if (tempHdc.address() == 0) throw new IllegalStateException("GetDC failed for WGL bootstrap window");
            applyLegacyPixelFormat(tempHdc);
            tempCtx = invokeWGLCreateContext(tempHdc);
            if (tempCtx.address() == 0) throw new IllegalStateException("wglCreateContext failed");
            if (!invokeWGLMakeCurrent(tempHdc, tempCtx)) {
                throw new IllegalStateException("wglMakeCurrent failed during WGL bootstrap");
            }
            chooseArb = bindWGLExt("wglChoosePixelFormatARB",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
            createAttribsArb = bindWGLExt("wglCreateContextAttribsARB",
                    FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
            swapExt = bindWGLExt("wglSwapIntervalEXT", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        } finally {
            invokeWGLMakeCurrent(MemorySegment.NULL, MemorySegment.NULL);
            if (tempCtx.address() != 0) invokeWGLDeleteContext(tempCtx);
            if (tempHdc.address() != 0) invokeReleaseDC(tempHwnd, tempHdc);
            invokeDestroyWindow(tempHwnd);
        }
        if (createAttribsArb == null) {
            throw new UnsupportedOperationException("WGL_ARB_create_context is unavailable");
        }
        wglChoosePixelFormatARB = chooseArb;
        wglSwapIntervalEXT = swapExt;

        // Step 2: Create the persistent hidden window and real OpenGL 3.3 Core context.
        dummyHwnd = createHelperWindow(hInstance);
        dummyHdc = MemorySegment.NULL;
        hglrc = MemorySegment.NULL;
        try {
            dummyHdc = invokeGetDC(dummyHwnd);
            if (dummyHdc.address() == 0) throw new IllegalStateException("GetDC failed for WGL device window");
            applyBestPixelFormat(dummyHdc);
            try (var local = Arena.ofConfined()) {
                // Request OpenGL 4.3 Core first so compute shaders and SSBOs are exposed when supported.
                var attribs43 = local.allocateFrom(JAVA_INT,
                        WGL_CONTEXT_MAJOR_VERSION_ARB, 4,
                        WGL_CONTEXT_MINOR_VERSION_ARB, 3,
                        WGL_CONTEXT_PROFILE_MASK_ARB, WGL_CONTEXT_CORE_PROFILE_BIT_ARB,
                        0);
                hglrc = invokeCreateContextAttribs(createAttribsArb, dummyHdc, MemorySegment.NULL, attribs43);
                if (hglrc.address() == 0) {
                    var attribs33 = local.allocateFrom(JAVA_INT,
                            WGL_CONTEXT_MAJOR_VERSION_ARB, 3,
                            WGL_CONTEXT_MINOR_VERSION_ARB, 3,
                            WGL_CONTEXT_PROFILE_MASK_ARB, WGL_CONTEXT_CORE_PROFILE_BIT_ARB,
                            0);
                    hglrc = invokeCreateContextAttribs(createAttribsArb, dummyHdc, MemorySegment.NULL, attribs33);
                }
            }
            if (hglrc.address() == 0) {
                throw new UnsupportedOperationException("OpenGL 3.3 Core context creation failed");
            }
            if (!invokeWGLMakeCurrent(dummyHdc, hglrc)) {
                throw new IllegalStateException("wglMakeCurrent failed for OpenGL 3.3 Core context");
            }
            currentHdc = dummyHdc.address();
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Registers the hidden `CS_OWNDC` helper window class once per process.
    private void registerHelperClass(MemorySegment hInstance, MemorySegment defWindowProcW) {
        if (classRegistered) return;
        synchronized (CLASS_LOCK) {
            if (classRegistered) return;
            try (var local = Arena.ofConfined()) {
                var className = local.allocateFrom(HELPER_CLASS, StandardCharsets.UTF_16LE);
                var wc = local.allocate(LAYOUT.size(), LAYOUT.align());
                wc.set(JAVA_INT, 0, LAYOUT.size());
                wc.set(JAVA_INT, 4, CS_OWNDC);
                wc.set(ADDRESS, LAYOUT.lpfnWndProcOffset(), defWindowProcW);
                wc.set(ADDRESS, LAYOUT.hInstanceOffset(), hInstance);
                wc.set(ADDRESS, LAYOUT.lpszClassNameOffset(), className);
                short atom = (short) registerClassExW.invokeExact(wc);
                // Tolerate pre-registration if another classloader/run registered the same class name.
                if (atom == 0) {
                    var kernel32 = SymbolLookup.libraryLookup(systemDll("kernel32.dll"), local);
                    var getLastError = bind(kernel32, "GetLastError", FunctionDescriptor.of(JAVA_INT));
                    int err = (int) getLastError.invokeExact();
                    if (err != ERROR_CLASS_ALREADY_EXISTS) {
                        throw new IllegalStateException("RegisterClassExW failed: " + err);
                    }
                }
                classRegistered = true;
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable t) {
                throw new IllegalStateException("RegisterClassExW failed", t);
            }
        }
    }

    /// Creates a 1x1 hidden Win32 helper window owned by this platform instance.
    private MemorySegment createHelperWindow(MemorySegment hInstance) {
        try (var local = Arena.ofConfined()) {
            var className = local.allocateFrom(HELPER_CLASS, StandardCharsets.UTF_16LE);
            var title = local.allocateFrom("", StandardCharsets.UTF_16LE);
            var hwnd = (MemorySegment) createWindowExW.invokeExact(
                    0, className, title, WS_OVERLAPPED,
                    0, 0, 1, 1,
                    MemorySegment.NULL, MemorySegment.NULL, hInstance, MemorySegment.NULL);
            if (hwnd.address() == 0) throw new IllegalStateException("CreateWindowExW failed for WGL helper");
            return hwnd;
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("CreateWindowExW failed", t);
        }
    }

    /// Selects and applies a legacy 32-bit RGBA double-buffered pixel format.
    private void applyLegacyPixelFormat(MemorySegment hdc) {
        try (var local = Arena.ofConfined()) {
            var pfd = fillPfd(local);
            int format = (int) choosePixelFormat.invokeExact(hdc, pfd);
            if (format == 0) throw new IllegalStateException("ChoosePixelFormat failed");
            int ok = (int) setPixelFormat.invokeExact(hdc, format, pfd);
            if (ok == 0) throw new IllegalStateException("SetPixelFormat failed");
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Pixel format setup failed", t);
        }
    }

    /// Prefers `wglChoosePixelFormatARB` with sRGB capability, falling back to non-sRGB and legacy PFD.
    private void applyBestPixelFormat(MemorySegment hdc) {
        if (wglChoosePixelFormatARB != null) {
            try (var local = Arena.ofConfined()) {
                var pfd = fillPfd(local);
                var pf = local.allocate(JAVA_INT);
                var count = local.allocate(JAVA_INT);
                var withSrgb = local.allocateFrom(JAVA_INT,
                        WGL_DRAW_TO_WINDOW_ARB, 1,
                        WGL_SUPPORT_OPENGL_ARB, 1,
                        WGL_DOUBLE_BUFFER_ARB, 1,
                        WGL_PIXEL_TYPE_ARB, WGL_TYPE_RGBA_ARB,
                        WGL_COLOR_BITS_ARB, 32,
                        WGL_ALPHA_BITS_ARB, 8,
                        WGL_FRAMEBUFFER_SRGB_CAPABLE_ARB, 1,
                        0);
                int ok = (int) wglChoosePixelFormatARB.invokeExact(hdc, withSrgb, MemorySegment.NULL, 1, pf, count);
                if (ok == 0 || count.get(JAVA_INT, 0) == 0) {
                    var basic = local.allocateFrom(JAVA_INT,
                            WGL_DRAW_TO_WINDOW_ARB, 1,
                            WGL_SUPPORT_OPENGL_ARB, 1,
                            WGL_DOUBLE_BUFFER_ARB, 1,
                            WGL_PIXEL_TYPE_ARB, WGL_TYPE_RGBA_ARB,
                            WGL_COLOR_BITS_ARB, 32,
                            WGL_ALPHA_BITS_ARB, 8,
                            0);
                    ok = (int) wglChoosePixelFormatARB.invokeExact(hdc, basic, MemorySegment.NULL, 1, pf, count);
                }
                if (ok != 0 && count.get(JAVA_INT, 0) > 0) {
                    int setOk = (int) setPixelFormat.invokeExact(hdc, pf.get(JAVA_INT, 0), pfd);
                    if (setOk != 0) return;
                }
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable t) {
                throw new IllegalStateException("wglChoosePixelFormatARB failed", t);
            }
        }
        applyLegacyPixelFormat(hdc);
    }

    /// Populates a 40-byte Win32 `PIXELFORMATDESCRIPTOR`.
    private static MemorySegment fillPfd(Arena arena) {
        var pfd = arena.allocate(40, 4);
        pfd.set(JAVA_SHORT, 0, (short) 40);
        pfd.set(JAVA_SHORT, 2, (short) 1);
        pfd.set(JAVA_INT, 4, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER);
        pfd.set(JAVA_BYTE, 8, (byte) PFD_TYPE_RGBA);
        pfd.set(JAVA_BYTE, 9, (byte) 32);
        pfd.set(JAVA_BYTE, 23, (byte) 0);
        pfd.set(JAVA_BYTE, 24, (byte) 0);
        pfd.set(JAVA_BYTE, 26, (byte) PFD_MAIN_PLANE);
        return pfd;
    }

    /// Checks WGL sentinel addresses (`0, 1, 2, 3, -1L`) and falls back to `opengl32.dll`.
    @Override public MemorySegment procAddress(String name) {
        try (var local = Arena.ofConfined()) {
            var cname = local.allocateFrom(name);
            var addr = (MemorySegment) wglGetProcAddress.invokeExact(cname);
            long raw = addr.address();
            if (!LAYOUT.isMissing(raw)) {
                return addr;
            }
        } catch (Throwable ignored) {
            // Fall through to opengl32.dll lookup.
        }
        return opengl32.find(name).orElse(MemorySegment.NULL);
    }

    /// Binds an optional WGL extension handle during bootstrap.
    private @Nullable MethodHandle bindWGLExt(String name, FunctionDescriptor descriptor) {
        var addr = procAddress(name);
        return addr.address() == 0 ? null : LINKER.downcallHandle(addr, descriptor, WindowsABI.options());
    }

    /// Rebinds the OpenGL 3.3 Core context to the device's persistent hidden HDC when needed.
    @Override public void makeDeviceContextCurrent() {
        if (closed) return;
        long target = dummyHdc.address();
        if (currentHdc == target) return;
        if (!invokeWGLMakeCurrent(dummyHdc, hglrc)) {
            throw new IllegalStateException("wglMakeCurrent failed restoring device context");
        }
        currentHdc = target;
    }

    /// Desktop OpenGL 3.3 Core requires `GL_FRAMEBUFFER_SRGB`.
    @Override public boolean isGLES() { return false; }

    /// Descriptive platform identifier.
    @Override public String platformName() { return "WGL"; }

    /// Attaches a borrowed Win32 `HWND` for presentation via `SwapBuffers`.
    @Override public NativeSurface createSurface(Surface window, int width, int height, FramePacingConfig pacing) {
        @Nullable var handles = window.queryCapability(NativeHandleCapability.class);
        if (handles == null || handles.nativeHandle() == 0) {
            throw new IllegalStateException("Window lacks native Win32 HWND");
        }
        var kind = handles.nativeSurfaceKind();
        if (kind != NativeSurfaceKind.WIN32_HWND && kind != NativeSurfaceKind.UNKNOWN) {
            throw new IllegalStateException("Unsupported Win32 surface kind: " + kind);
        }
        var hwnd = MemorySegment.ofAddress(handles.nativeHandle());
        var hdc = invokeGetDC(hwnd);
        if (hdc.address() == 0) throw new IllegalStateException("GetDC failed for swapchain HWND");
        try {
            // Win32 forbids calling SetPixelFormat more than once on the same window/HDC.
            if (invokeGetPixelFormat(hdc) == 0) {
                applyBestPixelFormat(hdc);
            }
            return new Win32Surface(hwnd, hdc);
        } catch (RuntimeException | Error failure) {
            invokeReleaseDC(hwnd, hdc);
            throw failure;
        }
    }

    /// Resolves a system DLL under System32 with a safe fallback if SystemRoot is absent.
    private static Path systemDll(String name) {
        return org.glavo.oruto.win32.abi.Win32Libraries.system32Dll(name);
    }

    /// Queries the pixel format already selected on an HDC, or 0 if unset.
    private int invokeGetPixelFormat(MemorySegment hdc) {
        try { return (int) getPixelFormat.invokeExact(hdc); } catch (Throwable t) { throw rethrow(t); }
    }

    /// Releases the OpenGL 3.3 Core context and persistent hidden helper window.
    @Override public void close() {
        if (closed) return;
        closed = true;
        currentHdc = 0;
        if (hglrc.address() != 0) {
            invokeWGLMakeCurrent(MemorySegment.NULL, MemorySegment.NULL);
            invokeWGLDeleteContext(hglrc);
            hglrc = MemorySegment.NULL;
        }
        if (dummyHdc.address() != 0) {
            invokeReleaseDC(dummyHwnd, dummyHdc);
            dummyHdc = MemorySegment.NULL;
        }
        if (dummyHwnd.address() != 0) {
            invokeDestroyWindow(dummyHwnd);
            dummyHwnd = MemorySegment.NULL;
        }
    }

    /// Borrowed Win32 window surface sharing the device's OpenGL 3.3 Core context.
    @NotNullByDefault
    private final class Win32Surface implements NativeSurface {
        private final MemorySegment hwnd;
        private final MemorySegment hdc;
        private boolean released;

        Win32Surface(MemorySegment hwnd, MemorySegment hdc) {
            this.hwnd = hwnd;
            this.hdc = hdc;
        }

        @Override public void makeCurrent() {
            if (released || closed) return;
            long target = hdc.address();
            if (currentHdc == target) return;
            if (!invokeWGLMakeCurrent(hdc, hglrc)) {
                throw new IllegalStateException("wglMakeCurrent failed for swapchain HDC");
            }
            currentHdc = target;
        }

        @Override public void resize(int width, int height) {
            // Win32 WGL default framebuffer follows HWND client size automatically.
        }

        @Override public void swapBuffers(boolean vsync) {
            int interval = vsync ? 1 : 0;
            if (wglSwapIntervalEXT != null && currentSwapInterval != interval) {
                currentSwapInterval = interval;
                try {
                    int ignored = (int) wglSwapIntervalEXT.invokeExact(interval);
                } catch (Throwable ignored) {
                    // Vsync hint failure never aborts presentation.
                }
            }
            try {
                int ignored = (int) swapBuffers.invokeExact(hdc);
            } catch (Throwable t) {
                throw new IllegalStateException("SwapBuffers failed", t);
            }
        }

        @Override public void close() {
            if (released) return;
            released = true;
            if (!closed && currentHdc == hdc.address()) {
                makeDeviceContextCurrent();
            }
            invokeReleaseDC(hwnd, hdc);
        }
    }

    private static MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(lookup.find(name).orElseThrow(() ->
                new UnsupportedOperationException("Missing Win32 symbol: " + name)), descriptor, WindowsABI.options());
    }

    private MemorySegment invokeGetModuleHandle(MemorySegment name) {
        try { return (MemorySegment) getModuleHandleW.invokeExact(name); } catch (Throwable t) { throw rethrow(t); }
    }

    private MemorySegment invokeGetDC(MemorySegment hwnd) {
        try { return (MemorySegment) getDC.invokeExact(hwnd); } catch (Throwable t) { throw rethrow(t); }
    }

    private void invokeReleaseDC(MemorySegment hwnd, MemorySegment hdc) {
        try { int ignored = (int) releaseDC.invokeExact(hwnd, hdc); } catch (Throwable t) { throw rethrow(t); }
    }

    private void invokeDestroyWindow(MemorySegment hwnd) {
        try { int ignored = (int) destroyWindow.invokeExact(hwnd); } catch (Throwable t) { throw rethrow(t); }
    }

    private MemorySegment invokeWGLCreateContext(MemorySegment hdc) {
        try { return (MemorySegment) wglCreateContext.invokeExact(hdc); } catch (Throwable t) { throw rethrow(t); }
    }

    private void invokeWGLDeleteContext(MemorySegment ctx) {
        try { int ignored = (int) wglDeleteContext.invokeExact(ctx); } catch (Throwable t) { throw rethrow(t); }
    }

    private boolean invokeWGLMakeCurrent(MemorySegment hdc, MemorySegment ctx) {
        try { return ((int) wglMakeCurrent.invokeExact(hdc, ctx)) != 0; } catch (Throwable t) { throw rethrow(t); }
    }

    private static MemorySegment invokeCreateContextAttribs(MethodHandle handle, MemorySegment hdc,
                                                            MemorySegment share, MemorySegment attribs) {
        try { return (MemorySegment) handle.invokeExact(hdc, share, attribs); } catch (Throwable t) { throw rethrow(t); }
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException("WGL call failed", t);
    }
}
