/// Interactive Plotly-style scientific and business charts with primitive data columns and vector scene output.
module org.glavo.oruto.charts {
    requires static transitive org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.text;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.widgets;
    requires transitive org.glavo.oruto.scene3d;

    exports org.glavo.oruto.charts;
    exports org.glavo.oruto.charts.data;
    exports org.glavo.oruto.charts.scale;
    exports org.glavo.oruto.charts.trace;
}
