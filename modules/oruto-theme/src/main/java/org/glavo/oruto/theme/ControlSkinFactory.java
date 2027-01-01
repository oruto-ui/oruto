package org.glavo.oruto.theme;

import java.util.function.Supplier;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.jetbrains.annotations.NotNullByDefault;

/// Functional factory producing a fresh {@link ControlSkin} instance for a concrete control type.
/// Extends {@link Supplier} so instances pass directly into {@link SkinRegistry#with}.
@NotNullByDefault
@FunctionalInterface
public interface ControlSkinFactory<C extends Control<?, ?>> extends Supplier<ControlSkin<C>> {
    /// Creates a new skin instance for a control matching the registered type.
    ControlSkin<C> create();

    /// Delegates {@link Supplier#get()} to {@link #create()}.
    @Override
    default ControlSkin<C> get() {
        return create();
    }
}
