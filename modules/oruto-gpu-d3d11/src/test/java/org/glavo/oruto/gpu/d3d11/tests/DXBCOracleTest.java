package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.win32.abi.Win32Libraries;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Windows SDK oracles isolated from the runtime module and its native-image metadata.
@NotNullByDefault
@EnabledOnOs(OS.WINDOWS)
@SuppressWarnings("restricted")
final class DXBCOracleTest {
    /// Resolves a borrowed COM method while its owner is alive.
    private static MethodHandle method(MemorySegment owner, int index, ValueLayout result, MemoryLayout... args) {
        var table = owner.reinterpret(8).get(ADDRESS, 0).reinterpret((index + 1L) * 8);
        return Linker.nativeLinker().downcallHandle(table.getAtIndex(ADDRESS, index), FunctionDescriptor.of(result, args));
    }

    /// Releases a shader, input layout, device or disassembly blob.
    private static void release(MemorySegment owner) throws Throwable {
        method(owner, 2, JAVA_INT, ADDRESS).invoke(owner);
    }

    /// Both built-in libraries in source order.
    private static @Unmodifiable List<ShaderBundle> libraries() {
        return List.of(OrutoUIShaders.compileBundle(), Oruto3DShaders.compileBundle());
    }

    /// The system disassembler must recognize the advertised shader profile for every entry.
    @Test void disassemble() throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("d3dcompiler_47.dll"), arena);
            var disassemble = Linker.nativeLinker().downcallHandle(library.find("D3DDisassemble").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS, ADDRESS));
            int count = 0;
            for (var bundle : libraries()) {
                for (var entry : bundle.entries().values()) {
                    var bytes = arena.allocateFrom(JAVA_BYTE, bundle.payload(entry.name(), ShaderTarget.DXBC_5_0));
                    var out = arena.allocate(ADDRESS);
                    int hr = (int) disassemble.invokeExact(bytes, bytes.byteSize(), 0, NULL, out);
                    assertEquals(0, hr, entry.name());
                    var blob = out.get(ADDRESS, 0);
                    try {
                        var pointer = (MemorySegment) method(blob, 3, ADDRESS, ADDRESS).invokeExact(blob);
                        long length = (long) method(blob, 4, JAVA_LONG, ADDRESS).invokeExact(blob);
                        String assembly = pointer.reinterpret(length).getString(0);
                        assertTrue(assembly.contains(entry.stage() == ShaderStage.VERTEX ? "vs_5_0" : "ps_5_0"), entry.name());
                        assertTrue(assembly.contains("ret"), entry.name());
                    } finally {
                        release(blob);
                    }
                    count++;
                }
            }
            assertEquals(26, count);
        }
    }

    /// Enables the optional debug layer when installed, falling back only for DXGI_ERROR_SDK_COMPONENT_MISSING.
    @Test void warpShadersAndLayouts() throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("d3d11.dll"), arena);
            var create = Linker.nativeLinker().downcallHandle(library.find("D3D11CreateDevice").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT,
                            JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
            var out = arena.allocate(ADDRESS);
            int hr = (int) create.invokeExact(NULL, 5, NULL, 2, NULL, 0, 7, out, NULL, NULL);
            if (hr == 0x887a002d) hr = (int) create.invokeExact(NULL, 5, NULL, 0, NULL, 0, 7, out, NULL, NULL);
            assertEquals(0, hr);
            var device = out.get(ADDRESS, 0);
            try {
                for (var bundle : libraries()) {
                    for (var entry : bundle.entries().values()) {
                        boolean vertex = entry.stage() == ShaderStage.VERTEX;
                        var bytes = arena.allocateFrom(JAVA_BYTE, bundle.payload(entry.name(), ShaderTarget.DXBC_5_0));
                        var shader = method(device, vertex ? 12 : 15, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS);
                        int status = (int) shader.invokeExact(device, bytes, bytes.byteSize(), NULL, out);
                        assertEquals(0, status, entry.name());
                        release(out.get(ADDRESS, 0));
                        if (vertex) {
                            var elements = arena.allocate(4 * 32, 8);
                            assertEquals(4, entry.vertexInputs().size());
                            for (var attribute : entry.vertexInputs()) {
                                long at = attribute.location() * 32L;
                                elements.set(ADDRESS, at, arena.allocateFrom(attribute.semanticName()));
                                elements.set(JAVA_INT, at + 8, attribute.semanticIndex());
                                elements.set(JAVA_INT, at + 12, 2); // DXGI_FORMAT_R32G32B32A32_FLOAT
                                elements.set(JAVA_INT, at + 20, attribute.offsetBytes());
                                elements.set(JAVA_INT, at + 24, attribute.perInstance() ? 1 : 0);
                                elements.set(JAVA_INT, at + 28, attribute.perInstance() ? 1 : 0);
                            }
                            var layout = method(device, 11, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS);
                            status = (int) layout.invokeExact(device, elements, 4, bytes, bytes.byteSize(), out);
                            assertEquals(0, status, entry.name());
                            release(out.get(ADDRESS, 0));
                        }
                    }
                }
            } finally {
                release(device);
            }
        }
    }
}
