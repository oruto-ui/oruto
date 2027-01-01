/// Font loading, shaping and glyph outline resolution.
module org.glavo.oruto.font {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;

    exports org.glavo.oruto.font;
    exports org.glavo.oruto.font.color;
    exports org.glavo.oruto.font.table;
}
