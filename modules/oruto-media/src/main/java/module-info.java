/// Media playback, video presentation and pluggable decoders.
module org.glavo.oruto.media {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.media;
    exports org.glavo.oruto.media.spi;

    uses org.glavo.oruto.media.spi.MediaBackendProvider;

    provides org.glavo.oruto.media.spi.MediaBackendProvider with org.glavo.oruto.media.WebVideoMediaBackendProvider;
}
