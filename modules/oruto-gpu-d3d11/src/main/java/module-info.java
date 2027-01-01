/// Direct3D 11 device provider for Windows.
@SuppressWarnings("module")
module org.glavo.oruto.gpu.d3d11 {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires org.glavo.oruto.shader;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.gpu.d3d11;
    provides org.glavo.oruto.spi.gpu.GPUBackendProvider with org.glavo.oruto.gpu.d3d11.D3D11GPUBackendProvider;
}
