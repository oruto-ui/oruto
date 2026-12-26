/// Single-threaded canvas presentation driven by an external browser event loop.
module org.glavo.oruto.platform.wasm {
    requires static org.jetbrains.annotations;
    requires static org.graalvm.webimage.api;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.platform.wasm;
}
