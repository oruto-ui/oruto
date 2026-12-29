/// Touch-first mobile showcase demonstrating safe insets, sliver feeds, gestures, IME, and diagnostics.
module org.glavo.oruto.example.android {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.example.common;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.editor;
    requires org.glavo.oruto.theme.material3;
    requires transitive org.glavo.oruto.platform.android;

    exports org.glavo.oruto.example.android;

    provides org.glavo.oruto.platform.android.AndroidAppEntryPoint
            with org.glavo.oruto.example.android.AndroidDemoEntryPoint;
}
