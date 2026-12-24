package cloud.oruto.gpu.d3d11.internal;

import cloud.oruto.spi.gpu.GpuDeviceLostException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;

/// Win64 ABI for system exports and COM vtable slots. No DLL is opened for metadata queries.
@SuppressWarnings("exports")
@NotNullByDefault
public enum Call {
    /// d3d11.dll export.
    D3D11CreateDevice("d3d11.dll", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// dxgi.dll export.
    CreateDXGIFactory1("dxgi.dll", JAVA_INT, ADDRESS, ADDRESS),
    /// d3dcompiler_47.dll export.
    D3DCompile("d3dcompiler_47.dll", JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS),
    /// IUnknown interface query.
    QueryInterface(0, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// IDXGIResource legacy handle.
    GetSharedHandle(8, JAVA_INT, ADDRESS, ADDRESS),
    /// ID3D11Device shared resource import.
    OpenSharedResource(28, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 2.
    Release(2, JAVA_INT, ADDRESS),
    /// COM slot 3.
    GetBufferPointer(3, ADDRESS, ADDRESS),
    /// COM slot 4.
    GetBufferSize(4, JAVA_LONG, ADDRESS),
    /// COM slot 3.
    CreateBuffer(3, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 5.
    CreateTexture2D(5, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 7.
    CreateShaderResourceView(7, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 9.
    CreateRenderTargetView(9, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 11.
    CreateInputLayout(11, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS),
    /// COM slot 12.
    CreateVertexShader(12, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS),
    /// COM slot 15.
    CreatePixelShader(15, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS),
    /// COM slot 20.
    CreateBlendState(20, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 22.
    CreateRasterizerState(22, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 23.
    CreateSamplerState(23, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 24.
    CreateQuery(24, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 39.
    GetDeviceRemovedReason(39, JAVA_INT, ADDRESS),
    /// COM slot 7.
    VSSetConstantBuffers(7, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 8.
    PSSetShaderResources(8, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 9.
    PSSetShader(9, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 10.
    PSSetSamplers(10, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 11.
    VSSetShader(11, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 14.
    Map(14, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 15.
    Unmap(15, null, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 16.
    PSSetConstantBuffers(16, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 17.
    IASetInputLayout(17, null, ADDRESS, ADDRESS),
    /// COM slot 18.
    IASetVertexBuffers(18, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 21.
    DrawInstanced(21, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 24.
    IASetPrimitiveTopology(24, null, ADDRESS, JAVA_INT),
    /// COM slot 28.
    End(28, null, ADDRESS, ADDRESS),
    /// COM slot 29.
    GetData(29, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 33.
    OMSetRenderTargets(33, null, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// COM slot 35.
    OMSetBlendState(35, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 43.
    RSSetState(43, null, ADDRESS, ADDRESS),
    /// COM slot 44.
    RSSetViewports(44, null, ADDRESS, JAVA_INT, ADDRESS),
    /// COM slot 45.
    RSSetScissorRects(45, null, ADDRESS, JAVA_INT, ADDRESS),
    /// COM slot 47.
    CopyResource(47, null, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 48.
    UpdateSubresource(48, null, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 50.
    ClearRenderTargetView(50, null, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 110.
    ClearState(110, null, ADDRESS),
    /// COM slot 111.
    Flush(111, null, ADDRESS),
    /// COM slot 15.
    CreateSwapChainForHwnd(15, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 9.
    GetBuffer(9, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// COM slot 13.
    ResizeBuffers(13, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 22.
    Present1(22, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS);

    /// DLL name for exports, or interface slot for COM.
    private final Object binding;
    /// Signature used for both linking and metadata.
    private final FunctionDescriptor signature;

    /// Describes the complete native parameter list, including COM this.
    Call(Object binding, @Nullable MemoryLayout result, MemoryLayout... parameters) {
        this.binding = binding;
        signature = result == null ? FunctionDescriptor.ofVoid(parameters) : FunctionDescriptor.of(result, parameters);
    }

    /// Lazily links on Windows only.
    @NotNullByDefault
    private static final class Native {
        /// Indexed bound exports or unbound COM handles.
        static final MethodHandle @Unmodifiable [] handles = load();

        /// Loads only system DLLs.
        @SuppressWarnings("restricted")
        private static MethodHandle @Unmodifiable [] load() {
            var linker = Linker.nativeLinker();
            Call[] calls = values();
            var handles = new MethodHandle[calls.length];
            for (Call call : calls) {
                if (call.binding instanceof String dll) {
                    var path = Path.of(System.getenv("SystemRoot"), "System32", dll);
                    var symbol = SymbolLookup.libraryLookup(path, Arena.global()).find(call.name()).orElseThrow();
                    handles[call.ordinal()] = linker.downcallHandle(symbol, call.signature);
                } else handles[call.ordinal()] = linker.downcallHandle(call.signature);
            }
            return handles;
        }
    }

    /// Resolves a method through the actual interface pointer, including proxy implementations.
    @SuppressWarnings("restricted")
    private @Nullable Object invoke(Object[] args) {
        try {
            if (binding instanceof Integer slot) {
                var self = (MemorySegment) args[0];
                var table = self.reinterpret(8).get(ADDRESS, 0);
                var fn = table.reinterpret(8L * (slot + 1)).getAtIndex(ADDRESS, slot);
                var full = new Object[args.length + 1];
                full[0] = fn;
                System.arraycopy(args, 0, full, 1, args.length);
                args = full;
            }
            return Native.handles[ordinal()].invokeWithArguments(args);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a void method.
    void run(Object... args) {
        invoke(args);
    }

    /// Retrieves an HRESULT or reference count.
    int result(Object... args) {
        return (int) invoke(args);
    }

    /// Distinguishes device removal from programming errors.
    int check(Object... args) {
        int hr = result(args);
        if (hr >= 0) return hr;
        String message = name() + " failed: 0x" + Integer.toHexString(hr);
        if (hr == 0x887a0005 || hr == 0x887a0006 || hr == 0x887a0007 || hr == 0x887a0020) {
            throw new GpuDeviceLostException(message);
        }
        throw new IllegalStateException(message);
    }

    /// Borrows a blob's storage while its COM reference remains live.
    @SuppressWarnings("restricted")
    static MemorySegment blob(MemorySegment pointer) {
        var args = new Object[]{pointer};
        return ((MemorySegment) GetBufferPointer.invoke(args)).reinterpret((long) GetBufferSize.invoke(args));
    }

    /// Canonical metadata generated from the actual argument layouts.
    public static String metadata() {
        var signatures = new LinkedHashSet<String>();
        for (var call : values()) {
            var type = call.signature.returnLayout().map(Call::type).orElse("void");
            var args = call.signature.argumentLayouts().stream().map(Call::type)
                    .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
            signatures.add("      {\"returnType\": \"" + type + "\", \"parameterTypes\": [" + args + "]}");
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", signatures) + "\n    ]\n  }\n}\n";
    }

    /// Canonical C type for this ABI.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "void*";
        if (layout.equals(JAVA_INT)) return "int";
        if (layout.equals(JAVA_LONG)) return "long long";
        throw new IllegalArgumentException(layout.toString());
    }
}
