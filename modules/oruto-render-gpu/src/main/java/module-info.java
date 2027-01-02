/// GPU rendering of retained scenes through the portable GPU contracts.
module org.glavo.oruto.render.gpu {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.shader;
    requires transitive org.glavo.oruto.spi;

    provides org.glavo.oruto.scene.GPUSceneRendererProvider
            with org.glavo.oruto.render.gpu.DefaultGPUSceneRendererProvider;

    exports org.glavo.oruto.render.gpu;
    exports org.glavo.oruto.render.gpu.graph;
}
