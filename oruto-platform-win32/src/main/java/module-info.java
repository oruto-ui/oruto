/// Win32 platform services backed exclusively by system libraries.
@SuppressWarnings("module")
module cloud.oruto.platform.win32 {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.win32.abi;
    requires transitive cloud.oruto.spi;
    requires cloud.oruto.font;
    requires cloud.oruto.image;

    exports cloud.oruto.platform.win32;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.win32.Win32PlatformHostProvider;
}
