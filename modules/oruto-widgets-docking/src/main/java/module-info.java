/// Cross-window dockable workspace layout, tear-off panels, and JSON state persistence for Oruto Widgets.
@SuppressWarnings("module")
module org.glavo.oruto.widgets.docking {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.widgets;
    exports org.glavo.oruto.widgets.docking;
}
