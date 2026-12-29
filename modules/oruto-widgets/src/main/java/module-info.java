/// Lookless desktop controls built on core runtime and theme tokens.
module org.glavo.oruto.widgets {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.theme;
    requires transitive org.glavo.oruto.svg;

    exports org.glavo.oruto.widgets;
    exports org.glavo.oruto.widgets.icon;
    exports org.glavo.oruto.widgets.collection;
    exports org.glavo.oruto.widgets.editor;
}
