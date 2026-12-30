/// Optional theme-aware on-screen keyboard and pluggable pure-Java input method bar.
module org.glavo.oruto.widgets.osk {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.theme;
    requires transitive org.glavo.oruto.widgets;
    exports org.glavo.oruto.widgets.osk;
}
