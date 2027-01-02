package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.win32.abi.WindowsABI;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;

/// Strictly typed `invokeExact` FFM bindings for shared OpenGL 3.3 Core and OpenGL ES 3.0 commands.
///
/// Every handle is bound once during device creation so hot draw paths execute zero lookups and zero
/// boxing allocations.
@NotNullByDefault
public final class GLBindings {
    /// Native pointer width for GL buffer offsets and sizes.
    private static final boolean PTR_64 = ADDRESS.byteSize() == 8;
    /// Both GLintptr and GLsizeiptr are signed.
    private static final ValueLayout GL_SIZEIPTR = PTR_64 ? JAVA_LONG : JAVA_INT;

    /// Returns the actual layout used in buffer command descriptors.
    public static ValueLayout bufferLayout() {
        return GL_SIZEIPTR;
    }

    // Common GL 3.3 Core / GLES 3.0 constants.
    static final int GL_DEPTH_BUFFER_BIT = 0x00000100;
    static final int GL_COLOR_BUFFER_BIT = 0x00004000;
    static final int GL_NO_ERROR = 0;
    static final int GL_NONE = 0;
    static final int GL_ZERO = 0;
    static final int GL_ONE = 1;
    static final int GL_LINES = 0x0001;
    static final int GL_TRIANGLES = 0x0004;
    static final int GL_TRIANGLE_STRIP = 0x0005;
    static final int GL_COLOR = 0x1800;
    static final int GL_DEPTH = 0x1801;
    static final int GL_LESS = 0x0201;
    static final int GL_LEQUAL = 0x0203;
    static final int GL_GREATER = 0x0204;
    static final int GL_GEQUAL = 0x0206;
    static final int GL_ALWAYS = 0x0207;
    static final int GL_FRONT = 0x0404;
    static final int GL_BACK = 0x0405;
    static final int GL_CW = 0x0900;
    static final int GL_CCW = 0x0901;
    static final int GL_SRC_COLOR = 0x0300;
    static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    static final int GL_SRC_ALPHA = 0x0302;
    static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    static final int GL_DST_ALPHA = 0x0304;
    static final int GL_ONE_MINUS_DST_ALPHA = 0x0305;
    static final int GL_SRC1_COLOR = 0x88F9;
    static final int GL_ONE_MINUS_SRC1_COLOR = 0x88FA;
    static final int GL_SRC1_ALPHA = 0x8589;
    static final int GL_ONE_MINUS_SRC1_ALPHA = 0x88FB;
    static final int GL_FUNC_ADD = 0x8006;

    static final int GL_BLEND = 0x0BE2;
    static final int GL_CULL_FACE = 0x0B44;
    static final int GL_DEPTH_TEST = 0x0B71;
    static final int GL_SCISSOR_TEST = 0x0C11;
    static final int GL_FRAMEBUFFER_SRGB = 0x8DB9;

    static final int GL_VENDOR = 0x1F00;
    static final int GL_RENDERER = 0x1F01;
    static final int GL_VERSION = 0x1F02;
    static final int GL_EXTENSIONS = 0x1F03;
    static final int GL_MAJOR_VERSION = 0x821B;
    static final int GL_MINOR_VERSION = 0x821C;
    static final int GL_NUM_EXTENSIONS = 0x821D;

    static final int GL_UNPACK_ALIGNMENT = 0x0CF5;
    static final int GL_PACK_ALIGNMENT = 0x0D05;
    static final int GL_NEAREST = 0x2600;
    static final int GL_LINEAR = 0x2601;
    static final int GL_NEAREST_MIPMAP_NEAREST = 0x2700;
    static final int GL_LINEAR_MIPMAP_NEAREST = 0x2701;
    static final int GL_NEAREST_MIPMAP_LINEAR = 0x2702;
    static final int GL_LINEAR_MIPMAP_LINEAR = 0x2703;
    static final int GL_REPEAT = 0x2901;
    static final int GL_CLAMP_TO_EDGE = 0x812F;
    static final int GL_MIRRORED_REPEAT = 0x8370;
    static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    static final int GL_TEXTURE_WRAP_S = 0x2802;
    static final int GL_TEXTURE_WRAP_T = 0x2803;
    static final int GL_TEXTURE_WRAP_R = 0x8072;
    static final int GL_TEXTURE_BASE_LEVEL = 0x813C;
    static final int GL_TEXTURE_MAX_LEVEL = 0x813D;
    static final int GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE;
    static final int GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF;
    static final int GL_TEXTURE_COMPARE_MODE = 0x884C;
    static final int GL_TEXTURE_COMPARE_FUNC = 0x884D;
    static final int GL_COMPARE_REF_TO_TEXTURE = 0x884E;
    static final int GL_TEXTURE0 = 0x84C0;
    static final int GL_TEXTURE_2D = 0x0DE1;

    static final int GL_UNSIGNED_BYTE = 0x1401;
    static final int GL_INT = 0x1404;
    static final int GL_UNSIGNED_INT = 0x1405;
    static final int GL_UNSIGNED_INT_2_10_10_10_REV = 0x8368;
    static final int GL_FLOAT = 0x1406;
    static final int GL_HALF_FLOAT = 0x140B;
    static final int GL_DEPTH_COMPONENT = 0x1902;
    static final int GL_RED = 0x1903;
    static final int GL_RGBA = 0x1908;
    static final int GL_BGRA = 0x80E1;
    static final int GL_R8 = 0x8229;
    static final int GL_RGBA8 = 0x8058;
    static final int GL_RGB10_A2 = 0x8059;
    static final int GL_SRGB8_ALPHA8 = 0x8C43;
    static final int GL_RGBA16F = 0x881A;
    static final int GL_DEPTH_COMPONENT32F = 0x8CAC;

    static final int GL_ARRAY_BUFFER = 0x8892;
    static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    static final int GL_UNIFORM_BUFFER = 0x8A11;
    static final int GL_SHADER_STORAGE_BUFFER = 0x90D2;
    static final int GL_COPY_READ_BUFFER = 0x8F36;
    static final int GL_COPY_WRITE_BUFFER = 0x8F37;
    static final int GL_STREAM_DRAW = 0x88E0;
    static final int GL_DYNAMIC_DRAW = 0x88E8;
    static final int GL_WRITE_ONLY = 0x88B9;
    static final int GL_READ_WRITE = 0x88BA;

    static final int GL_FRAMEBUFFER = 0x8D40;
    static final int GL_READ_FRAMEBUFFER = 0x8CA8;
    static final int GL_DRAW_FRAMEBUFFER = 0x8CA9;
    static final int GL_DEPTH_ATTACHMENT = 0x8D00;
    static final int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    static final int GL_MAX_COLOR_ATTACHMENTS = 0x8CDF;
    static final int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
    static final int GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT = 0x8A34;

    static final int GL_FRAGMENT_SHADER = 0x8B30;
    static final int GL_VERTEX_SHADER = 0x8B31;
    static final int GL_COMPUTE_SHADER = 0x91B9;
    static final int GL_COMPILE_STATUS = 0x8B81;
    static final int GL_LINK_STATUS = 0x8B82;
    static final int GL_INFO_LOG_LENGTH = 0x8B84;
    static final int GL_INVALID_INDEX = -1;

    // OpenGL 4.3+ memory barrier bits.
    static final int GL_TEXTURE_FETCH_BARRIER_BIT = 0x0008;
    static final int GL_SHADER_IMAGE_ACCESS_BARRIER_BIT = 0x0020;
    static final int GL_BUFFER_UPDATE_BARRIER_BIT = 0x0200;
    static final int GL_FRAMEBUFFER_BARRIER_BIT = 0x0400;
    static final int GL_SHADER_STORAGE_BARRIER_BIT = 0x2000;
    static final int GL_ALL_BARRIER_BITS = 0xFFFFFFFF;

    static final int GL_PROGRAM_BINARY_RETRIEVABLE_HINT = 0x8257;
    static final int GL_PROGRAM_BINARY_LENGTH = 0x8741;
    static final int GL_NUM_PROGRAM_BINARY_FORMATS = 0x87FE;

    /// Downcall linker shared by all handles.
    private static final Linker LINKER = Linker.nativeLinker();

    private final MethodHandle glGetString;
    private final MethodHandle glGetStringi;
    private final MethodHandle glGetIntegerv;
    private final MethodHandle glGetFloatv;
    private final MethodHandle glEnable;
    private final MethodHandle glDisable;
    private final MethodHandle glViewport;
    private final MethodHandle glScissor;
    private final MethodHandle glClearColor;
    private final MethodHandle glClear;
    private final MethodHandle glColorMask;
    private final MethodHandle glBlendFuncSeparate;
    private final MethodHandle glBlendEquationSeparate;
    private final MethodHandle glPixelStorei;

    private final MethodHandle glGenBuffers;
    private final MethodHandle glDeleteBuffers;
    private final MethodHandle glBindBuffer;
    private final MethodHandle glBufferData;
    private final MethodHandle glBufferSubData;
    private final MethodHandle glCopyBufferSubData;
    private final MethodHandle glBindBufferRange;

    private final MethodHandle glGenVertexArrays;
    private final MethodHandle glDeleteVertexArrays;
    private final MethodHandle glBindVertexArray;
    private final MethodHandle glEnableVertexAttribArray;
    private final MethodHandle glDisableVertexAttribArray;
    private final MethodHandle glVertexAttribPointer;
    private final MethodHandle glVertexAttribIPointer;
    private final MethodHandle glVertexAttribDivisor;

    private final MethodHandle glGenTextures;
    private final MethodHandle glDeleteTextures;
    private final MethodHandle glActiveTexture;
    private final MethodHandle glBindTexture;
    private final MethodHandle glTexParameteri;
    private final MethodHandle glTexImage2D;
    private final MethodHandle glTexSubImage2D;
    private final MethodHandle glGenSamplers;
    private final MethodHandle glDeleteSamplers;
    private final MethodHandle glBindSampler;
    private final MethodHandle glSamplerParameteri;
    private final MethodHandle glSamplerParameterf;

    private final MethodHandle glGenFramebuffers;
    private final MethodHandle glDeleteFramebuffers;
    private final MethodHandle glBindFramebuffer;
    private final MethodHandle glFramebufferTexture2D;
    private final MethodHandle glCheckFramebufferStatus;
    private final MethodHandle glDrawBuffers;
    private final MethodHandle glReadBuffer;
    private final MethodHandle glClearBufferfv;
    private final MethodHandle glBlitFramebuffer;
    private final MethodHandle glReadPixels;

    private final MethodHandle glCreateShader;
    private final MethodHandle glDeleteShader;
    private final MethodHandle glShaderSource;
    private final MethodHandle glCompileShader;
    private final MethodHandle glGetShaderiv;
    private final MethodHandle glGetShaderInfoLog;
    private final MethodHandle glCreateProgram;
    private final MethodHandle glDeleteProgram;
    private final MethodHandle glAttachShader;
    private final MethodHandle glLinkProgram;
    private final MethodHandle glUseProgram;
    private final MethodHandle glGetProgramiv;
    private final MethodHandle glGetProgramInfoLog;
    private final MethodHandle glGetUniformBlockIndex;
    private final MethodHandle glUniformBlockBinding;
    private final MethodHandle glGetUniformLocation;
    private final MethodHandle glUniform1i;
    private final MethodHandle glDrawArrays;
    private final MethodHandle glDrawArraysInstanced;
    private final MethodHandle glDrawElements;
    private final MethodHandle glDrawElementsInstanced;
    private final @Nullable MethodHandle glDrawElementsInstancedBaseVertex;
    private final MethodHandle glDepthMask;
    private final MethodHandle glDepthFunc;
    private final MethodHandle glFrontFace;
    private final MethodHandle glCullFace;
    private final @Nullable MethodHandle glClearDepth;
    private final @Nullable MethodHandle glClearDepthf;

    private final @Nullable MethodHandle glGetProgramBinary;
    private final @Nullable MethodHandle glProgramBinary;
    private final @Nullable MethodHandle glProgramParameteri;

    private final @Nullable MethodHandle glDispatchCompute;
    private final @Nullable MethodHandle glMemoryBarrier;
    private final @Nullable MethodHandle glBindImageTexture;

    /// Resolves every required core command and optional program binary command.
    GLBindings(GLPlatform platform) {
        var voidInt = FunctionDescriptor.ofVoid(JAVA_INT);
        var voidIntInt = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT);
        var voidIntIntInt = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT);
        var voidIntIntIntInt = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
        var voidIntPtr = FunctionDescriptor.ofVoid(JAVA_INT, ADDRESS);
        var voidIntIntPtr = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS);
        var intVoid = FunctionDescriptor.of(JAVA_INT);
        var intInt = FunctionDescriptor.of(JAVA_INT, JAVA_INT);
        var ptrInt = FunctionDescriptor.of(ADDRESS, JAVA_INT);
        var ptrIntInt = FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT);

        glGetString = req(platform, "glGetString", ptrInt);
        glGetStringi = req(platform, "glGetStringi", ptrIntInt);
        glGetIntegerv = req(platform, "glGetIntegerv", voidIntPtr);
        glGetFloatv = req(platform, "glGetFloatv", voidIntPtr);
        if (platform instanceof WGLPlatform) requireCoreContext();
        glEnable = req(platform, "glEnable", voidInt);
        glDisable = req(platform, "glDisable", voidInt);
        glViewport = req(platform, "glViewport", voidIntIntIntInt);
        glScissor = req(platform, "glScissor", voidIntIntIntInt);
        glClearColor = req(platform, "glClearColor",
                FunctionDescriptor.ofVoid(JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT));
        glClear = req(platform, "glClear", voidInt);
        glColorMask = req(platform, "glColorMask",
                FunctionDescriptor.ofVoid(JAVA_BYTE, JAVA_BYTE, JAVA_BYTE, JAVA_BYTE));
        glBlendFuncSeparate = req(platform, "glBlendFuncSeparate", voidIntIntIntInt);
        glBlendEquationSeparate = req(platform, "glBlendEquationSeparate", voidIntInt);
        glPixelStorei = req(platform, "glPixelStorei", voidIntInt);

        glGenBuffers = req(platform, "glGenBuffers", voidIntPtr);
        glDeleteBuffers = req(platform, "glDeleteBuffers", voidIntPtr);
        glBindBuffer = req(platform, "glBindBuffer", voidIntInt);
        glBufferData = req(platform, "glBufferData",
                FunctionDescriptor.ofVoid(JAVA_INT, GL_SIZEIPTR, ADDRESS, JAVA_INT));
        glBufferSubData = req(platform, "glBufferSubData",
                FunctionDescriptor.ofVoid(JAVA_INT, GL_SIZEIPTR, GL_SIZEIPTR, ADDRESS));
        glCopyBufferSubData = req(platform, "glCopyBufferSubData",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, GL_SIZEIPTR, GL_SIZEIPTR, GL_SIZEIPTR));
        glBindBufferRange = req(platform, "glBindBufferRange",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, GL_SIZEIPTR, GL_SIZEIPTR));

        glGenVertexArrays = req(platform, "glGenVertexArrays", voidIntPtr);
        glDeleteVertexArrays = req(platform, "glDeleteVertexArrays", voidIntPtr);
        glBindVertexArray = req(platform, "glBindVertexArray", voidInt);
        glEnableVertexAttribArray = req(platform, "glEnableVertexAttribArray", voidInt);
        glDisableVertexAttribArray = req(platform, "glDisableVertexAttribArray", voidInt);
        glVertexAttribPointer = req(platform, "glVertexAttribPointer",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_BYTE, JAVA_INT, ADDRESS));
        glVertexAttribIPointer = req(platform, "glVertexAttribIPointer",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
        glVertexAttribDivisor = req(platform, "glVertexAttribDivisor", voidIntInt);

        glGenTextures = req(platform, "glGenTextures", voidIntPtr);
        glDeleteTextures = req(platform, "glDeleteTextures", voidIntPtr);
        glActiveTexture = req(platform, "glActiveTexture", voidInt);
        glBindTexture = req(platform, "glBindTexture", voidIntInt);
        glTexParameteri = req(platform, "glTexParameteri", voidIntIntInt);
        glTexImage2D = req(platform, "glTexImage2D",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
                        JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
        glTexSubImage2D = req(platform, "glTexSubImage2D",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
                        JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
        glGenSamplers = req(platform, "glGenSamplers", voidIntPtr);
        glDeleteSamplers = req(platform, "glDeleteSamplers", voidIntPtr);
        glBindSampler = req(platform, "glBindSampler", voidIntInt);
        glSamplerParameteri = req(platform, "glSamplerParameteri", voidIntIntInt);
        glSamplerParameterf = req(platform, "glSamplerParameterf",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_FLOAT));

        glGenFramebuffers = req(platform, "glGenFramebuffers", voidIntPtr);
        glDeleteFramebuffers = req(platform, "glDeleteFramebuffers", voidIntPtr);
        glBindFramebuffer = req(platform, "glBindFramebuffer", voidIntInt);
        glFramebufferTexture2D = req(platform, "glFramebufferTexture2D",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        glCheckFramebufferStatus = req(platform, "glCheckFramebufferStatus", intInt);
        glDrawBuffers = req(platform, "glDrawBuffers", voidIntPtr);
        glReadBuffer = req(platform, "glReadBuffer", voidInt);
        glClearBufferfv = req(platform, "glClearBufferfv", voidIntIntPtr);
        glBlitFramebuffer = req(platform, "glBlitFramebuffer",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
                        JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        glReadPixels = req(platform, "glReadPixels",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));

        glCreateShader = req(platform, "glCreateShader", intInt);
        glDeleteShader = req(platform, "glDeleteShader", voidInt);
        glShaderSource = req(platform, "glShaderSource",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
        glCompileShader = req(platform, "glCompileShader", voidInt);
        glGetShaderiv = req(platform, "glGetShaderiv", voidIntIntPtr);
        glGetShaderInfoLog = req(platform, "glGetShaderInfoLog",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
        glCreateProgram = req(platform, "glCreateProgram", intVoid);
        glDeleteProgram = req(platform, "glDeleteProgram", voidInt);
        glAttachShader = req(platform, "glAttachShader", voidIntInt);
        glLinkProgram = req(platform, "glLinkProgram", voidInt);
        glUseProgram = req(platform, "glUseProgram", voidInt);
        glGetProgramiv = req(platform, "glGetProgramiv", voidIntIntPtr);
        glGetProgramInfoLog = req(platform, "glGetProgramInfoLog",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
        glGetUniformBlockIndex = req(platform, "glGetUniformBlockIndex",
                FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS));
        glUniformBlockBinding = req(platform, "glUniformBlockBinding", voidIntIntInt);
        glGetUniformLocation = req(platform, "glGetUniformLocation",
                FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS));
        glUniform1i = req(platform, "glUniform1i", voidIntInt);
        glDrawArrays = req(platform, "glDrawArrays", voidIntIntInt);
        glDrawArraysInstanced = req(platform, "glDrawArraysInstanced", voidIntIntIntInt);
        glDrawElements = req(platform, "glDrawElements",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
        glDrawElementsInstanced = req(platform, "glDrawElementsInstanced",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
        glDrawElementsInstancedBaseVertex = opt(platform, "glDrawElementsInstancedBaseVertex",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
        glDepthMask = req(platform, "glDepthMask", FunctionDescriptor.ofVoid(JAVA_BYTE));
        glDepthFunc = req(platform, "glDepthFunc", voidInt);
        glFrontFace = req(platform, "glFrontFace", voidInt);
        glCullFace = req(platform, "glCullFace", voidInt);
        glClearDepth = opt(platform, "glClearDepth", FunctionDescriptor.ofVoid(JAVA_DOUBLE));
        glClearDepthf = opt(platform, "glClearDepthf", FunctionDescriptor.ofVoid(JAVA_FLOAT));

        glGetProgramBinary = opt(platform, "glGetProgramBinary",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        glProgramBinary = opt(platform, "glProgramBinary",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
        glProgramParameteri = opt(platform, "glProgramParameteri", voidIntIntInt);

        glDispatchCompute = opt(platform, "glDispatchCompute", voidIntIntInt);
        glMemoryBarrier = opt(platform, "glMemoryBarrier", voidInt);
        glBindImageTexture = opt(platform, "glBindImageTexture",
                FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_BYTE, JAVA_INT, JAVA_INT, JAVA_INT));
    }

    /// Rejects drivers that return an older or compatibility context despite the WGL request.
    private void requireCoreContext() {
        try (var arena = java.lang.foreign.Arena.ofConfined()) {
            var info = arena.allocate(JAVA_INT, 3);
            getIntegerv(GL_MAJOR_VERSION, info);
            getIntegerv(GL_MINOR_VERSION, info.asSlice(4));
            getIntegerv(0x9126, info.asSlice(8)); // GL_CONTEXT_PROFILE_MASK
            if (!supportsCore(info.get(JAVA_INT, 0), info.get(JAVA_INT, 4), info.get(JAVA_INT, 8)))
                throw new UnsupportedOperationException("WGL requires OpenGL 3.3 Core");
        }
    }

    /// Requires at least OpenGL 3.3 and the core profile bit.
    public static boolean supportsCore(int major, int minor, int profileMask) {
        return (major > 3 || (major == 3 && minor >= 3)) && (profileMask & 1) != 0;
    }

    /// WGL commands use APIENTRY, including pointers obtained directly from the driver.
    private static MethodHandle bind(GLPlatform platform, MemorySegment address, FunctionDescriptor descriptor) {
        return platform instanceof WGLPlatform ? LINKER.downcallHandle(address, descriptor, WindowsABI.options())
                : LINKER.downcallHandle(address, descriptor);
    }

    /// Binds a required GL entry point or throws if unavailable.
    private static MethodHandle req(GLPlatform platform, String name, FunctionDescriptor descriptor) {
        var addr = platform.procAddress(name);
        if (addr.address() == 0) {
            throw new UnsupportedOperationException("Missing required OpenGL function: " + name);
        }
        return bind(platform, addr, descriptor);
    }

    /// Binds an optional GL entry point, returning `null` if unavailable.
    private static @Nullable MethodHandle opt(GLPlatform platform, String name, FunctionDescriptor descriptor) {
        var addr = platform.procAddress(name);
        return addr.address() == 0 ? null : bind(platform, addr, descriptor);
    }

    /// Whether program binary save/load entry points are all present.
    boolean hasProgramBinarySymbols() {
        return glGetProgramBinary != null && glProgramBinary != null && glProgramParameteri != null;
    }

    /// Whether OpenGL 4.3+ compute entry points are all present.
    boolean hasCompute() {
        return glDispatchCompute != null && glMemoryBarrier != null && glBindImageTexture != null;
    }

    MemorySegment getString(int name) {
        try { return (MemorySegment) glGetString.invokeExact(name); } catch (Throwable t) { throw rethrow(t); }
    }

    MemorySegment getStringi(int name, int index) {
        try { return (MemorySegment) glGetStringi.invokeExact(name, index); } catch (Throwable t) { throw rethrow(t); }
    }

    void getIntegerv(int pname, MemorySegment data) {
        try { glGetIntegerv.invokeExact(pname, data); } catch (Throwable t) { throw rethrow(t); }
    }

    void getFloatv(int pname, MemorySegment data) {
        try { glGetFloatv.invokeExact(pname, data); } catch (Throwable t) { throw rethrow(t); }
    }

    void enable(int cap) {
        try { glEnable.invokeExact(cap); } catch (Throwable t) { throw rethrow(t); }
    }

    void disable(int cap) {
        try { glDisable.invokeExact(cap); } catch (Throwable t) { throw rethrow(t); }
    }

    void viewport(int x, int y, int w, int h) {
        try { glViewport.invokeExact(x, y, w, h); } catch (Throwable t) { throw rethrow(t); }
    }

    void scissor(int x, int y, int w, int h) {
        try { glScissor.invokeExact(x, y, w, h); } catch (Throwable t) { throw rethrow(t); }
    }

    void clearColor(float r, float g, float b, float a) {
        try { glClearColor.invokeExact(r, g, b, a); } catch (Throwable t) { throw rethrow(t); }
    }

    void clear(int mask) {
        try { glClear.invokeExact(mask); } catch (Throwable t) { throw rethrow(t); }
    }

    void colorMask(boolean r, boolean g, boolean b, boolean a) {
        try {
            glColorMask.invokeExact((byte) (r ? 1 : 0), (byte) (g ? 1 : 0), (byte) (b ? 1 : 0), (byte) (a ? 1 : 0));
        } catch (Throwable t) { throw rethrow(t); }
    }

    void blendFuncSeparate(int srgb, int drgb, int sa, int da) {
        try { glBlendFuncSeparate.invokeExact(srgb, drgb, sa, da); } catch (Throwable t) { throw rethrow(t); }
    }

    void blendEquationSeparate(int mrgb, int ma) {
        try { glBlendEquationSeparate.invokeExact(mrgb, ma); } catch (Throwable t) { throw rethrow(t); }
    }

    void pixelStorei(int pname, int param) {
        try { glPixelStorei.invokeExact(pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    void genBuffers(int n, MemorySegment buffers) {
        try { glGenBuffers.invokeExact(n, buffers); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteBuffers(int n, MemorySegment buffers) {
        try { glDeleteBuffers.invokeExact(n, buffers); } catch (Throwable t) { throw rethrow(t); }
    }

    void bindBuffer(int target, int buffer) {
        try { glBindBuffer.invokeExact(target, buffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /// Allocates a buffer whose size fits GLsizeiptr.
    void bufferData(int target, long size, MemorySegment data, int usage) {
        try {
            if (PTR_64) glBufferData.invokeExact(target, size, data, usage);
            else glBufferData.invokeExact(target, Math.toIntExact(size), data, usage);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Updates an addressable range of the bound buffer.
    void bufferSubData(int target, long offset, long size, MemorySegment data) {
        try {
            if (PTR_64) glBufferSubData.invokeExact(target, offset, size, data);
            else glBufferSubData.invokeExact(target, Math.toIntExact(offset), Math.toIntExact(size), data);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Copies a range between two bound buffers.
    void copyBufferSubData(int readTarget, int writeTarget, long readOffset, long writeOffset, long size) {
        try {
            if (PTR_64) glCopyBufferSubData.invokeExact(readTarget, writeTarget, readOffset, writeOffset, size);
            else glCopyBufferSubData.invokeExact(readTarget, writeTarget, Math.toIntExact(readOffset),
                    Math.toIntExact(writeOffset), Math.toIntExact(size));
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Binds an addressable subrange to an indexed target.
    void bindBufferRange(int target, int index, int buffer, long offset, long size) {
        try {
            if (PTR_64) glBindBufferRange.invokeExact(target, index, buffer, offset, size);
            else glBindBufferRange.invokeExact(target, index, buffer, Math.toIntExact(offset), Math.toIntExact(size));
        } catch (Throwable t) { throw rethrow(t); }
    }

    void genVertexArrays(int n, MemorySegment arrays) {
        try { glGenVertexArrays.invokeExact(n, arrays); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteVertexArrays(int n, MemorySegment arrays) {
        try { glDeleteVertexArrays.invokeExact(n, arrays); } catch (Throwable t) { throw rethrow(t); }
    }

    void bindVertexArray(int array) {
        try { glBindVertexArray.invokeExact(array); } catch (Throwable t) { throw rethrow(t); }
    }

    /// Whether `glDrawElementsInstancedBaseVertex` is available on this context.
    boolean hasDrawElementsInstancedBaseVertex() {
        return glDrawElementsInstancedBaseVertex != null;
    }

    void enableVertexAttribArray(int index) {
        try { glEnableVertexAttribArray.invokeExact(index); } catch (Throwable t) { throw rethrow(t); }
    }

    void disableVertexAttribArray(int index) {
        try { glDisableVertexAttribArray.invokeExact(index); } catch (Throwable t) { throw rethrow(t); }
    }

    void vertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        try {
            glVertexAttribPointer.invokeExact(index, size, type, (byte) (normalized ? 1 : 0),
                    stride, MemorySegment.ofAddress(offset));
        } catch (Throwable t) { throw rethrow(t); }
    }

    void vertexAttribIPointer(int index, int size, int type, int stride, long offset) {
        try {
            glVertexAttribIPointer.invokeExact(index, size, type, stride, MemorySegment.ofAddress(offset));
        } catch (Throwable t) { throw rethrow(t); }
    }

    void vertexAttribDivisor(int index, int divisor) {
        try { glVertexAttribDivisor.invokeExact(index, divisor); } catch (Throwable t) { throw rethrow(t); }
    }

    void genTextures(int n, MemorySegment textures) {
        try { glGenTextures.invokeExact(n, textures); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteTextures(int n, MemorySegment textures) {
        try { glDeleteTextures.invokeExact(n, textures); } catch (Throwable t) { throw rethrow(t); }
    }

    void activeTexture(int texture) {
        try { glActiveTexture.invokeExact(texture); } catch (Throwable t) { throw rethrow(t); }
    }

    void bindTexture(int target, int texture) {
        try { glBindTexture.invokeExact(target, texture); } catch (Throwable t) { throw rethrow(t); }
    }

    void texParameteri(int target, int pname, int param) {
        try { glTexParameteri.invokeExact(target, pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    void texImage2D(int target, int level, int internalformat, int width, int height,
                    int border, int format, int type, MemorySegment data) {
        try {
            glTexImage2D.invokeExact(target, level, internalformat, width, height, border, format, type, data);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void texSubImage2D(int target, int level, int x, int y, int width, int height,
                       int format, int type, MemorySegment data) {
        try {
            glTexSubImage2D.invokeExact(target, level, x, y, width, height, format, type, data);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void genSamplers(int n, MemorySegment samplers) {
        try { glGenSamplers.invokeExact(n, samplers); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteSamplers(int n, MemorySegment samplers) {
        try { glDeleteSamplers.invokeExact(n, samplers); } catch (Throwable t) { throw rethrow(t); }
    }

    void bindSampler(int unit, int sampler) {
        try { glBindSampler.invokeExact(unit, sampler); } catch (Throwable t) { throw rethrow(t); }
    }

    void samplerParameteri(int sampler, int pname, int param) {
        try { glSamplerParameteri.invokeExact(sampler, pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    void samplerParameterf(int sampler, int pname, float param) {
        try { glSamplerParameterf.invokeExact(sampler, pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    void genFramebuffers(int n, MemorySegment fbs) {
        try { glGenFramebuffers.invokeExact(n, fbs); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteFramebuffers(int n, MemorySegment fbs) {
        try { glDeleteFramebuffers.invokeExact(n, fbs); } catch (Throwable t) { throw rethrow(t); }
    }

    void bindFramebuffer(int target, int fb) {
        try { glBindFramebuffer.invokeExact(target, fb); } catch (Throwable t) { throw rethrow(t); }
    }

    void framebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        try {
            glFramebufferTexture2D.invokeExact(target, attachment, textarget, texture, level);
        } catch (Throwable t) { throw rethrow(t); }
    }

    int checkFramebufferStatus(int target) {
        try { return (int) glCheckFramebufferStatus.invokeExact(target); } catch (Throwable t) { throw rethrow(t); }
    }

    void drawBuffers(int n, MemorySegment bufs) {
        try { glDrawBuffers.invokeExact(n, bufs); } catch (Throwable t) { throw rethrow(t); }
    }

    void readBuffer(int src) {
        try { glReadBuffer.invokeExact(src); } catch (Throwable t) { throw rethrow(t); }
    }

    void clearBufferfv(int buffer, int drawBuffer, MemorySegment value) {
        try { glClearBufferfv.invokeExact(buffer, drawBuffer, value); } catch (Throwable t) { throw rethrow(t); }
    }

    void blitFramebuffer(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1,
                         int mask, int filter) {
        try {
            glBlitFramebuffer.invokeExact(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void readPixels(int x, int y, int width, int height, int format, int type, MemorySegment pixels) {
        try { glReadPixels.invokeExact(x, y, width, height, format, type, pixels); } catch (Throwable t) { throw rethrow(t); }
    }

    int createShader(int type) {
        try { return (int) glCreateShader.invokeExact(type); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteShader(int shader) {
        try { glDeleteShader.invokeExact(shader); } catch (Throwable t) { throw rethrow(t); }
    }

    void shaderSource(int shader, int count, MemorySegment strings, MemorySegment lengths) {
        try { glShaderSource.invokeExact(shader, count, strings, lengths); } catch (Throwable t) { throw rethrow(t); }
    }

    void compileShader(int shader) {
        try { glCompileShader.invokeExact(shader); } catch (Throwable t) { throw rethrow(t); }
    }

    void getShaderiv(int shader, int pname, MemorySegment params) {
        try { glGetShaderiv.invokeExact(shader, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    void getShaderInfoLog(int shader, int maxLength, MemorySegment length, MemorySegment infoLog) {
        try {
            glGetShaderInfoLog.invokeExact(shader, maxLength, length, infoLog);
        } catch (Throwable t) { throw rethrow(t); }
    }

    int createProgram() {
        try { return (int) glCreateProgram.invokeExact(); } catch (Throwable t) { throw rethrow(t); }
    }

    void deleteProgram(int program) {
        try { glDeleteProgram.invokeExact(program); } catch (Throwable t) { throw rethrow(t); }
    }

    void attachShader(int program, int shader) {
        try { glAttachShader.invokeExact(program, shader); } catch (Throwable t) { throw rethrow(t); }
    }

    void linkProgram(int program) {
        try { glLinkProgram.invokeExact(program); } catch (Throwable t) { throw rethrow(t); }
    }

    void useProgram(int program) {
        try { glUseProgram.invokeExact(program); } catch (Throwable t) { throw rethrow(t); }
    }

    void getProgramiv(int program, int pname, MemorySegment params) {
        try { glGetProgramiv.invokeExact(program, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    void getProgramInfoLog(int program, int maxLength, MemorySegment length, MemorySegment infoLog) {
        try {
            glGetProgramInfoLog.invokeExact(program, maxLength, length, infoLog);
        } catch (Throwable t) { throw rethrow(t); }
    }

    int getUniformBlockIndex(int program, MemorySegment name) {
        try { return (int) glGetUniformBlockIndex.invokeExact(program, name); } catch (Throwable t) { throw rethrow(t); }
    }

    void uniformBlockBinding(int program, int blockIndex, int bindingPoint) {
        try { glUniformBlockBinding.invokeExact(program, blockIndex, bindingPoint); } catch (Throwable t) { throw rethrow(t); }
    }

    int getUniformLocation(int program, MemorySegment name) {
        try { return (int) glGetUniformLocation.invokeExact(program, name); } catch (Throwable t) { throw rethrow(t); }
    }

    void uniform1i(int location, int v0) {
        try { glUniform1i.invokeExact(location, v0); } catch (Throwable t) { throw rethrow(t); }
    }

    void drawArrays(int mode, int first, int count) {
        try { glDrawArrays.invokeExact(mode, first, count); } catch (Throwable t) { throw rethrow(t); }
    }

    void drawArraysInstanced(int mode, int first, int count, int instanceCount) {
        try { glDrawArraysInstanced.invokeExact(mode, first, count, instanceCount); } catch (Throwable t) { throw rethrow(t); }
    }

    void drawElements(int mode, int count, int type, long offsetBytes) {
        try {
            glDrawElements.invokeExact(mode, count, type, MemorySegment.ofAddress(offsetBytes));
        } catch (Throwable t) { throw rethrow(t); }
    }

    void drawElementsInstanced(int mode, int count, int type, long offsetBytes, int instanceCount) {
        try {
            glDrawElementsInstanced.invokeExact(mode, count, type, MemorySegment.ofAddress(offsetBytes), instanceCount);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void drawElementsInstancedBaseVertex(int mode, int count, int type, long offsetBytes,
                                         int instanceCount, int baseVertex) {
        if (glDrawElementsInstancedBaseVertex == null) {
            throw new UnsupportedOperationException("glDrawElementsInstancedBaseVertex unavailable");
        }
        try {
            glDrawElementsInstancedBaseVertex.invokeExact(mode, count, type,
                    MemorySegment.ofAddress(offsetBytes), instanceCount, baseVertex);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void depthMask(boolean flag) {
        try { glDepthMask.invokeExact((byte) (flag ? 1 : 0)); } catch (Throwable t) { throw rethrow(t); }
    }

    void depthFunc(int func) {
        try { glDepthFunc.invokeExact(func); } catch (Throwable t) { throw rethrow(t); }
    }

    void frontFace(int mode) {
        try { glFrontFace.invokeExact(mode); } catch (Throwable t) { throw rethrow(t); }
    }

    void cullFace(int mode) {
        try { glCullFace.invokeExact(mode); } catch (Throwable t) { throw rethrow(t); }
    }

    void clearDepth(float value) {
        try {
            if (glClearDepthf != null) {
                glClearDepthf.invokeExact(value);
            } else if (glClearDepth != null) {
                glClearDepth.invokeExact((double) value);
            }
        } catch (Throwable t) { throw rethrow(t); }
    }

    void programParameteri(int program, int pname, int value) {
        if (glProgramParameteri == null) return;
        try { glProgramParameteri.invokeExact(program, pname, value); } catch (Throwable t) { throw rethrow(t); }
    }

    void getProgramBinary(int program, int bufSize, MemorySegment length, MemorySegment binaryFormat, MemorySegment binary) {
        if (glGetProgramBinary == null) throw new UnsupportedOperationException("glGetProgramBinary unavailable");
        try {
            glGetProgramBinary.invokeExact(program, bufSize, length, binaryFormat, binary);
        } catch (Throwable t) { throw rethrow(t); }
    }

    void programBinary(int program, int binaryFormat, MemorySegment binary, int length) {
        if (glProgramBinary == null) throw new UnsupportedOperationException("glProgramBinary unavailable");
        try {
            glProgramBinary.invokeExact(program, binaryFormat, binary, length);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Dispatches a 3D grid of compute workgroups (OpenGL 4.3+).
    void dispatchCompute(int numGroupsX, int numGroupsY, int numGroupsZ) {
        if (glDispatchCompute == null) throw new UnsupportedOperationException("glDispatchCompute unavailable");
        try {
            glDispatchCompute.invokeExact(numGroupsX, numGroupsY, numGroupsZ);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Issues an OpenGL 4.3+ memory barrier; acts as a safe no-op when unsupported.
    void memoryBarrier(int barriers) {
        if (glMemoryBarrier == null) return;
        try {
            glMemoryBarrier.invokeExact(barriers);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Binds a texture level to an image unit for shader image load/store access (OpenGL 4.3+).
    void bindImageTexture(int unit, int texture, int level, boolean layered, int layer, int access, int format) {
        if (glBindImageTexture == null) throw new UnsupportedOperationException("glBindImageTexture unavailable");
        try {
            glBindImageTexture.invokeExact(unit, texture, level, (byte) (layered ? 1 : 0), layer, access, format);
        } catch (Throwable t) { throw rethrow(t); }
    }

    /// Propagates errors and wraps checked throwables from `invokeExact`.
    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException("OpenGL downcall failed", t);
    }
}
