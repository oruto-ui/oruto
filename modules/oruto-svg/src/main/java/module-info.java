/// Pure-Java, zero-dependency SVG parser and vector renderer built on `oruto-scene`.
module cloud.oruto.svg {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.scene;

    exports cloud.oruto.svg;
}
