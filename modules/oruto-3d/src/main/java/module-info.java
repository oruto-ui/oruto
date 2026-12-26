/// Pure-Java 3D math, procedural meshes, scene graph, ray picking, hardware/software Z-buffer renderers, and Viewport3D widget.
module cloud.oruto.scene3d {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.core;

    exports cloud.oruto.scene3d;
    exports cloud.oruto.scene3d.math;
    exports cloud.oruto.scene3d.mesh;
}
