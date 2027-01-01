/// Win32 platform services backed exclusively by system libraries.
@SuppressWarnings("module")
module org.glavo.oruto.platform.win32 {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.nativeinput;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.spi;
    requires org.glavo.oruto.font;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;

    exports org.glavo.oruto.platform.win32;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.win32.Win32PlatformHostProvider;
}
