module cloud.oruto.scene {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.scene;
    exports cloud.oruto.scene.geometry;
    exports cloud.oruto.scene.tree;
    exports cloud.oruto.scene.sync;
}
