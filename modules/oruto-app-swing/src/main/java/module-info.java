/// Application-level Swing embedding facade over {@code oruto-app} and {@code oruto-platform-swing}.
module org.glavo.oruto.app.swing {
    requires static org.jetbrains.annotations;
    requires transitive java.desktop;
    requires transitive org.glavo.oruto.app;
    requires transitive org.glavo.oruto.platform.swing;

    exports org.glavo.oruto.app.swing;
}
