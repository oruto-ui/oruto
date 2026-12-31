/// Standalone end-to-end rendering and UI frame-pipeline benchmark suite for Oruto.
module org.glavo.oruto.example.benchmark {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.example.common;
    requires org.glavo.oruto.app;
    requires org.glavo.oruto.base;
    requires org.glavo.oruto.spi;
    requires org.glavo.oruto.scene;
    requires org.glavo.oruto.text;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;
    requires org.glavo.oruto.svg;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.theme;
    requires org.glavo.oruto.theme.fluent2;
    requires org.glavo.oruto.theme.material3;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.collection;
    requires org.glavo.oruto.widgets.svg;
    requires org.glavo.oruto.charts;
    requires org.glavo.oruto.scene3d;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.devtools;

    uses org.glavo.oruto.spi.host.PlatformHostProvider;

    exports org.glavo.oruto.example.benchmark;
    exports org.glavo.oruto.example.benchmark.scenes;
}
