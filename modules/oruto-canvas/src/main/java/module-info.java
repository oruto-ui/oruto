/// Spatially indexed large-scale 2D interactive graphics scene, multi-viewport canvas, and minimap for Oruto.
@SuppressWarnings("module")
module org.glavo.oruto.canvas {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    exports org.glavo.oruto.canvas;
}
