/// Pure-Java, zero-dependency SVG parser and vector renderer built on `oruto-scene`.
module org.glavo.oruto.svg {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.scene;

    exports org.glavo.oruto.svg;
}
