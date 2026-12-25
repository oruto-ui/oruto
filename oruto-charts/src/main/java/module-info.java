/// Interactive Plotly-style scientific and business charts with primitive data columns and vector scene output.
module cloud.oruto.charts {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.text;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.widgets;
    requires transitive cloud.oruto.scene3d;

    exports cloud.oruto.charts;
    exports cloud.oruto.charts.data;
    exports cloud.oruto.charts.scale;
    exports cloud.oruto.charts.trace;
}
