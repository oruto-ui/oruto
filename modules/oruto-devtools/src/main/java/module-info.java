/// Optional live inspection and application remount support.
module org.glavo.oruto.devtools {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires org.glavo.oruto.widgets;

    exports org.glavo.oruto.devtools;
    exports org.glavo.oruto.devtools.ui;
    exports org.glavo.oruto.devtools.reload;
}
