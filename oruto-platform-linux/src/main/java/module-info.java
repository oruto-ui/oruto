/// Native Linux desktop services.
module cloud.oruto.platform.linux {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    exports cloud.oruto.platform.linux;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.linux.LinuxPlatformHostProvider;
}
