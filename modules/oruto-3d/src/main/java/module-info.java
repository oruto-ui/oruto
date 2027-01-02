/// Pure-Java 3D math, procedural meshes, scene graph, ray picking, hardware/software Z-buffer renderers, and Viewport3DWidget widget.
module org.glavo.oruto.scene3d {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.image;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.render.gpu;

    exports org.glavo.oruto.scene3d;
    exports org.glavo.oruto.scene3d.animation;
    exports org.glavo.oruto.scene3d.gizmo;
    exports org.glavo.oruto.scene3d.gltf;
    exports org.glavo.oruto.scene3d.math;
    exports org.glavo.oruto.scene3d.mesh;
}
