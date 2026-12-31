/// Terminal widget skins and themes bridging oruto-tui and oruto-widgets.
module org.glavo.oruto.tui.widgets {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.tui;
    requires transitive org.glavo.oruto.widgets;

    exports org.glavo.oruto.tui.theme;
}
