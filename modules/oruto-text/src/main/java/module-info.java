/// Unicode analysis, OpenType shaping and paragraph geometry.
module org.glavo.oruto.text {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.font;

    exports org.glavo.oruto.text;
    exports org.glavo.oruto.text.unicode;
}
