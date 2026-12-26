/// Structured UI shaders, offline bundles and portable target code.
module org.glavo.oruto.shader {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;

    exports org.glavo.oruto.shader.ir;
    exports org.glavo.oruto.shader.emit;
    exports org.glavo.oruto.shader.bundle;
    exports org.glavo.oruto.shader.ui;
}
