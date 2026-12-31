package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.host.ContextMenuTrigger;
import org.glavo.oruto.spi.host.DialogButtonLayout;
import org.glavo.oruto.spi.host.FocusRingPolicy;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformFamily;
import org.glavo.oruto.spi.host.WordBoundaryStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link PlatformBehavior} presets, host/client normalization, and immutable copy helpers.
@NotNullByDefault
final class PlatformBehaviorTest {
    /// Verifies exact defaults for all six built-in presets.
    @Test
    void builtInPresets() {
        var win = PlatformBehavior.WINDOWS;
        assertEquals(PlatformFamily.WINDOWS, win.family());
        assertFalse(win.useMetaAsPrimaryModifier());
        assertFalse(win.useMacShortcutSymbols());
        assertFalse(win.macOSKeymap());
        assertEquals(DialogButtonLayout.WINDOWS_CONFIRM_FIRST, win.dialogButtonLayout());
        assertTrue(win.windowControlsOnRight());
        assertTrue(win.quitOnLastWindowClosed());
        assertEquals(ContextMenuTrigger.ON_RELEASE, win.contextMenuTrigger());
        assertFalse(win.primarySelectionEnabled());
        assertEquals(ItemActivationPolicy.DOUBLE_CLICK, win.itemActivationPolicy());
        assertEquals(WordBoundaryStyle.NEXT_WORD_START, win.wordBoundaryStyle());
        assertEquals(FocusRingPolicy.NON_POINTER_ONLY, win.focusRingPolicy());

        var mac = PlatformBehavior.MACOS;
        assertEquals(PlatformFamily.MACOS, mac.family());
        assertTrue(mac.useMetaAsPrimaryModifier());
        assertTrue(mac.useMacShortcutSymbols());
        assertTrue(mac.macOSKeymap());
        assertEquals(DialogButtonLayout.MACOS_CONFIRM_TRAILING, mac.dialogButtonLayout());
        assertFalse(mac.windowControlsOnRight());
        assertFalse(mac.quitOnLastWindowClosed());
        assertEquals(ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK, mac.contextMenuTrigger());
        assertFalse(mac.primarySelectionEnabled());
        assertEquals(ItemActivationPolicy.DOUBLE_CLICK, mac.itemActivationPolicy());
        assertEquals(WordBoundaryStyle.WORD_END, mac.wordBoundaryStyle());

        var gnome = PlatformBehavior.LINUX_GNOME;
        assertEquals(PlatformFamily.LINUX_GNOME, gnome.family());
        assertEquals(DialogButtonLayout.GNOME_CONFIRM_TRAILING, gnome.dialogButtonLayout());
        assertEquals(ContextMenuTrigger.ON_PRESS, gnome.contextMenuTrigger());
        assertTrue(gnome.primarySelectionEnabled());
        assertEquals(ItemActivationPolicy.DOUBLE_CLICK, gnome.itemActivationPolicy());
        assertEquals(WordBoundaryStyle.WORD_END, gnome.wordBoundaryStyle());

        var kde = PlatformBehavior.LINUX_KDE;
        assertEquals(PlatformFamily.LINUX_KDE, kde.family());
        assertEquals(DialogButtonLayout.WINDOWS_CONFIRM_FIRST, kde.dialogButtonLayout());
        assertEquals(ContextMenuTrigger.ON_PRESS, kde.contextMenuTrigger());
        assertTrue(kde.primarySelectionEnabled());
        assertEquals(ItemActivationPolicy.SINGLE_CLICK, kde.itemActivationPolicy());
        assertEquals(WordBoundaryStyle.WORD_END, kde.wordBoundaryStyle());

        var android = PlatformBehavior.ANDROID;
        assertEquals(PlatformFamily.ANDROID, android.family());
        assertEquals(DialogButtonLayout.GNOME_CONFIRM_TRAILING, android.dialogButtonLayout());
        assertEquals(ItemActivationPolicy.SINGLE_CLICK, android.itemActivationPolicy());

        assertEquals(PlatformFamily.WEB, PlatformBehavior.WEB.family());
    }

    /// Verifies host OS and browser client platform token normalization.
    @Test
    void hostAndClientNormalization() {
        assertEquals(PlatformBehavior.WINDOWS, PlatformBehavior.fromHostEnvironment("Windows 11", null));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.fromHostEnvironment("Mac OS X", null));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.fromHostEnvironment("Darwin", null));
        assertEquals(PlatformBehavior.ANDROID, PlatformBehavior.fromHostEnvironment("Android", null));
        assertEquals(PlatformBehavior.LINUX_KDE, PlatformBehavior.fromHostEnvironment("Linux", "KDE"));
        assertEquals(PlatformBehavior.LINUX_KDE, PlatformBehavior.fromHostEnvironment("Linux", "ubuntu:plasma"));
        assertEquals(PlatformBehavior.LINUX_GNOME, PlatformBehavior.fromHostEnvironment("Linux", "GNOME"));
        assertEquals(PlatformBehavior.LINUX_GNOME, PlatformBehavior.fromHostEnvironment("Linux", null));

        assertEquals(PlatformBehavior.WEB, PlatformBehavior.forClientPlatform(null));
        assertEquals(PlatformBehavior.WEB, PlatformBehavior.forClientPlatform("   "));
        assertEquals(PlatformBehavior.WEB, PlatformBehavior.forClientPlatform("unknown"));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.forClientPlatform("macos"));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.forClientPlatform("darwin"));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.forClientPlatform("ios"));
        assertEquals(PlatformBehavior.MACOS, PlatformBehavior.forClientPlatform("iPad"));
        assertEquals(PlatformBehavior.ANDROID,
                PlatformBehavior.forClientPlatform("Mozilla/5.0 (Linux; Android 14; Pixel 8)"));
        assertEquals(PlatformBehavior.WINDOWS, PlatformBehavior.forClientPlatform("windows"));
        assertEquals(PlatformBehavior.LINUX_KDE, PlatformBehavior.forClientPlatform("kde"));
        assertEquals(PlatformBehavior.LINUX_GNOME, PlatformBehavior.forClientPlatform("linux"));
    }

    /// Verifies `with*` methods return `this` for unchanged fields and distinct copies otherwise.
    @Test
    void immutableWithMethods() {
        var base = PlatformBehavior.WINDOWS;
        assertSame(base, base.withDialogButtonLayout(base.dialogButtonLayout()));
        assertSame(base, base.withWindowControlsOnRight(base.windowControlsOnRight()));
        assertSame(base, base.withQuitOnLastWindowClosed(base.quitOnLastWindowClosed()));
        assertSame(base, base.withContextMenuTrigger(base.contextMenuTrigger()));
        assertSame(base, base.withPrimarySelectionEnabled(base.primarySelectionEnabled()));
        assertSame(base, base.withItemActivationPolicy(base.itemActivationPolicy()));
        assertSame(base, base.withWordBoundaryStyle(base.wordBoundaryStyle()));
        assertSame(base, base.withFocusRingPolicy(base.focusRingPolicy()));
        assertSame(base, base.withShortcutConventions(
                base.useMetaAsPrimaryModifier(), base.useMacShortcutSymbols(), base.macOSKeymap()));

        var updated = base.withDialogButtonLayout(DialogButtonLayout.MACOS_CONFIRM_TRAILING)
                .withWindowControlsOnRight(false)
                .withQuitOnLastWindowClosed(false)
                .withContextMenuTrigger(ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK)
                .withPrimarySelectionEnabled(true)
                .withItemActivationPolicy(ItemActivationPolicy.SINGLE_CLICK)
                .withWordBoundaryStyle(WordBoundaryStyle.WORD_END)
                .withFocusRingPolicy(FocusRingPolicy.ALWAYS)
                .withShortcutConventions(true, true, true);
        assertEquals(DialogButtonLayout.WINDOWS_CONFIRM_FIRST, base.dialogButtonLayout());
        assertEquals(DialogButtonLayout.MACOS_CONFIRM_TRAILING, updated.dialogButtonLayout());
        assertFalse(updated.windowControlsOnRight());
        assertFalse(updated.quitOnLastWindowClosed());
        assertEquals(ContextMenuTrigger.ON_PRESS_WITH_CTRL_CLICK, updated.contextMenuTrigger());
        assertTrue(updated.primarySelectionEnabled());
        assertEquals(ItemActivationPolicy.SINGLE_CLICK, updated.itemActivationPolicy());
        assertEquals(WordBoundaryStyle.WORD_END, updated.wordBoundaryStyle());
        assertEquals(FocusRingPolicy.ALWAYS, updated.focusRingPolicy());
        assertTrue(updated.useMetaAsPrimaryModifier());
        assertTrue(updated.useMacShortcutSymbols());
        assertTrue(updated.macOSKeymap());
    }
}
