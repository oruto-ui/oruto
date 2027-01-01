/// Desktop playback using an externally installed libmpv.
module org.glavo.oruto.media.mpv {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.media;

    exports org.glavo.oruto.media.mpv;

    provides org.glavo.oruto.media.spi.MediaBackendProvider
            with org.glavo.oruto.media.mpv.MPVMediaBackendProvider;
}
