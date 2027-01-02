package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.LinkedHashSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;

/// Win64 ABI for system exports and COM vtable slots. No DLL is opened for metadata queries.
@NotNullByDefault
public enum Call {
    /// d3d11.dll export.
    D3D11CreateDevice("d3d11.dll", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// dxgi.dll export.
    CreateDXGIFactory1("dxgi.dll", JAVA_INT, ADDRESS, ADDRESS),
    /// Optional dcomp.dll export (Windows 8+).
    DCompositionCreateDevice("dcomp.dll", JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// kernel32.dll wait helper for DXGI frame latency waitable objects.
    WaitForSingleObjectEx("kernel32.dll", JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    /// kernel32.dll handle release for DXGI frame latency waitable objects.
    CloseHandle("kernel32.dll", JAVA_INT, ADDRESS),
    /// IDXGIFactory1::EnumAdapters1.
    EnumAdapters1(12, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    /// IDXGIAdapter1::GetDesc1.
    GetDesc1(10, JAVA_INT, ADDRESS, ADDRESS),
    /// IUnknown interface query.
    QueryInterface(0, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// IDXGIResource legacy handle.
    GetSharedHandle(8, JAVA_INT, ADDRESS, ADDRESS),
    /// ID3D11Device shared resource import.
    OpenSharedResource(28, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 2.
    Release(2, JAVA_INT, ADDRESS),
    /// COM slot 3.
    CreateBuffer(3, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 5.
    CreateTexture2D(5, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 7.
    CreateShaderResourceView(7, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 8.
    CreateUnorderedAccessView(8, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 9.
    CreateRenderTargetView(9, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 10.
    CreateDepthStencilView(10, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 11.
    CreateInputLayout(11, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS),
    /// COM slot 12.
    CreateVertexShader(12, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS),
    /// COM slot 15.
    CreatePixelShader(15, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS),
    /// COM slot 18.
    CreateComputeShader(18, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS),
    /// COM slot 20.
    CreateBlendState(20, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 21.
    CreateDepthStencilState(21, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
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
    /// COM slot 12.
    DrawIndexed(12, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 13.
    Draw(13, null, ADDRESS, JAVA_INT, JAVA_INT),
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
    /// COM slot 19.
    IASetIndexBuffer(19, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 20.
    DrawIndexedInstanced(20, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 21.
    DrawInstanced(21, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 24.
    IASetPrimitiveTopology(24, null, ADDRESS, JAVA_INT),
    /// COM slot 25.
    VSSetShaderResources(25, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 26.
    VSSetSamplers(26, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 28.
    End(28, null, ADDRESS, ADDRESS),
    /// COM slot 29.
    GetData(29, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 33.
    OMSetRenderTargets(33, null, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// COM slot 35.
    OMSetBlendState(35, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 36.
    OMSetDepthStencilState(36, null, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 41.
    Dispatch(41, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 43.
    RSSetState(43, null, ADDRESS, ADDRESS),
    /// COM slot 44.
    RSSetViewports(44, null, ADDRESS, JAVA_INT, ADDRESS),
    /// COM slot 45.
    RSSetScissorRects(45, null, ADDRESS, JAVA_INT, ADDRESS),
    /// COM slot 46.
    CopySubresourceRegion(46, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    /// COM slot 47.
    CopyResource(47, null, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 48.
    UpdateSubresource(48, null, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 50.
    ClearRenderTargetView(50, null, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 53.
    ClearDepthStencilView(53, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_FLOAT, JAVA_BYTE),
    /// COM slot 67.
    CSSetShaderResources(67, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 68.
    CSSetUnorderedAccessViews(68, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS),
    /// COM slot 69.
    CSSetShader(69, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// COM slot 70.
    CSSetSamplers(70, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 71.
    CSSetConstantBuffers(71, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// COM slot 110.
    ClearState(110, null, ADDRESS),
    /// COM slot 111.
    Flush(111, null, ADDRESS),
    /// ID3D11DeviceContext1::VSSetConstantBuffers1 (slot 119).
    VSSetConstantBuffers1(119, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// ID3D11DeviceContext1::PSSetConstantBuffers1 (slot 123).
    PSSetConstantBuffers1(123, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// ID3D11DeviceContext1::CSSetConstantBuffers1 (slot 124).
    CSSetConstantBuffers1(124, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// IDXGIFactory::CreateSwapChain.
    CreateSwapChain(10, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// IDXGISwapChain::Present.
    Present(8, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    /// COM slot 15.
    CreateSwapChainForHwnd(15, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// COM slot 9.
    GetBuffer(9, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// COM slot 13.
    ResizeBuffers(13, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// COM slot 22.
    Present1(22, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// IDXGISwapChain3::CheckColorSpaceSupport (slot 29).
    CheckColorSpaceSupport(29, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    /// IDXGISwapChain3::SetColorSpace1 (slot 30).
    SetColorSpace1(30, JAVA_INT, ADDRESS, JAVA_INT),
    /// IDXGIFactory2::CreateSwapChainForComposition (slot 24).
    CreateSwapChainForComposition(24, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// IDXGISwapChain2::SetMaximumFrameLatency (slot 31).
    SetMaximumFrameLatency(31, JAVA_INT, ADDRESS, JAVA_INT),
    /// IDXGISwapChain2::GetFrameLatencyWaitableObject (slot 33).
    GetFrameLatencyWaitableObject(33, ADDRESS, ADDRESS),
    /// IDCompositionDevice::Commit (slot 3).
    Commit(3, JAVA_INT, ADDRESS),
    /// IDCompositionDevice::CreateTargetForHwnd (slot 6).
    CreateTargetForHwnd(6, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS),
    /// IDCompositionDevice::CreateVisual (slot 7).
    CreateVisual(7, JAVA_INT, ADDRESS, ADDRESS),
    /// IDCompositionTarget::SetRoot (slot 3).
    SetRoot(3, JAVA_INT, ADDRESS, ADDRESS),
    /// IDCompositionVisual::SetContent (slot 15).
    SetContent(15, JAVA_INT, ADDRESS, ADDRESS);

    /// DLL name for exports, or interface slot for COM.
    private final Object binding;
    /// Signature used for both linking and metadata.
    private final FunctionDescriptor signature;

    /// Describes the complete native parameter list, including COM this.
    Call(Object binding, @Nullable MemoryLayout result, MemoryLayout... parameters) {
        this.binding = binding;
        signature = result == null ? FunctionDescriptor.ofVoid(parameters) : FunctionDescriptor.of(result, parameters);
    }

    /// Tests every required system export without retaining the probe libraries.
    public static boolean isAvailable() {
        return Probe.AVAILABLE;
    }

    /// Optional DLL exports may be absent on Windows 7/8 or reduced installations.
    boolean optional() {
        return this == DCompositionCreateDevice;
    }

    /// Tests whether this call's symbol was resolved on the current host.
    boolean available() {
        return isAvailable() && Native.handles[ordinal()] != null;
    }

    /// Keeps metadata generation independent of the host GPU runtime.
    @NotNullByDefault
    private static final class Probe {
        /// Process-wide result of the first discovery request.
        static final boolean AVAILABLE = available();

        /// Never attempt a Win64 binding from an unsupported process.
        @SuppressWarnings("restricted")
        private static boolean available() {
            if (ADDRESS.byteSize() != 8 || !System.getProperty("os.name", "").startsWith("Windows")) return false;
            try (var arena = Arena.ofConfined()) {
                for (var call : values()) {
                    if (call.optional()) continue;
                    if (call.binding instanceof String dll && SymbolLookup.libraryLookup(
                            org.glavo.oruto.win32.abi.Win32Libraries.system32Dll(dll), arena).find(call.name()).isEmpty()) return false;
                }
                return true;
            } catch (RuntimeException | LinkageError missing) {
                return false;
            }
        }
    }

    /// Lazily links on Windows only.
    @NotNullByDefault
    private static final class Native {
        /// Indexed bound exports or unbound COM handles (`null` for unavailable optional exports).
        static final @Nullable MethodHandle @Unmodifiable [] handles = load();

        /// Loads only system DLLs.
        @SuppressWarnings("restricted")
        private static @Nullable MethodHandle @Unmodifiable [] load() {
            var linker = Linker.nativeLinker();
            Call[] calls = values();
            var handles = new @Nullable MethodHandle[calls.length];
            for (Call call : calls) {
                if (call.binding instanceof String dll) {
                    try {
                        var path = org.glavo.oruto.win32.abi.Win32Libraries.system32Dll(dll);
                        var symbol = SymbolLookup.libraryLookup(path, Arena.global()).find(call.name());
                        if (symbol.isEmpty() && call.optional()) continue;
                        handles[call.ordinal()] = linker.downcallHandle(symbol.orElseThrow(), call.signature);
                    } catch (RuntimeException | LinkageError missing) {
                        if (!call.optional()) throw missing;
                    }
                } else handles[call.ordinal()] = linker.downcallHandle(call.signature);
            }
            return handles;
        }
    }

    /// Last interface per thread and method. A new COM reference has a distinct segment identity.
    @NotNullByDefault
    private static final class Slot {
        /// Retains only the borrowed address and selected entry.
        MemorySegment owner = MemorySegment.NULL, entry = MemorySegment.NULL;
    }

    /// Vtable entries are resolved once for a stable immediate context.
    private final ThreadLocal<Slot> last = ThreadLocal.withInitial(Slot::new);

    /// Looks up a method only on an interface transition.
    @SuppressWarnings("restricted")
    private MemorySegment fn(MemorySegment self) {
        var cache = last.get();
        if (cache.owner != self) {
            int index = (int) binding;
            cache.entry = self.reinterpret(8).get(ADDRESS, 0).reinterpret(8L * (index + 1)).getAtIndex(ADDRESS, index);
            cache.owner = self;
        }
        return cache.entry;
    }

    /// Typed dispatch for D3D11CreateDevice.
    int result(MemorySegment a0, int a1, MemorySegment a2, int a3, MemorySegment a4, int a5, int a6, MemorySegment a7, MemorySegment a8, MemorySegment a9) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(a0, a1, a2, a3, a4, a5, a6, a7, a8, a9);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, int a1, MemorySegment a2, int a3, MemorySegment a4, int a5, int a6, MemorySegment a7, MemorySegment a8, MemorySegment a9) { return checked(result(a0, a1, a2, a3, a4, a5, a6, a7, a8, a9)); }

    /// Typed dispatch for CreateDXGIFactory1, GetSharedHandle.
    int result(MemorySegment a0, MemorySegment a1) {
        try {
            if (binding instanceof String) return (int) Native.handles[ordinal()].invokeExact(a0, a1);
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1) { return checked(result(a0, a1)); }

    /// Preserves DXGI_ERROR_NOT_FOUND as the enumeration terminator.
    int result(MemorySegment factory, int index, MemorySegment out) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(factory), factory, index, out);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for DCompositionCreateDevice, QueryInterface, CreateBlendState, CreateRasterizerState, CreateSamplerState, CreateQuery.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            if (binding instanceof String) return (int) Native.handles[ordinal()].invokeExact(a0, a1, a2);
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, MemorySegment a2) { return checked(result(a0, a1, a2)); }

    /// Typed dispatch for OpenSharedResource, CreateBuffer, CreateTexture2D, CreateShaderResourceView, CreateRenderTargetView.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3) { return checked(result(a0, a1, a2, a3)); }

    /// Typed dispatch for CloseHandle, Release, GetDeviceRemovedReason, Commit.
    int result(MemorySegment a0) {
        try {
            if (binding instanceof String) return (int) Native.handles[ordinal()].invokeExact(a0);
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for GetFrameLatencyWaitableObject.
    MemorySegment pointer(MemorySegment a0) {
        try {
            return (MemorySegment) Native.handles[ordinal()].invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for WaitForSingleObjectEx.
    int result(MemorySegment a0, int a1, int a2) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CreateTargetForHwnd.
    int result(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CreateSwapChainForComposition.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3, MemorySegment a4) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CreateInputLayout.
    int result(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4, MemorySegment a5) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4, MemorySegment a5) { return checked(result(a0, a1, a2, a3, a4, a5)); }

    /// Typed dispatch for CreateVertexShader, CreatePixelShader, CreateComputeShader.
    int result(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3, MemorySegment a4) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3, MemorySegment a4) { return checked(result(a0, a1, a2, a3, a4)); }

    /// Typed dispatch for VSSetConstantBuffers, PSSetShaderResources, PSSetSamplers, PSSetConstantBuffers,
    /// CSSetConstantBuffers, CSSetShaderResources, CSSetSamplers.
    void run(MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CSSetUnorderedAccessViews.
    void run(MemorySegment a0, int a1, int a2, MemorySegment a3, MemorySegment a4) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for PSSetShader, VSSetShader, CSSetShader, OMSetBlendState.
    void run(MemorySegment a0, MemorySegment a1, MemorySegment a2, int a3) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for Map.
    int result(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, MemorySegment a5) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, MemorySegment a5) { return checked(result(a0, a1, a2, a3, a4, a5)); }

    /// Typed dispatch for Unmap.
    void run(MemorySegment a0, MemorySegment a1, int a2) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for IASetInputLayout, End, RSSetState.
    void run(MemorySegment a0, MemorySegment a1) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for IASetVertexBuffers.
    void run(MemorySegment a0, int a1, int a2, MemorySegment a3, MemorySegment a4, MemorySegment a5) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for DrawInstanced.
    void run(MemorySegment a0, int a1, int a2, int a3, int a4) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for DrawIndexedInstanced.
    void run(MemorySegment a0, int a1, int a2, int a3, int a4, int a5) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for DrawIndexed, Dispatch.
    void run(MemorySegment a0, int a1, int a2, int a3) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for Draw.
    void run(MemorySegment a0, int a1, int a2) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for IASetIndexBuffer.
    void run(MemorySegment a0, MemorySegment a1, int a2, int a3) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CopySubresourceRegion.
    void run(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, int a5, MemorySegment a6, int a7, MemorySegment a8) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6, a7, a8);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for ClearDepthStencilView.
    void run(MemorySegment a0, MemorySegment a1, int a2, float a3, byte a4) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for IASetPrimitiveTopology.
    void run(MemorySegment a0, int a1) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for GetData.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, int a3, int a4) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, MemorySegment a1, MemorySegment a2, int a3, int a4) { return checked(result(a0, a1, a2, a3, a4)); }

    /// Typed dispatch for OMSetRenderTargets.
    void run(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for RSSetViewports, RSSetScissorRects.
    void run(MemorySegment a0, int a1, MemorySegment a2) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CopyResource, ClearRenderTargetView.
    void run(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for UpdateSubresource.
    void run(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, MemorySegment a4, int a5, int a6) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for ClearState, Flush.
    void run(MemorySegment a0) {
        try {
            Native.handles[ordinal()].invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for CreateSwapChainForHwnd.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3, MemorySegment a4, MemorySegment a5, MemorySegment a6) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for GetBuffer.
    int result(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) { return checked(result(a0, a1, a2, a3)); }

    /// Typed dispatch for ResizeBuffers.
    int result(MemorySegment a0, int a1, int a2, int a3, int a4, int a5) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, int a1, int a2, int a3, int a4, int a5) { return checked(result(a0, a1, a2, a3, a4, a5)); }

    /// Presents an original DXGI swapchain.
    int check(MemorySegment chain, int interval, int flags) {
        int hr;
        try {
            hr = (int) Native.handles[ordinal()].invokeExact(fn(chain), chain, interval, flags);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
        return checked(hr);
    }

    /// Typed dispatch for SetColorSpace1.
    int result(MemorySegment a0, int a1) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Typed dispatch for Present1.
    int result(MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            return (int) Native.handles[ordinal()].invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Validates the returned HRESULT.
    int check(MemorySegment a0, int a1, int a2, MemorySegment a3) { return checked(result(a0, a1, a2, a3)); }

    /// Allows unsupported swap effects to be retried while propagating device loss.
    boolean accepted(int hr) {
        if (hr == 0x887a0005 || hr == 0x887a0006 || hr == 0x887a0007 || hr == 0x887a0020) {
            throw new GPUDeviceLostException(name() + " failed: 0x" + Integer.toHexString(hr));
        }
        return hr >= 0;
    }

    /// Requires a successful HRESULT for non-optional operations.
    int checked(int hr) {
        if (accepted(hr)) return hr;
        throw new IllegalStateException(name() + " failed: 0x" + Integer.toHexString(hr));
    }

    /// Canonical metadata generated from the actual argument layouts.
    public static String metadata() {
        var signatures = new LinkedHashSet<String>();
        for (var call : values()) signatures.add(ForeignMetadataJSON.formatDowncall(call.signature));
        return "{\n" + ForeignMetadataJSON.foreign(signatures, java.util.List.of()) + "\n}\n";
    }
}
