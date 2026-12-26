/// Structured UI shaders, offline bundles and portable target code.
module cloud.oruto.shader {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;

    exports cloud.oruto.shader.ir;
    exports cloud.oruto.shader.emit;
    exports cloud.oruto.shader.bundle;
    exports cloud.oruto.shader.ui;
}
