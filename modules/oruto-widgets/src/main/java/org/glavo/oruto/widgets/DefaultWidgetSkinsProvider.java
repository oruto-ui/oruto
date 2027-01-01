package org.glavo.oruto.widgets;

import org.glavo.oruto.theme.DefaultSkinProvider;
import org.glavo.oruto.theme.SkinRegistry;
import org.jetbrains.annotations.NotNullByDefault;

/// {@link ServiceLoader} provider registering {@link DefaultWidgetSkins} onto neutral theme presets.
@NotNullByDefault
public final class DefaultWidgetSkinsProvider implements DefaultSkinProvider {
    /// Creates a provider instance for {@link java.util.ServiceLoader}.
    public DefaultWidgetSkinsProvider() {}

    @Override
    public SkinRegistry skins() {
        return DefaultWidgetSkins.skins();
    }
}
