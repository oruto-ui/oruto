package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.PostSwapBuffersCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;

/// Android, Linux and BSD EGL platform glue supporting OpenGL ES 3.0 and Desktop OpenGL 3.3 Core across
/// Wayland, X11/XCB, and headless Mesa Surfaceless/PBuffer sessions.
@NotNullByDefault
public final class EGLPlatform implements GLPlatform {
    // EGL constants.
    private static final int EGL_SURFACE_TYPE = 0x3033;
    private static final int EGL_WINDOW_BIT = 0x0004;
    private static final int EGL_PBUFFER_BIT = 0x0001;
    private static final int EGL_RED_SIZE = 0x3024;
    private static final int EGL_GREEN_SIZE = 0x3023;
    private static final int EGL_BLUE_SIZE = 0x3022;
    private static final int EGL_ALPHA_SIZE = 0x3021;
    private static final int EGL_RENDERABLE_TYPE = 0x3040;
    /// Compatibility config bit for Android drivers exposing ES3 through ES2 configurations.
    private static final int EGL_OPENGL_ES2_BIT = 0x0004;
    private static final int EGL_OPENGL_ES3_BIT = 0x0040;
    private static final int EGL_OPENGL_BIT = 0x0008;
    private static final int EGL_NONE = 0x3038;
    private static final int EGL_WIDTH = 0x3057;
    private static final int EGL_HEIGHT = 0x3056;
    private static final int EGL_OPENGL_ES_API = 0x30A0;
    private static final int EGL_OPENGL_API = 0x30A2;
    private static final int EGL_CONTEXT_MAJOR_VERSION = 0x3098;
    private static final int EGL_CONTEXT_MINOR_VERSION = 0x30FB;
    private static final int EGL_CONTEXT_OPENGL_PROFILE_MASK = 0x30FD;
    private static final int EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT = 0x00000001;
    /// Khronos GBM platform token.
    public static final int EGL_PLATFORM_GBM_KHR = 0x31D7;
    /// Native pixel format of an EGL configuration.
    private static final int EGL_NATIVE_VISUAL_ID = 0x302E;
    private static final int EGL_PLATFORM_WAYLAND_KHR = 0x31D8;
    private static final int EGL_PLATFORM_XCB_EXT = 0x31DC;
    private static final int EGL_PLATFORM_SURFACELESS_MESA = 0x31DD;

    private static final Linker LINKER = Linker.nativeLinker();

    private final GLProfile api;
    /// Borrowed GBM device or zero for other platforms.
    private final long gbmDevice;
    /// Native format query for GBM.
    private final MethodHandle eglGetConfigAttrib;
    /// EGL 1.4 window constructor.
    private final MethodHandle eglCreateWindowSurface;
    private final @Nullable SymbolLookup fallbackLib;
    private final MethodHandle eglGetDisplay;
    private final @Nullable MethodHandle eglGetPlatformDisplay;
    private final MethodHandle eglInitialize;
    private final MethodHandle eglTerminate;
    private final MethodHandle eglBindAPI;
    private final MethodHandle eglChooseConfig;
    private final MethodHandle eglCreateContext;
    private final MethodHandle eglDestroyContext;
    private final MethodHandle eglCreatePbufferSurface;
    private final @Nullable MethodHandle eglCreatePlatformWindowSurface;
    private final MethodHandle eglDestroySurface;
    private final MethodHandle eglMakeCurrent;
    private final MethodHandle eglSwapBuffers;
    private final MethodHandle eglSwapInterval;
    private final MethodHandle eglGetProcAddress;

    private MemorySegment display = MemorySegment.NULL;
    private MemorySegment context = MemorySegment.NULL;
    private MemorySegment config = MemorySegment.NULL;
    private MemorySegment dummySurface = MemorySegment.NULL;
    private long currentSurfaceAddr = -1;
    private int currentSwapInterval = -1;
    private boolean closed;

    /// Opens an EGL context for the requested OpenGL / GLES profile.
    static EGLPlatform open(GLProfile api) {
        return new EGLPlatform(api, null);
    }

    /// Opens the context on the target's native connection, or a default display for offscreen work.
    EGLPlatform(GLProfile api, @Nullable NativeHandleCapability target) {
        if (target != null && target.nativeSurfaceKind() != NativeSurfaceKind.ANDROID_NATIVE_WINDOW
                && target.nativeDisplayHandle() == 0) {
            throw new IllegalArgumentException("Missing native display handle");
        }
        gbmDevice = target != null && target.nativeSurfaceKind() == NativeSurfaceKind.GBM_SURFACE
                ? target.nativeDisplayHandle() : 0;
        this.api = api;
        var global = Arena.global();
        @Nullable var egl = loadFirstOptional(global, "libEGL.so.1", "libEGL.so");
        if (egl == null) throw new UnsupportedOperationException("No EGL library available");
        fallbackLib = api == GLProfile.GLES_3_0
                ? loadFirstOptional(global, "libGLESv3.so", "libGLESv2.so.2", "libGLESv2.so")
                : loadFirstOptional(global, "libGL.so.1", "libGL.so");

        eglGetDisplay = bind(egl, "eglGetDisplay", FunctionDescriptor.of(ADDRESS, ADDRESS));
        eglGetPlatformDisplay = bindOptional(egl, "eglGetPlatformDisplay",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
        eglInitialize = bind(egl, "eglInitialize", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        eglTerminate = bind(egl, "eglTerminate", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        eglBindAPI = bind(egl, "eglBindAPI", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        eglChooseConfig = bind(egl, "eglChooseConfig",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
        eglGetConfigAttrib = bind(egl, "eglGetConfigAttrib",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
        eglCreateWindowSurface = bind(egl, "eglCreateWindowSurface",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        eglCreateContext = bind(egl, "eglCreateContext",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        eglDestroyContext = bind(egl, "eglDestroyContext", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        eglCreatePbufferSurface = bind(egl, "eglCreatePbufferSurface",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        eglCreatePlatformWindowSurface = bindOptional(egl, "eglCreatePlatformWindowSurface",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        eglDestroySurface = bind(egl, "eglDestroySurface", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        eglMakeCurrent = bind(egl, "eglMakeCurrent",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        eglSwapBuffers = bind(egl, "eglSwapBuffers", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        eglSwapInterval = bind(egl, "eglSwapInterval", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        eglGetProcAddress = bind(egl, "eglGetProcAddress", FunctionDescriptor.of(ADDRESS, ADDRESS));

        boolean x11 = notBlank(System.getenv("DISPLAY"));
        boolean wayland = notBlank(System.getenv("WAYLAND_DISPLAY"));
        boolean platformOverride = notBlank(System.getenv("EGL_PLATFORM"));
        if (gbmDevice != 0) {
            var nativeDisplay = MemorySegment.ofAddress(gbmDevice);
            if (eglGetPlatformDisplay != null) display = callPlatformDisplay(EGL_PLATFORM_GBM_KHR, nativeDisplay);
            if (display.address() == 0) display = callGetDisplay(nativeDisplay);
        } else if (target != null) {
            display = windowDisplay(target);
        } else if (HostEnvironmentInfo.isAndroidEnvironment()) {
            display = callGetDisplay(MemorySegment.NULL);
        } else if (x11 || wayland || platformOverride) {
            // Mesa's default platform may be X11 even in a Wayland-only session.
            if (wayland && !x11 && !platformOverride) {
                display = callPlatformDisplay(EGL_PLATFORM_WAYLAND_KHR, MemorySegment.NULL);
            }
            if (display.address() == 0) display = callGetDisplay(MemorySegment.NULL);
            if (display.address() == 0 && eglGetPlatformDisplay != null) {
                display = callPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, MemorySegment.NULL);
            }
        } else {
            if (eglGetPlatformDisplay != null) {
                display = callPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, MemorySegment.NULL);
            }
            if (display.address() == 0) {
                display = callGetDisplay(MemorySegment.NULL);
            }
        }
        if (display.address() == 0) {
            throw new UnsupportedOperationException("No EGL display available");
        }
        try (var local = Arena.ofConfined()) {
            var major = local.allocate(JAVA_INT);
            var minor = local.allocate(JAVA_INT);
            if (!callInitialize(display, major, minor)) {
                throw new UnsupportedOperationException("eglInitialize failed");
            }
            int eglApi = api == GLProfile.GLES_3_0 ? EGL_OPENGL_ES_API : EGL_OPENGL_API;
            if (!callBindAPI(eglApi)) {
                throw new UnsupportedOperationException("eglBindAPI failed for " + api);
            }
            config = gbmDevice != 0 ? chooseGBMConfig(local)
                    : chooseConfig(local, display, target == null ? EGL_PBUFFER_BIT : EGL_WINDOW_BIT);
            if (target == null && config.address() == 0) {
                config = chooseConfig(local, display, 0);
            }
            if (config.address() == 0) {
                throw new UnsupportedOperationException("No matching EGLConfig for " + api);
            }
            context = createContext(local, display, config);
            if (context.address() == 0) {
                throw new UnsupportedOperationException("eglCreateContext failed for " + api);
            }
            // Try surfaceless first; fall back to a 1x1 PBuffer surface if required.
            if (!callMakeCurrent(display, MemorySegment.NULL, MemorySegment.NULL, context)) {
                var pbufAttribs = local.allocateFrom(JAVA_INT, EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE);
                dummySurface = callCreatePbuffer(display, config, pbufAttribs);
                if (dummySurface.address() == 0
                        || !callMakeCurrent(display, dummySurface, dummySurface, context)) {
                    throw new IllegalStateException("eglMakeCurrent failed for device context");
                }
            }
            currentSurfaceAddr = dummySurface.address();
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Selects an 8-bit RGBA config matching the requested API and surface type bits.
    /// Ranks XR24 first, then AR24, then an unspecified RGBA8 visual.
    public static int visualRank(int visual, int alpha) {
        if (visual == 0x34325258) return 3;
        if (visual == 0x34325241) return 2;
        return visual == 0 && alpha == 8 ? 1 : 0;
    }

    /// Selects a window config compatible with the scanout format.
    private MemorySegment chooseGBMConfig(Arena local) {
        var attrs = local.allocateFrom(JAVA_INT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
                EGL_RENDERABLE_TYPE, api == GLProfile.GLES_3_0 ? EGL_OPENGL_ES3_BIT : EGL_OPENGL_BIT, EGL_NONE);
        var count = local.allocate(JAVA_INT);
        var value = local.allocate(JAVA_INT);
        try {
            if ((int) eglChooseConfig.invokeExact(display, attrs, MemorySegment.NULL, 0, count) == 0)
                return MemorySegment.NULL;
            int capacity = count.get(JAVA_INT, 0);
            if (capacity <= 0) return MemorySegment.NULL;
            var configs = local.allocate(ADDRESS, capacity);
            if ((int) eglChooseConfig.invokeExact(display, attrs, configs, capacity, count) == 0)
                return MemorySegment.NULL;
            var best = MemorySegment.NULL;
            int rank = 0;
            for (int i = 0; i < count.get(JAVA_INT, 0); i++) {
                var candidate = configs.getAtIndex(ADDRESS, i);
                int visual = attribute(candidate, EGL_NATIVE_VISUAL_ID, value);
                int score = visualRank(visual, attribute(candidate, EGL_ALPHA_SIZE, value));
                if (score > rank && attribute(candidate, EGL_RED_SIZE, value) == 8
                        && attribute(candidate, EGL_GREEN_SIZE, value) == 8
                        && attribute(candidate, EGL_BLUE_SIZE, value) == 8) {
                    best = candidate;
                    rank = score;
                }
            }
            return best;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /// Returns a config attribute or a negative value on failure.
    private int attribute(MemorySegment cfg, int key, MemorySegment out) throws Throwable {
        return (int) eglGetConfigAttrib.invokeExact(display, cfg, key, out) != 0 ? out.get(JAVA_INT, 0) : -1;
    }

    /// Preserves the ES3 context request even on drivers advertising only the ES2 config bit.
    private MemorySegment chooseConfig(Arena local, MemorySegment dpy, int surfaceBits) {
        var selected = chooseConfig(local, dpy, surfaceBits, api == GLProfile.GLES_3_0 ? EGL_OPENGL_ES3_BIT : EGL_OPENGL_BIT);
        return selected.address() == 0 && api == GLProfile.GLES_3_0 && HostEnvironmentInfo.isAndroidEnvironment()
                ? chooseConfig(local, dpy, surfaceBits, EGL_OPENGL_ES2_BIT) : selected;
    }

    /// Selects RGBA8 for the specified API and surface type.
    private MemorySegment chooseConfig(Arena local, MemorySegment dpy, int surfaceBits, int renderable) {
        var attribs = surfaceBits != 0
                ? local.allocateFrom(JAVA_INT,
                        EGL_SURFACE_TYPE, surfaceBits,
                        EGL_RED_SIZE, 8,
                        EGL_GREEN_SIZE, 8,
                        EGL_BLUE_SIZE, 8,
                        EGL_ALPHA_SIZE, 8,
                        EGL_RENDERABLE_TYPE, renderable,
                        EGL_NONE)
                : local.allocateFrom(JAVA_INT,
                        EGL_RED_SIZE, 8,
                        EGL_GREEN_SIZE, 8,
                        EGL_BLUE_SIZE, 8,
                        EGL_ALPHA_SIZE, 8,
                        EGL_RENDERABLE_TYPE, renderable,
                        EGL_NONE);
        var out = local.allocate(ADDRESS);
        var num = local.allocate(JAVA_INT);
        try {
            int ok = (int) eglChooseConfig.invokeExact(dpy, attribs, out, 1, num);
            return ok != 0 && num.get(JAVA_INT, 0) > 0 ? out.get(ADDRESS, 0) : MemorySegment.NULL;
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /// Creates an OpenGL ES 3.0 or Desktop OpenGL Core context (preferring 4.3 Core, falling back to 3.3 Core).
    private MemorySegment createContext(Arena local, MemorySegment dpy, MemorySegment cfg) {
        try {
            if (api == GLProfile.GLES_3_0) {
                var attribs = local.allocateFrom(JAVA_INT,
                        EGL_CONTEXT_MAJOR_VERSION, 3,
                        EGL_CONTEXT_MINOR_VERSION, 0,
                        EGL_NONE);
                return (MemorySegment) eglCreateContext.invokeExact(dpy, cfg, MemorySegment.NULL, attribs);
            }
            // Request OpenGL 4.3 Core first so compute shaders and SSBOs are exposed when supported.
            var attribs43 = local.allocateFrom(JAVA_INT,
                    EGL_CONTEXT_MAJOR_VERSION, 4,
                    EGL_CONTEXT_MINOR_VERSION, 3,
                    EGL_CONTEXT_OPENGL_PROFILE_MASK, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT,
                    EGL_NONE);
            var ctx = (MemorySegment) eglCreateContext.invokeExact(dpy, cfg, MemorySegment.NULL, attribs43);
            if (ctx.address() != 0) return ctx;
            var attribs33 = local.allocateFrom(JAVA_INT,
                    EGL_CONTEXT_MAJOR_VERSION, 3,
                    EGL_CONTEXT_MINOR_VERSION, 3,
                    EGL_CONTEXT_OPENGL_PROFILE_MASK, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT,
                    EGL_NONE);
            return (MemorySegment) eglCreateContext.invokeExact(dpy, cfg, MemorySegment.NULL, attribs33);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    @Override public MemorySegment procAddress(String name) {
        try (var local = Arena.ofConfined()) {
            var cname = local.allocateFrom(name);
            var addr = (MemorySegment) eglGetProcAddress.invokeExact(cname);
            if (addr.address() != 0) return addr;
        } catch (Throwable ignored) {
            // Fall through to shared library lookup.
        }
        if (fallbackLib != null) {
            return fallbackLib.find(name).orElse(MemorySegment.NULL);
        }
        return MemorySegment.NULL;
    }

    @Override public void makeDeviceContextCurrent() {
        if (closed) return;
        long target = dummySurface.address();
        if (currentSurfaceAddr == target) return;
        if (!callMakeCurrent(display, dummySurface, dummySurface, context)) {
            throw new IllegalStateException("eglMakeCurrent failed restoring device context");
        }
        currentSurfaceAddr = target;
    }

    @Override public boolean isGLES() { return api == GLProfile.GLES_3_0; }

    @Override public String platformName() { return "EGL"; }

    /// EGL identifies displays by the connection, even for two connections to the same server.
    private MemorySegment windowDisplay(NativeHandleCapability handles) {
        if (handles.nativeSurfaceKind() == NativeSurfaceKind.ANDROID_NATIVE_WINDOW) {
            return callGetDisplay(MemorySegment.NULL);
        }
        int platform = switch (handles.nativeSurfaceKind()) {
            case WAYLAND_SURFACE -> EGL_PLATFORM_WAYLAND_KHR;
            case XCB_WINDOW -> EGL_PLATFORM_XCB_EXT;
            default -> throw new UnsupportedOperationException("Unsupported EGL surface kind: " + handles.nativeSurfaceKind());
        };
        return callPlatformDisplay(platform, MemorySegment.ofAddress(handles.nativeDisplayHandle()));
    }

    @Override public NativeSurface createSurface(Surface window, int width, int height, FramePacingConfig pacing) {
        @Nullable var handles = window.queryCapability(NativeHandleCapability.class);
        if (handles == null || handles.nativeHandle() == 0
                || handles.nativeSurfaceKind() != NativeSurfaceKind.ANDROID_NATIVE_WINDOW && handles.nativeDisplayHandle() == 0) {
            throw new IllegalStateException("Window lacks native display or surface handle");
        }
        if (handles.nativeSurfaceKind() == NativeSurfaceKind.GBM_SURFACE) {
            if (handles.nativeDisplayHandle() != gbmDevice)
                throw new IllegalArgumentException("Open the GL device on the window's GBM display");
            var ptr = MemorySegment.ofAddress(handles.nativeHandle());
            try {
                var surface = eglCreatePlatformWindowSurface != null
                        ? callCreatePlatformWindowSurface(display, config, ptr)
                        : (MemorySegment) eglCreateWindowSurface.invokeExact(display, config, ptr, MemorySegment.NULL);
                if (surface.address() == 0) throw new IllegalStateException("GBM window creation failed");
                return new EGLSurface(display, surface, null, MemorySegment.NULL,
                        window.queryCapability(PostSwapBuffersCapability.class));
            } catch (Throwable t) {
                throw rethrow(t);
            }
        }
        var kind = handles.nativeSurfaceKind();
        if (kind != NativeSurfaceKind.ANDROID_NATIVE_WINDOW
                && (eglGetPlatformDisplay == null || eglCreatePlatformWindowSurface == null)) {
            throw new UnsupportedOperationException("EGL platform window extensions unavailable");
        }
        var winDisplay = windowDisplay(handles);
        if (winDisplay.address() == 0) {
            throw new IllegalStateException("eglGetPlatformDisplay failed for " + kind);
        }
        if (winDisplay.address() != display.address()) {
            throw new UnsupportedOperationException(
                    "Window EGLDisplay does not match device EGLDisplay; open device on matching session");
        }
        try (var local = Arena.ofConfined()) {
            var winCfg = chooseConfig(local, winDisplay, EGL_WINDOW_BIT);
            if (winCfg.address() == 0) throw new IllegalStateException("No window EGLConfig for " + api);
            if (kind == NativeSurfaceKind.ANDROID_NATIVE_WINDOW) {
                try {
                    var ptr = MemorySegment.ofAddress(handles.nativeHandle());
                    var eglSurf = (MemorySegment) eglCreateWindowSurface.invokeExact(winDisplay, winCfg, ptr, MemorySegment.NULL);
                    if (eglSurf.address() == 0) throw new IllegalStateException("Android window creation failed");
                    return new EGLSurface(winDisplay, eglSurf, null, MemorySegment.NULL, null);
                } catch (Throwable t) {
                    throw rethrow(t);
                }
            }
            if (kind == NativeSurfaceKind.WAYLAND_SURFACE) {
                var wl = WaylandEGL.load();
                var wlWindow = wl.create(MemorySegment.ofAddress(handles.nativeHandle()), width, height);
                if (wlWindow.address() == 0) throw new IllegalStateException("wl_egl_window_create failed");
                var eglSurf = callCreatePlatformWindowSurface(winDisplay, winCfg, wlWindow);
                if (eglSurf.address() == 0) {
                    wl.destroy(wlWindow);
                    throw new IllegalStateException("eglCreatePlatformWindowSurface failed for Wayland");
                }
                return new EGLSurface(winDisplay, eglSurf, wl, wlWindow, null);
            } else {
                var xcbWin = local.allocateFrom(JAVA_INT, (int) handles.nativeHandle());
                var eglSurf = callCreatePlatformWindowSurface(winDisplay, winCfg, xcbWin);
                if (eglSurf.address() == 0) {
                    throw new IllegalStateException("eglCreatePlatformWindowSurface failed for XCB");
                }
                return new EGLSurface(winDisplay, eglSurf, null, MemorySegment.NULL, null);
            }
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        currentSurfaceAddr = -1;
        if (display.address() != 0) {
            callMakeCurrent(display, MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL);
            if (dummySurface.address() != 0) {
                callDestroySurface(display, dummySurface);
                dummySurface = MemorySegment.NULL;
            }
            if (context.address() != 0) {
                callDestroyContext(display, context);
                context = MemorySegment.NULL;
            }
            callTerminate(display);
            display = MemorySegment.NULL;
        }
    }

    /// Only a successful swap transfers buffer ownership to the scanout host.
    public static void finishSwap(int result, @Nullable PostSwapBuffersCapability postSwap) {
        if (postSwap == null) return;
        if (result == 0) throw new IllegalStateException("GBM swap failed");
        postSwap.postSwapBuffers();
    }

    /// EGL window presentation surface (with optional `wl_egl_window`).
    @NotNullByDefault
    private final class EGLSurface implements NativeSurface {
        private final MemorySegment surfDisplay;
        private final MemorySegment eglSurface;
        private final @Nullable WaylandEGL wayland;
        private final MemorySegment wlWindow;
        private boolean released;

        /// Host scanout handoff for GBM.
        private final @Nullable PostSwapBuffersCapability postSwap;

        /// Wraps a window and its optional scanout handoff.
        EGLSurface(MemorySegment surfDisplay, MemorySegment eglSurface,
                   @Nullable WaylandEGL wayland, MemorySegment wlWindow, @Nullable PostSwapBuffersCapability postSwap) {
            this.postSwap = postSwap;
            this.surfDisplay = surfDisplay;
            this.eglSurface = eglSurface;
            this.wayland = wayland;
            this.wlWindow = wlWindow;
        }

        @Override public void makeCurrent() {
            if (released || closed) return;
            long target = eglSurface.address();
            if (currentSurfaceAddr == target) return;
            if (!callMakeCurrent(surfDisplay, eglSurface, eglSurface, context)) {
                throw new IllegalStateException("eglMakeCurrent failed for window surface");
            }
            currentSurfaceAddr = target;
        }

        @Override public void resize(int width, int height) {
            if (wayland != null && wlWindow.address() != 0) {
                wayland.resize(wlWindow, width, height, 0, 0);
            }
        }

        @Override public void swapBuffers(boolean vsync) {
            int interval = vsync ? 1 : 0;
            if (currentSwapInterval != interval) {
                currentSwapInterval = interval;
                try {
                    int ignored = (int) eglSwapInterval.invokeExact(surfDisplay, interval);
                } catch (Throwable ignored) {
                    // Best effort vsync hint.
                }
            }
            try {
                int ok = (int) eglSwapBuffers.invokeExact(surfDisplay, eglSurface);
                finishSwap(ok, postSwap);
            } catch (Throwable t) {
                throw rethrow(t);
            }
        }

        @Override public void close() {
            if (released) return;
            released = true;
            if (!closed && currentSurfaceAddr == eglSurface.address()) {
                makeDeviceContextCurrent();
            }
            try {
                if (postSwap != null) postSwap.beforeSwapchainClose();
            } finally {
                callDestroySurface(surfDisplay, eglSurface);
            }
            if (wayland != null && wlWindow.address() != 0) {
                wayland.destroy(wlWindow);
            }
        }
    }

    /// Lazy bindings for `libwayland-egl.so.1`.
    @NotNullByDefault
    private static final class WaylandEGL {
        private final MethodHandle create;
        private final MethodHandle resize;
        private final MethodHandle destroy;

        private WaylandEGL(SymbolLookup lib) {
            create = bind(lib, "wl_egl_window_create", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));
            resize = bind(lib, "wl_egl_window_resize",
                    FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
            destroy = bind(lib, "wl_egl_window_destroy", FunctionDescriptor.ofVoid(ADDRESS));
        }

        static WaylandEGL load() {
            return new WaylandEGL(SymbolLookup.libraryLookup("libwayland-egl.so.1", Arena.global()));
        }

        MemorySegment create(MemorySegment surface, int w, int h) {
            try { return (MemorySegment) create.invokeExact(surface, w, h); } catch (Throwable t) { throw rethrow(t); }
        }

        void resize(MemorySegment win, int w, int h, int dx, int dy) {
            try { resize.invokeExact(win, w, h, dx, dy); } catch (Throwable t) { throw rethrow(t); }
        }

        void destroy(MemorySegment win) {
            try { destroy.invokeExact(win); } catch (Throwable t) { throw rethrow(t); }
        }
    }

    /// Tries versioned and system library names in preference order.
    private static @Nullable SymbolLookup loadFirstOptional(Arena arena, String... names) {
        for (var name : names) {
            try {
                return SymbolLookup.libraryLookup(name, arena);
            } catch (IllegalArgumentException unavailable) {
                // Try the next ABI-compatible name.
            }
        }
        return null;
    }

    private static MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(lookup.find(name).orElseThrow(() ->
                new UnsupportedOperationException("Missing EGL symbol: " + name)), descriptor);
    }

    private static @Nullable MethodHandle bindOptional(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        return lookup.find(name).map(addr -> LINKER.downcallHandle(addr, descriptor)).orElse(null);
    }

    private MemorySegment callGetDisplay(MemorySegment nativeDisplay) {
        try { return (MemorySegment) eglGetDisplay.invokeExact(nativeDisplay); } catch (Throwable t) { throw rethrow(t); }
    }

    private MemorySegment callPlatformDisplay(int platform, MemorySegment nativeDisplay) {
        if (eglGetPlatformDisplay == null) return MemorySegment.NULL;
        try {
            return (MemorySegment) eglGetPlatformDisplay.invokeExact(platform, nativeDisplay, MemorySegment.NULL);
        } catch (Throwable t) { throw rethrow(t); }
    }

    private boolean callInitialize(MemorySegment dpy, MemorySegment major, MemorySegment minor) {
        try { return ((int) eglInitialize.invokeExact(dpy, major, minor)) != 0; } catch (Throwable t) { throw rethrow(t); }
    }

    private void callTerminate(MemorySegment dpy) {
        try { int ignored = (int) eglTerminate.invokeExact(dpy); } catch (Throwable t) { throw rethrow(t); }
    }

    private boolean callBindAPI(int apiEnum) {
        try { return ((int) eglBindAPI.invokeExact(apiEnum)) != 0; } catch (Throwable t) { throw rethrow(t); }
    }

    private MemorySegment callCreatePbuffer(MemorySegment dpy, MemorySegment cfg, MemorySegment attribs) {
        try { return (MemorySegment) eglCreatePbufferSurface.invokeExact(dpy, cfg, attribs); } catch (Throwable t) { throw rethrow(t); }
    }

    private MemorySegment callCreatePlatformWindowSurface(MemorySegment dpy, MemorySegment cfg, MemorySegment nativeWindow) {
        if (eglCreatePlatformWindowSurface == null) return MemorySegment.NULL;
        try {
            return (MemorySegment) eglCreatePlatformWindowSurface.invokeExact(
                    dpy, cfg, nativeWindow, MemorySegment.NULL);
        } catch (Throwable t) { throw rethrow(t); }
    }

    private void callDestroySurface(MemorySegment dpy, MemorySegment surf) {
        try { int ignored = (int) eglDestroySurface.invokeExact(dpy, surf); } catch (Throwable t) { throw rethrow(t); }
    }

    private void callDestroyContext(MemorySegment dpy, MemorySegment ctx) {
        try { int ignored = (int) eglDestroyContext.invokeExact(dpy, ctx); } catch (Throwable t) { throw rethrow(t); }
    }

    private boolean callMakeCurrent(MemorySegment dpy, MemorySegment draw, MemorySegment read, MemorySegment ctx) {
        try { return ((int) eglMakeCurrent.invokeExact(dpy, draw, read, ctx)) != 0; } catch (Throwable t) { throw rethrow(t); }
    }

    private static boolean notBlank(@Nullable String value) {
        return value != null && !value.isBlank();
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException("EGL call failed", t);
    }
}
