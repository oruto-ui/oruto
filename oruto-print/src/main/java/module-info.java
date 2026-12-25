/// Pure-Java vector PDF 1.7 export backend over immutable Oruto scenes.
module cloud.oruto.print {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.font;
    requires transitive cloud.oruto.scene;

    exports cloud.oruto.print;
}
