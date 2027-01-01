/// Optional operating-system native FFM audio output backends.
module org.glavo.oruto.audio.system {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.audio;

    exports org.glavo.oruto.audio.system;

    provides org.glavo.oruto.audio.spi.AudioBackendProvider
            with org.glavo.oruto.audio.system.SystemAudioBackendProvider;
}
