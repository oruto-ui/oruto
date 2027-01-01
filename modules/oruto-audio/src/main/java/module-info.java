/// Pure-Java low-latency audio output contracts, lock-free ring buffer, WAV decoder, and mixer.
module org.glavo.oruto.audio {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.audio;
    exports org.glavo.oruto.audio.spi;

    uses org.glavo.oruto.audio.spi.AudioBackendProvider;

    provides org.glavo.oruto.audio.spi.AudioBackendProvider
            with org.glavo.oruto.audio.spi.NullAudioBackendProvider;
}
