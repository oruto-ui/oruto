/// Optional pure-Java theme-aware file chooser widget and fallback FileDialogCapability host.
module org.glavo.oruto.widgets.filechooser {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires org.glavo.oruto.theme;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.collection;

    exports org.glavo.oruto.widgets.filechooser;
}
