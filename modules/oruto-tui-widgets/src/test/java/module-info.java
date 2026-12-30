/// Tests for terminal widget skins, themes, and the interactive showcase.
open module org.glavo.oruto.tui.widgets.tests {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.tui.widgets;
    requires org.glavo.oruto.charts;
    requires org.junit.jupiter.api;

    provides org.glavo.oruto.tui.spi.TerminalTransportProvider with
            org.glavo.oruto.tui.widgets.tests.TUI41ATest.MemoryProvider;
}
