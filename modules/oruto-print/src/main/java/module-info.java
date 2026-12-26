/// Pure-Java vector PDF 1.7 export backend over immutable Oruto scenes.
module org.glavo.oruto.print {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.font;
    requires transitive org.glavo.oruto.scene;

    exports org.glavo.oruto.print;
}
