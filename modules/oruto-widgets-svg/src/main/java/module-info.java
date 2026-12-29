/// SVG widget and icon adapters bridging oruto-widgets and oruto-svg.
module org.glavo.oruto.widgets.svg {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.widgets;
    requires transitive org.glavo.oruto.svg;

    exports org.glavo.oruto.widgets.svg;
}
