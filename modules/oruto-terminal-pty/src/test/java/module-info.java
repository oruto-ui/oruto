/// Real pseudo terminal integration tests.
open module org.glavo.oruto.terminal.pty.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.terminal.pty;
    uses org.glavo.oruto.terminal.spi.TerminalPTYProvider;
}
