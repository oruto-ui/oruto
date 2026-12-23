/// Headless test drivers with a virtual clock and software rendering.
module cloud.oruto.test {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.render.cpu;
    requires transitive cloud.oruto.image;

    exports cloud.oruto.test;
}
