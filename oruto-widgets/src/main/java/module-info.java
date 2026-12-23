/// Lookless desktop controls and typed theme tokens.
module cloud.oruto.widgets {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.core;

    exports cloud.oruto.widgets;
    exports cloud.oruto.widgets.theme;
    exports cloud.oruto.widgets.icon;
    exports cloud.oruto.widgets.collection;
    exports cloud.oruto.widgets.editor;
}
