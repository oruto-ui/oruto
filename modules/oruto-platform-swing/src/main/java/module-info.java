/// Optional embedding adapter for applications that own the Swing event dispatch thread.
module org.glavo.oruto.platform.swing {
    requires static org.jetbrains.annotations;
    requires transitive java.desktop;
    requires transitive org.glavo.oruto.app;

    exports org.glavo.oruto.platform.swing;
}
