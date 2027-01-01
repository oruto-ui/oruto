/// Native pseudo terminals for local interactive processes.
module org.glavo.oruto.terminal.pty {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.terminal;

    exports org.glavo.oruto.terminal.pty;

    provides org.glavo.oruto.terminal.spi.TerminalPTYProvider
            with org.glavo.oruto.terminal.pty.NativeTerminalPTYProvider;
}
