/// Direct3D 11 device provider for Windows.
@SuppressWarnings("module")
module cloud.oruto.gpu.d3d11 {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.gpu.d3d11;
    provides cloud.oruto.spi.gpu.GpuHalProvider with cloud.oruto.gpu.d3d11.D3D11GpuHalProvider;
}
