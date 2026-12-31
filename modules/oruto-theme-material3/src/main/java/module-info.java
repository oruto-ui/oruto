/// Material Design 3 dynamic color engine, tokens, skins, and components for Oruto Widgets.
@SuppressWarnings("module")
module org.glavo.oruto.theme.material3 {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.widgets;
    requires transitive org.glavo.oruto.image;
    exports org.glavo.oruto.theme.material3;
    exports org.glavo.oruto.theme.material3.color;
    exports org.glavo.oruto.theme.material3.component;
}
