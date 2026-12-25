/// Shared desktop and headless launch scaffolding for standalone Oruto examples.
module cloud.oruto.example.common {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.i18n;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;
    requires transitive cloud.oruto.font;
    requires transitive cloud.oruto.text;
    requires transitive cloud.oruto.image;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.widgets;
    requires transitive cloud.oruto.render.cpu;
    requires transitive cloud.oruto.render.gpu;

    uses cloud.oruto.spi.host.PlatformHostProvider;
    uses cloud.oruto.spi.gpu.GpuHalProvider;

    exports cloud.oruto.example.common;
}
