/// Win32 platform services backed exclusively by system libraries.
@SuppressWarnings("module")
module cloud.oruto.platform.win32 {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.platform.win32;
}
