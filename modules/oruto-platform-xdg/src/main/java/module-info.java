/// Native XDG desktop services.
module org.glavo.oruto.platform.xdg {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.nativeinput;
    requires transitive org.glavo.oruto.spi;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;
    exports org.glavo.oruto.platform.xdg;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.xdg.XDGPlatformHostProvider;
}
