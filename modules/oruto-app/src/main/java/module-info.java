/// High-level application bootstrap, asset management, and pluggable presentation layer for Oruto.
module org.glavo.oruto.app {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.font;
    requires transitive org.glavo.oruto.text;
    requires transitive org.glavo.oruto.image;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.theme;

    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    uses org.glavo.oruto.spi.gpu.GPUBackendProvider;
    uses org.glavo.oruto.core.font.SVGGlyphRendererProvider;
    uses org.glavo.oruto.scene.SoftwareRendererProvider;
    uses org.glavo.oruto.scene.GPUSceneRendererProvider;

    exports org.glavo.oruto.app;
}
