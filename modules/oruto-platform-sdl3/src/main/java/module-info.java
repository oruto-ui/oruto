/// Cross-platform SDL3 software windowing and desktop services.
module org.glavo.oruto.platform.sdl3 {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.spi;
    exports org.glavo.oruto.platform.sdl3;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.sdl3.Sdl3PlatformHostProvider;
}
