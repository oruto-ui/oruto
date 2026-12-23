module cloud.oruto.spi {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;

    exports cloud.oruto.spi;
    exports cloud.oruto.spi.font;
    exports cloud.oruto.spi.gpu;
    exports cloud.oruto.spi.host;
    exports cloud.oruto.spi.surface;
    exports cloud.oruto.spi.resource;
    exports cloud.oruto.spi.session;
}
