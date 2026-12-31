/// Interactive runnable showcase demonstrating Oruto's terminal UI backend.
module org.glavo.oruto.example.tui {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.tui.widgets;

    exports org.glavo.oruto.example.tui;
}
