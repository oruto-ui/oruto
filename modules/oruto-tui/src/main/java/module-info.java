module org.glavo.oruto.tui {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.font;
    requires transitive org.glavo.oruto.text;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.widgets;

    uses org.glavo.oruto.tui.spi.TerminalTransportProvider;

    provides org.glavo.oruto.spi.host.PlatformHostProvider
            with org.glavo.oruto.tui.TuiPlatformHostProvider;

    exports org.glavo.oruto.tui;
    exports org.glavo.oruto.tui.spi;
    exports org.glavo.oruto.tui.theme;
    exports org.glavo.oruto.tui.demo;
}
