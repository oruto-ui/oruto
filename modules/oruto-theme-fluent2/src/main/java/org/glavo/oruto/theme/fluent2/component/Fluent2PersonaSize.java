package org.glavo.oruto.theme.fluent2.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Standard Fluent 2 avatar diameter tiers for {@link Fluent2Persona}.
@NotNullByDefault
public enum Fluent2PersonaSize {
    /// 24dp compact chip/table persona.
    SIZE_24(24f, 8f),
    /// 32dp compact row persona.
    SIZE_32(32f, 10f),
    /// 40dp standard contact row persona.
    SIZE_40(40f, 12f),
    /// 48dp detailed card persona.
    SIZE_48(48f, 12f),
    /// 56dp profile summary persona.
    SIZE_56(56f, 14f),
    /// 72dp hero profile header persona.
    SIZE_72(72f, 16f);

    /// Avatar diameter in logical dp.
    private final float avatarDp;
    /// Horizontal gap between avatar and text stack in logical dp.
    private final float gapDp;

    /// Initializes a persona size preset.
    Fluent2PersonaSize(float avatarDp, float gapDp) {
        this.avatarDp = avatarDp;
        this.gapDp = gapDp;
    }

    /// Returns the avatar edge length in logical dp.
    public float avatarDp() {
        return avatarDp;
    }

    /// Returns the spacing between the avatar and text stack in logical dp.
    public float gapDp() {
        return gapDp;
    }
}
