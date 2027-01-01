/// Native terminal input and output for text user interfaces.
module org.glavo.oruto.tui.nativeio {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.tui;

    provides org.glavo.oruto.tui.spi.TerminalTransportProvider
            with org.glavo.oruto.tui.nativeio.NativeTerminalTransportProvider;

    exports org.glavo.oruto.tui.nativeio;
}
