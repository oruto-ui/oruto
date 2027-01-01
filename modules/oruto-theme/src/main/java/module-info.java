/// Design-system-neutral theme tokens, skin registry, platform etiquette, and adaptive policies.
module org.glavo.oruto.theme {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;

    exports org.glavo.oruto.theme;

    uses org.glavo.oruto.theme.DefaultSkinProvider;
}
