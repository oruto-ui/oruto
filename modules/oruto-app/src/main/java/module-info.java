/// High-level application bootstrap, asset management, and presentation layer for Oruto.
module cloud.oruto.app {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;
    requires transitive cloud.oruto.font;
    requires transitive cloud.oruto.text;
    requires transitive cloud.oruto.image;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.widgets;
    requires transitive cloud.oruto.svg;
    requires transitive cloud.oruto.render.cpu;
    requires transitive cloud.oruto.render.gpu;
    uses cloud.oruto.spi.host.PlatformHostProvider;
    uses cloud.oruto.spi.gpu.GpuHalProvider;
    exports cloud.oruto.app;
}
