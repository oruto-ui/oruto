module org.glavo.oruto.render.cpu {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.scene;

    provides org.glavo.oruto.scene.SoftwareRendererProvider
            with org.glavo.oruto.render.cpu.CpuSoftwareRendererProvider;

    exports org.glavo.oruto.render.cpu;
}
