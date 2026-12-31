/// Browser-owned application lifecycle for GraalVM Web Image.
module org.glavo.oruto.app.wasm {
    requires static org.jetbrains.annotations;
    requires static org.graalvm.webimage.api;
    requires transitive org.glavo.oruto.app;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires transitive org.glavo.oruto.platform.wasm;

    exports org.glavo.oruto.app.wasm;
}
