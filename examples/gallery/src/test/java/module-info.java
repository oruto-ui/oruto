/// Public discovery contracts.
open module org.glavo.oruto.example.gallery.tests {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.test;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.base;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.spi;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.theme;
    requires org.glavo.oruto.text;
    requires org.glavo.oruto.theme.material3;
    requires org.glavo.oruto.theme.spectrum2;
    requires org.glavo.oruto.theme.fluent2;
    requires org.glavo.oruto.terminal;
    requires org.glavo.oruto.platform.web;
    requires org.glavo.oruto.example.gallery;

    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    uses org.glavo.oruto.spi.gpu.GPUBackendProvider;
}
