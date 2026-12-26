/// Native XDG desktop services.
module cloud.oruto.platform.xdg {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    requires cloud.oruto.image;
    exports cloud.oruto.platform.xdg;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.xdg.XdgPlatformHostProvider;
}
