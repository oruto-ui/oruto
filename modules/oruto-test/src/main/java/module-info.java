/// Headless test drivers with a virtual clock and software rendering.
module org.glavo.oruto.test {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.render.cpu;
    requires transitive org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;

    exports org.glavo.oruto.test;
}
