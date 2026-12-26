package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Prompt family, independent of confirm policy.
@NotNullByDefault
@SuppressWarnings("exports")
public enum ControllerGlyphStyle {
    /// Xbox ABXY and LB/RB.
    XBOX,
    /// PlayStation symbols and L1/R1.
    PLAYSTATION,
    /// Nintendo ABXY and L/R.
    NINTENDO,
    /// Deck ABXY and L1/R1.
    STEAM_DECK,
    /// Neutral positional labels.
    GENERIC;

    /// Prefers the Deck environment and recognizes common device names.
    public static ControllerGlyphStyle infer(int vendorId, int productId, String name, boolean steamDeckEnv) {
        if (steamDeckEnv || vendorId == 0x28de) return STEAM_DECK;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (vendorId == 0x054c || n.contains("dualsense") || n.contains("dualshock")
                || n.contains("playstation") || n.contains("ps4") || n.contains("ps5")) return PLAYSTATION;
        if (vendorId == 0x057e || n.contains("switch") || n.contains("joy-con") || n.contains("nintendo")) return NINTENDO;
        if (vendorId == 0x045e || n.contains("xbox") || n.contains("xinput")) return XBOX;
        return GENERIC;
    }
}
