/// Self-contained game launcher showcase.
module org.glavo.oruto.example.launcher {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.example.common;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.collection;
    requires org.glavo.oruto.widgets.filechooser;
    requires org.glavo.oruto.scene3d;
    requires org.glavo.oruto.charts;
    requires org.glavo.oruto.terminal;
    requires org.glavo.oruto.theme.spectrum2;
    requires org.glavo.oruto.theme.material3;
    requires org.glavo.oruto.theme.fluent2;
    requires org.glavo.oruto.render.cpu;

    exports org.glavo.oruto.example.launcher;
}
