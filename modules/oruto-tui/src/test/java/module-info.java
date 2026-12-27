/// Virtual terminal and transport selection tests.
open module org.glavo.oruto.tui.tests {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.tui;
    requires org.glavo.oruto.charts;
    requires org.junit.jupiter.api;

    provides org.glavo.oruto.tui.spi.TerminalTransportProvider with
            org.glavo.oruto.tui.tests.Tui41ATest.MemoryProvider;
}
