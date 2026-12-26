// The downstream renderers are absent from the scene compilation path.
@SuppressWarnings("module")
module cloud.oruto.scene {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.scene;
    exports cloud.oruto.scene.geometry;
    exports cloud.oruto.scene.tree;
    exports cloud.oruto.scene.sync;
    exports cloud.oruto.scene.raster to cloud.oruto.render.cpu, cloud.oruto.scene3d;
    exports cloud.oruto.scene.strips to cloud.oruto.render.cpu, cloud.oruto.render.gpu;
}
