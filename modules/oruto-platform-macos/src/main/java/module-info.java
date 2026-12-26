/// AppKit desktop platform.
module cloud.oruto.platform.macos {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    exports cloud.oruto.platform.macos;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.macos.MacosPlatformHostProvider;
}
