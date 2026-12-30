/// Microsoft Fluent 2 theme tokens, elevation borders, reactive Acrylic/Mica surfaces,
/// lookless control skins, and WinUI 3 declarative components for Oruto Widgets.
@SuppressWarnings("module")
module org.glavo.oruto.theme.fluent2 {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.widgets;
    exports org.glavo.oruto.theme.fluent2;
    exports org.glavo.oruto.theme.fluent2.component;
}
