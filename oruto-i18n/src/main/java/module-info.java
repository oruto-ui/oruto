/// Static localization bundles and their build-time compiler.
module cloud.oruto.i18n {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.base;
    exports cloud.oruto.i18n;
    exports cloud.oruto.i18n.compiler;
}
