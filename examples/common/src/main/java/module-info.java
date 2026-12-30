/// Shared desktop and headless launch scaffolding for standalone Oruto examples.
module org.glavo.oruto.example.common {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.i18n;
    requires transitive org.glavo.oruto.app;

    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    uses org.glavo.oruto.spi.gpu.GPUBackendProvider;

    exports org.glavo.oruto.example.common;
}
