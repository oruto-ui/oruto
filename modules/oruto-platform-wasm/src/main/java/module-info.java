/// Single-threaded canvas presentation driven by an external browser event loop.
module org.glavo.oruto.platform.wasm {
    requires static org.jetbrains.annotations;
    requires static org.graalvm.webimage.api;
    requires transitive org.glavo.oruto.spi;
    requires transitive org.glavo.oruto.audio;
    requires org.glavo.oruto.gpu.web;

    exports org.glavo.oruto.platform.wasm;

    provides org.glavo.oruto.audio.spi.AudioBackendProvider
            with org.glavo.oruto.platform.wasm.WebAudioBackendProvider;
}
