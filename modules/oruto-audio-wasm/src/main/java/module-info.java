/// Optional browser Web Audio API backend for GraalVM Web Image / Wasm builds.
module org.glavo.oruto.audio.wasm {
    requires static org.jetbrains.annotations;
    requires static org.graalvm.webimage.api;
    requires transitive org.glavo.oruto.audio;

    exports org.glavo.oruto.audio.wasm;

    provides org.glavo.oruto.audio.spi.AudioBackendProvider
            with org.glavo.oruto.audio.wasm.WebAudioBackendProvider;
}
