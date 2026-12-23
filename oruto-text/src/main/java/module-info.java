/// Unicode analysis, OpenType shaping and paragraph geometry.
module cloud.oruto.text {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.font;

    exports cloud.oruto.text;
    exports cloud.oruto.text.unicode;
}
