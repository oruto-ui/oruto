/// AppKit desktop platform.
module org.glavo.oruto.platform.macos {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.macos.objc;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.nativeinput;
    requires transitive org.glavo.oruto.spi;
    exports org.glavo.oruto.platform.macos;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.macos.MacOSPlatformHostProvider;
}
