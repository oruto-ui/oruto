/// Lookless desktop controls and typed theme tokens.
module org.glavo.oruto.widgets {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.svg;

    exports org.glavo.oruto.widgets;
    exports org.glavo.oruto.widgets.theme;
    exports org.glavo.oruto.widgets.icon;
    exports org.glavo.oruto.widgets.collection;
    exports org.glavo.oruto.widgets.editor;
}
