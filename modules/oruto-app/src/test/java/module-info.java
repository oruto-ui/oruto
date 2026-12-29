/// Unit tests for the Oruto application bootstrap layer.
module org.glavo.oruto.app.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.gpu.web;
    requires org.glavo.oruto.gpu.d3d11;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.platform.web;
    requires java.net.http;
    requires org.glavo.oruto.app;
    requires org.glavo.oruto.widgets;

    provides org.glavo.oruto.spi.gpu.GpuHalProvider with
            org.glavo.oruto.app.tests.BackendSelectionTest.Adapters;

    opens org.glavo.oruto.app.tests to org.junit.platform.commons;
}
