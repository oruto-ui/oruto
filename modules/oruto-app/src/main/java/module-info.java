/// High-level application bootstrap, asset management, and presentation layer for Oruto.
module org.glavo.oruto.app {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.font;
    requires transitive org.glavo.oruto.text;
    requires transitive org.glavo.oruto.image;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.widgets;
    requires transitive org.glavo.oruto.svg;
    requires transitive org.glavo.oruto.render.cpu;
    requires transitive org.glavo.oruto.render.gpu;
    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    uses org.glavo.oruto.spi.gpu.GpuHalProvider;
    exports org.glavo.oruto.app;
}
