module cloud.oruto.tui {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.spi;
    requires transitive cloud.oruto.font;
    requires transitive cloud.oruto.text;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.widgets;

    uses cloud.oruto.tui.spi.TerminalTransportProvider;

    provides cloud.oruto.spi.host.PlatformHostProvider
            with cloud.oruto.tui.TuiPlatformHostProvider;

    exports cloud.oruto.tui;
    exports cloud.oruto.tui.spi;
    exports cloud.oruto.tui.theme;
    exports cloud.oruto.tui.demo;
}
