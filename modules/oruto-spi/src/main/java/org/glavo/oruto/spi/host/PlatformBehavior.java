package org.glavo.oruto.spi.host;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Theme-independent immutable snapshot of OS or browser-client interaction conventions.
@NotNullByDefault
public record PlatformBehavior(
        PlatformFamily family,
        boolean useMetaAsPrimaryModifier,
        boolean useMacShortcutSymbols,
        boolean macOSKeymap,
        DialogButtonLayout dialogButtonLayout,
        boolean windowControlsOnRight,
        boolean quitOnLastWindowClosed,
        ContextMenuTrigger contextMenuTrigger,
        boolean primarySelectionEnabled,
        ItemActivationPolicy itemActivationPolicy,
        WordBoundaryStyle wordBoundaryStyle,
        FocusRingPolicy focusRingPolicy
) {
    /// Microsoft Windows conventions.
    public static final PlatformBehavior WINDOWS = new PlatformBehavior(
            PlatformFamily.WINDOWS, false, false, false,
            DialogButtonLayout.WINDOWS_CONFIRM_FIRST, true, true,
            ContextMenuTrigger.ON_RELEASE, false,
            ItemActivationPolicy.DOUBLE_CLICK, WordBoundaryStyle.NEXT_WORD_START,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Apple macOS conventions.
    public static final PlatformBehavior MACOS = new PlatformBehavior(
            PlatformFamily.MACOS, true, true, true,
            DialogButtonLayout.MACOS_CONFIRM_TRAILING, false, false,
            ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK, false,
            ItemActivationPolicy.DOUBLE_CLICK, WordBoundaryStyle.WORD_END,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Linux/BSD GNOME conventions.
    public static final PlatformBehavior LINUX_GNOME = new PlatformBehavior(
            PlatformFamily.LINUX_GNOME, false, false, false,
            DialogButtonLayout.GNOME_CONFIRM_TRAILING, true, true,
            ContextMenuTrigger.ON_PRESS, true,
            ItemActivationPolicy.DOUBLE_CLICK, WordBoundaryStyle.WORD_END,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Linux/BSD KDE Plasma conventions.
    public static final PlatformBehavior LINUX_KDE = new PlatformBehavior(
            PlatformFamily.LINUX_KDE, false, false, false,
            DialogButtonLayout.WINDOWS_CONFIRM_FIRST, true, true,
            ContextMenuTrigger.ON_PRESS, true,
            ItemActivationPolicy.SINGLE_CLICK, WordBoundaryStyle.WORD_END,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Android conventions.
    public static final PlatformBehavior ANDROID = new PlatformBehavior(
            PlatformFamily.ANDROID, false, false, false,
            DialogButtonLayout.GNOME_CONFIRM_TRAILING, true, true,
            ContextMenuTrigger.ON_PRESS, false,
            ItemActivationPolicy.SINGLE_CLICK, WordBoundaryStyle.WORD_END,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Default browser conventions when client OS metadata is absent.
    public static final PlatformBehavior WEB = new PlatformBehavior(
            PlatformFamily.WEB, false, false, false,
            DialogButtonLayout.WINDOWS_CONFIRM_FIRST, true, true,
            ContextMenuTrigger.ON_RELEASE, false,
            ItemActivationPolicy.DOUBLE_CLICK, WordBoundaryStyle.NEXT_WORD_START,
            FocusRingPolicy.NON_POINTER_ONLY);

    /// Validates required enum fields.
    public PlatformBehavior {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(dialogButtonLayout, "dialogButtonLayout");
        Objects.requireNonNull(contextMenuTrigger, "contextMenuTrigger");
        Objects.requireNonNull(itemActivationPolicy, "itemActivationPolicy");
        Objects.requireNonNull(wordBoundaryStyle, "wordBoundaryStyle");
        Objects.requireNonNull(focusRingPolicy, "focusRingPolicy");
    }

    /// Returns the process default derived from {@code os.name} and Linux {@code XDG_CURRENT_DESKTOP}.
    public static PlatformBehavior current() {
        return fromHostEnvironment(System.getProperty("os.name", ""), System.getenv("XDG_CURRENT_DESKTOP"));
    }

    /// Maps an OS name and optional desktop hint into a built-in {@link PlatformBehavior} preset.
    public static PlatformBehavior fromHostEnvironment(@Nullable String osName, @Nullable String desktopEnv) {
        String lowerOs = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (lowerOs.contains("mac") || lowerOs.contains("darwin") || lowerOs.contains("ios")) {
            return MACOS;
        }
        if (lowerOs.contains("win")) {
            return WINDOWS;
        }
        if (lowerOs.contains("android")) {
            return ANDROID;
        }
        String lowerDesktop = desktopEnv == null ? "" : desktopEnv.toLowerCase(Locale.ROOT);
        if (lowerDesktop.contains("kde") || lowerDesktop.contains("plasma")) {
            return LINUX_KDE;
        }
        return LINUX_GNOME;
    }

    /// Maps a normalized browser client OS token (`"macos"`, `"windows"`, `"android"`, `"ios"`, `"linux"`)
    /// into a {@link PlatformBehavior} preset, defaulting to {@link #WEB}.
    public static PlatformBehavior forClientPlatform(@Nullable String clientTag) {
        if (clientTag == null || clientTag.isBlank()) return WEB;
        String lower = clientTag.toLowerCase(Locale.ROOT);
        if (lower.contains("mac") || lower.contains("darwin") || lower.contains("ios")
                || lower.contains("iphone") || lower.contains("ipad")) {
            return MACOS;
        }
        if (lower.contains("win")) return WINDOWS;
        if (lower.contains("android")) return ANDROID;
        if (lower.contains("kde") || lower.contains("plasma")) return LINUX_KDE;
        if (lower.contains("linux") || lower.contains("gnome") || lower.contains("bsd")
                || lower.contains("x11") || lower.contains("wayland")) {
            return LINUX_GNOME;
        }
        return WEB;
    }

    /// Returns a copy with the supplied dialog button layout.
    public PlatformBehavior withDialogButtonLayout(DialogButtonLayout value) {
        return dialogButtonLayout == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        value, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied window-control placement.
    public PlatformBehavior withWindowControlsOnRight(boolean value) {
        return windowControlsOnRight == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, value, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied last-window exit policy.
    public PlatformBehavior withQuitOnLastWindowClosed(boolean value) {
        return quitOnLastWindowClosed == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, value, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied context-menu trigger rule.
    public PlatformBehavior withContextMenuTrigger(ContextMenuTrigger value) {
        return contextMenuTrigger == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, value,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied Linux primary-selection toggle.
    public PlatformBehavior withPrimarySelectionEnabled(boolean value) {
        return primarySelectionEnabled == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        value, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied item activation policy.
    public PlatformBehavior withItemActivationPolicy(ItemActivationPolicy value) {
        return itemActivationPolicy == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, value, wordBoundaryStyle, focusRingPolicy);
    }

    /// Returns a copy with the supplied word boundary style.
    public PlatformBehavior withWordBoundaryStyle(WordBoundaryStyle value) {
        return wordBoundaryStyle == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, value, focusRingPolicy);
    }

    /// Returns a copy with the supplied focus ring visibility policy.
    public PlatformBehavior withFocusRingPolicy(FocusRingPolicy value) {
        return focusRingPolicy == value ? this
                : new PlatformBehavior(family, useMetaAsPrimaryModifier, useMacShortcutSymbols, macOSKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, value);
    }

    /// Returns a copy with the supplied shortcut modifier and symbol settings.
    public PlatformBehavior withShortcutConventions(boolean useMeta, boolean useMacSymbols, boolean macKeymap) {
        return useMetaAsPrimaryModifier == useMeta && useMacShortcutSymbols == useMacSymbols
                && macOSKeymap == macKeymap ? this
                : new PlatformBehavior(family, useMeta, useMacSymbols, macKeymap,
                        dialogButtonLayout, windowControlsOnRight, quitOnLastWindowClosed, contextMenuTrigger,
                        primarySelectionEnabled, itemActivationPolicy, wordBoundaryStyle, focusRingPolicy);
    }
}
