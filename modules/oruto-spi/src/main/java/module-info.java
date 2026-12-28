@SuppressWarnings("module")
module org.glavo.oruto.spi {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;

    exports org.glavo.oruto.spi;
    exports org.glavo.oruto.spi.a11y;
    exports org.glavo.oruto.spi.capture;
    exports org.glavo.oruto.spi.tray;
    exports org.glavo.oruto.spi.shortcut;
    exports org.glavo.oruto.spi.clipboard;
    exports org.glavo.oruto.spi.dialog;
    exports org.glavo.oruto.spi.ime;
    exports org.glavo.oruto.spi.font;
    exports org.glavo.oruto.spi.gpu;
    exports org.glavo.oruto.spi.controller;
    exports org.glavo.oruto.spi.host;
    exports org.glavo.oruto.spi.internal to
            org.glavo.oruto.core,
            org.glavo.oruto.platform.xdg,
            org.glavo.oruto.platform.kms,
            org.glavo.oruto.platform.win32,
            org.glavo.oruto.platform.android,
            org.glavo.oruto.platform.swing,
            org.glavo.oruto.platform.web,
            org.glavo.oruto.tui;
    exports org.glavo.oruto.spi.output;
    exports org.glavo.oruto.spi.surface;
    exports org.glavo.oruto.spi.resource;
    exports org.glavo.oruto.spi.session;

    exports org.glavo.oruto.spi.nativeview;

    exports org.glavo.oruto.spi.external;
}
