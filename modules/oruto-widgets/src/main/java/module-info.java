/// Lookless core desktop controls built on core runtime and theme tokens.
module org.glavo.oruto.widgets {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.theme;

    exports org.glavo.oruto.widgets;
    exports org.glavo.oruto.widgets.icon;

    provides org.glavo.oruto.theme.DefaultSkinProvider
            with org.glavo.oruto.widgets.DefaultWidgetSkinsProvider;
}
