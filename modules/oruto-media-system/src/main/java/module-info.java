/// Desktop playback using operating system media frameworks.
module org.glavo.oruto.media.system {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.macos.objc;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.media;

    exports org.glavo.oruto.media.system;

    provides org.glavo.oruto.media.spi.MediaBackendProvider
            with org.glavo.oruto.media.system.SystemMediaBackendProvider;
}
