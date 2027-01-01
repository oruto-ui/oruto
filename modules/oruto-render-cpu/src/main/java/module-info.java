/// Software rasterization of retained scenes.
module org.glavo.oruto.render.cpu {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.scene;

    provides org.glavo.oruto.scene.SoftwareRendererProvider
            with org.glavo.oruto.render.cpu.CPUSoftwareRendererProvider;

    exports org.glavo.oruto.render.cpu;
}
