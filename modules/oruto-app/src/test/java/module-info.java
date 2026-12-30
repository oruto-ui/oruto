/// Unit tests for the Oruto application bootstrap layer.
module org.glavo.oruto.app.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.svg;
    requires org.glavo.oruto.font.svg;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.gpu.web;
    requires org.glavo.oruto.gpu.d3d11;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.platform.web;
    requires java.net.http;
    requires org.glavo.oruto.app;

    uses org.glavo.oruto.core.font.SVGGlyphRendererProvider;

    provides org.glavo.oruto.spi.gpu.GPUBackendProvider with
            org.glavo.oruto.app.tests.BackendSelectionTest.Adapters,
            org.glavo.oruto.app.tests.RuntimeGPUSwitchingTest.MockGPUBackendProvider;

    opens org.glavo.oruto.app.tests to org.junit.platform.commons;
}
