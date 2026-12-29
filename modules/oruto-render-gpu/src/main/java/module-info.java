module org.glavo.oruto.render.gpu {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.spi;

    provides org.glavo.oruto.scene.GpuSceneRendererProvider
            with org.glavo.oruto.render.gpu.DefaultGpuSceneRendererProvider;

    exports org.glavo.oruto.render.gpu;
}
