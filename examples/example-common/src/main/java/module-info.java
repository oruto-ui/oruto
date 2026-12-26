/// Shared desktop and headless launch scaffolding for standalone Oruto examples.
module cloud.oruto.example.common {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.i18n;
    requires transitive cloud.oruto.app;

    uses cloud.oruto.spi.host.PlatformHostProvider;
    uses cloud.oruto.spi.gpu.GpuHalProvider;

    exports cloud.oruto.example.common;
}
