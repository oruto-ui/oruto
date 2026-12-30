/// Portable terminal emulator, transport contracts and lookless view.
module org.glavo.oruto.terminal {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    exports org.glavo.oruto.terminal;
    exports org.glavo.oruto.terminal.spi;
    uses org.glavo.oruto.terminal.spi.TerminalPTYProvider;
}
