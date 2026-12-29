/// Portable terminal emulator and nested TUI tests.
open module org.glavo.oruto.terminal.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.terminal;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.test;
    requires org.glavo.oruto.tui.widgets;
}
