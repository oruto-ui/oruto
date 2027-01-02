/// Optional Java Vector API SIMD kernel acceleration for {@code oruto-render-cpu}.
/// Exports no public API and is discovered automatically via {@link java.util.ServiceLoader}
/// when placed on the module path alongside {@code jdk.incubator.vector}.
module org.glavo.oruto.render.cpu.simd {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.render.cpu;
    requires jdk.incubator.vector;

    provides org.glavo.oruto.render.cpu.internal.kernel.TileKernelProvider
            with org.glavo.oruto.render.cpu.simd.VectorSIMDTileKernelProvider;
}
