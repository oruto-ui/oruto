/// Text user interfaces for terminal hosts.
module org.glavo.oruto.tui {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.font;
    requires org.glavo.oruto.text;
    requires transitive org.glavo.oruto.scene;
    requires transitive org.glavo.oruto.core;

    uses org.glavo.oruto.tui.spi.TerminalTransportProvider;

    provides org.glavo.oruto.spi.host.PlatformHostProvider
            with org.glavo.oruto.tui.TUIPlatformHostProvider;

    exports org.glavo.oruto.tui;
    exports org.glavo.oruto.tui.spi;
}
