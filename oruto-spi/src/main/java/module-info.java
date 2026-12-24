module cloud.oruto.spi {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;

    exports cloud.oruto.spi;
    exports cloud.oruto.spi.a11y;
    exports cloud.oruto.spi.capture;
    exports cloud.oruto.spi.tray;
    exports cloud.oruto.spi.shortcut;
    exports cloud.oruto.spi.clipboard;
    exports cloud.oruto.spi.dialog;
    exports cloud.oruto.spi.ime;
    exports cloud.oruto.spi.font;
    exports cloud.oruto.spi.gpu;
    exports cloud.oruto.spi.controller;
    exports cloud.oruto.spi.host;
    exports cloud.oruto.spi.output;
    exports cloud.oruto.spi.surface;
    exports cloud.oruto.spi.resource;
    exports cloud.oruto.spi.session;

    exports cloud.oruto.spi.nativeview;

    exports cloud.oruto.spi.external;
}
