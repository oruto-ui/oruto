/// Media playback, video presentation, offline processing pipelines, and pluggable providers.
module org.glavo.oruto.media {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.image;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.media;
    exports org.glavo.oruto.media.pipeline;
    exports org.glavo.oruto.media.spi;

    uses org.glavo.oruto.media.spi.MediaBackendProvider;
    uses org.glavo.oruto.media.spi.MediaToolProvider;

    provides org.glavo.oruto.media.spi.MediaBackendProvider with org.glavo.oruto.media.WebVideoMediaBackendProvider;
}
