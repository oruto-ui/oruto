/// Software rasterization of retained scenes.
module org.glavo.oruto.render.cpu {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.scene;

    uses org.glavo.oruto.render.cpu.internal.kernel.TileKernelProvider;

    provides org.glavo.oruto.scene.SoftwareRendererProvider
            with org.glavo.oruto.render.cpu.CPUSoftwareRendererProvider;

    exports org.glavo.oruto.render.cpu;
    exports org.glavo.oruto.render.cpu.internal.kernel to org.glavo.oruto.render.cpu.simd;
}
