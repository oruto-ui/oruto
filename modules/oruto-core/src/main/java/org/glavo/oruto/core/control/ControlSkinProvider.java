package org.glavo.oruto.core.control;

import org.glavo.oruto.core.environment.EnvironmentKey;
import org.jetbrains.annotations.NotNullByDefault;

/// Environment-scoped skin factory allowing themes to replace default skins on any {@link Control}
/// without coupling core or feature modules to a specific widget/theme library.
@NotNullByDefault
public interface ControlSkinProvider {
    /// Environment binding delivering the active skin provider to descendant controls.
    EnvironmentKey<ControlSkinProvider> KEY = EnvironmentKey.of(() -> ControlSkinProvider.EMPTY);

    /// Default no-op provider retaining each control's built-in fallback skin.
    ControlSkinProvider EMPTY = new ControlSkinProvider() {
        /// Retains the built-in presentation.
        @Override
        public <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback) {
            return fallback;
        }
    };

    /// Resolves the skin for {@code control}, or returns {@code fallback} when no override is registered.
    <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback);

    /// Returns a stable identity token representing the current skin set.
    /// Returning a different reference invalidates cached skins on mounted controls.
    default Object skinRevision() {
        return this;
    }
}
