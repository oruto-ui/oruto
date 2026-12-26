module cloud.oruto.tui.nativeio {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.tui;

    provides cloud.oruto.tui.spi.TerminalTransportProvider
            with cloud.oruto.tui.nativeio.NativeTerminalTransportProvider;

    exports cloud.oruto.tui.nativeio;
}
