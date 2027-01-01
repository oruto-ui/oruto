/// Pure-Java, Linker-free FFmpeg/FFprobe CLI backend implementing {@link org.glavo.oruto.media.spi.MediaToolProvider}.
module org.glavo.oruto.media.ffmpeg {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.media;

    exports org.glavo.oruto.media.ffmpeg;

    provides org.glavo.oruto.media.spi.MediaToolProvider
            with org.glavo.oruto.media.ffmpeg.FFmpegMediaToolProvider;
}
