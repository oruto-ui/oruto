// The downstream renderers are absent from the scene compilation path.
@SuppressWarnings("module")
module org.glavo.oruto.scene {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.scene;
    exports org.glavo.oruto.scene.composition;
    exports org.glavo.oruto.scene.geometry;
    exports org.glavo.oruto.scene.tree;
    exports org.glavo.oruto.scene.sync;
    exports org.glavo.oruto.scene.resource;
    exports org.glavo.oruto.scene.raster to org.glavo.oruto.render.cpu, org.glavo.oruto.scene3d;
    exports org.glavo.oruto.scene.strips to org.glavo.oruto.render.cpu, org.glavo.oruto.render.gpu;
}
