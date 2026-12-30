package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable three-state modifier matcher supporting platform-adaptive primary modifiers.
@NotNullByDefault
public record ModifierSpec(
        ModifierMatch shift,
        ModifierMatch ctrl,
        ModifierMatch alt,
        ModifierMatch meta,
        boolean usePrimaryModifier
) {
    /// Matches events with no modifiers pressed.
    public static final ModifierSpec NONE =
            new ModifierSpec(ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.UP, false);
    /// Matches events with only the host primary modifier pressed.
    public static final ModifierSpec PRIMARY =
            new ModifierSpec(ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.UP, true);
    /// Matches events with the host primary modifier and Shift pressed.
    public static final ModifierSpec PRIMARY_SHIFT =
            new ModifierSpec(ModifierMatch.DOWN, ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.UP, true);
    /// Matches events with the host primary modifier and Alt pressed.
    public static final ModifierSpec PRIMARY_ALT =
            new ModifierSpec(ModifierMatch.UP, ModifierMatch.UP, ModifierMatch.DOWN, ModifierMatch.UP, true);
    /// Matches any combination of modifiers.
    public static final ModifierSpec ANY =
            new ModifierSpec(ModifierMatch.ANY, ModifierMatch.ANY, ModifierMatch.ANY, ModifierMatch.ANY, false);

    /// Validates all modifier match states.
    public ModifierSpec {
        Objects.requireNonNull(shift, "shift");
        Objects.requireNonNull(ctrl, "ctrl");
        Objects.requireNonNull(alt, "alt");
        Objects.requireNonNull(meta, "meta");
    }

    /// Converts an exact modifier bitmask into a {@link ModifierSpec} mapping set bits to {@link ModifierMatch#DOWN}
    /// and unset bits to {@link ModifierMatch#UP}.
    public static ModifierSpec exact(int modifiersMask, boolean usePrimaryModifier) {
        return new ModifierSpec(
                (modifiersMask & KeyEvent.SHIFT) != 0 ? ModifierMatch.DOWN : ModifierMatch.UP,
                (modifiersMask & KeyEvent.CTRL) != 0 ? ModifierMatch.DOWN : ModifierMatch.UP,
                (modifiersMask & KeyEvent.ALT) != 0 ? ModifierMatch.DOWN : ModifierMatch.UP,
                (modifiersMask & KeyEvent.META) != 0 ? ModifierMatch.DOWN : ModifierMatch.UP,
                usePrimaryModifier
        );
    }

    /// Returns a copy overriding the Shift requirement.
    public ModifierSpec withShift(ModifierMatch match) {
        return new ModifierSpec(match, ctrl, alt, meta, usePrimaryModifier);
    }

    /// Returns a copy overriding the Ctrl requirement.
    public ModifierSpec withCtrl(ModifierMatch match) {
        return new ModifierSpec(shift, match, alt, meta, usePrimaryModifier);
    }

    /// Returns a copy overriding the Alt requirement.
    public ModifierSpec withAlt(ModifierMatch match) {
        return new ModifierSpec(shift, ctrl, match, meta, usePrimaryModifier);
    }

    /// Returns a copy overriding the Meta requirement.
    public ModifierSpec withMeta(ModifierMatch match) {
        return new ModifierSpec(shift, ctrl, alt, match, usePrimaryModifier);
    }

    /// Returns the bitmask of modifiers explicitly required to be {@link ModifierMatch#DOWN}.
    public int requiredMask(int primaryModifierMask) {
        int mask = 0;
        if (shift == ModifierMatch.DOWN) mask |= KeyEvent.SHIFT;
        if (ctrl == ModifierMatch.DOWN) mask |= KeyEvent.CTRL;
        if (alt == ModifierMatch.DOWN) mask |= KeyEvent.ALT;
        if (meta == ModifierMatch.DOWN) mask |= KeyEvent.META;
        if (usePrimaryModifier) mask |= primaryModifierMask;
        return mask;
    }

    /// Counts how many modifiers are constrained ({@link ModifierMatch#DOWN} or {@link ModifierMatch#UP}).
    /// Used to break ties in favor of more specific patterns inside the same input-map layer.
    public int specificity() {
        int count = 0;
        if (shift != ModifierMatch.ANY) count++;
        if (ctrl != ModifierMatch.ANY) count++;
        if (alt != ModifierMatch.ANY) count++;
        if (meta != ModifierMatch.ANY) count++;
        return count;
    }

    /// Matches {@code eventModifiersMask} against this spec using {@code primaryModifierMask}.
    public boolean matches(int eventModifiersMask, int primaryModifierMask) {
        ModifierMatch effectiveCtrl = (usePrimaryModifier && (primaryModifierMask & KeyEvent.CTRL) != 0)
                ? ModifierMatch.DOWN : ctrl;
        ModifierMatch effectiveAlt = (usePrimaryModifier && (primaryModifierMask & KeyEvent.ALT) != 0)
                ? ModifierMatch.DOWN : alt;
        ModifierMatch effectiveShift = (usePrimaryModifier && (primaryModifierMask & KeyEvent.SHIFT) != 0)
                ? ModifierMatch.DOWN : shift;
        ModifierMatch effectiveMeta = (usePrimaryModifier && (primaryModifierMask & KeyEvent.META) != 0)
                ? ModifierMatch.DOWN : meta;
        return effectiveShift.matches((eventModifiersMask & KeyEvent.SHIFT) != 0)
                && effectiveCtrl.matches((eventModifiersMask & KeyEvent.CTRL) != 0)
                && effectiveAlt.matches((eventModifiersMask & KeyEvent.ALT) != 0)
                && effectiveMeta.matches((eventModifiersMask & KeyEvent.META) != 0);
    }
}
