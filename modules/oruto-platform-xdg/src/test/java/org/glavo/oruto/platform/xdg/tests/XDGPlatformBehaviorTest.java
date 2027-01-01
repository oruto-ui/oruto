package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.platform.xdg.internal.dbus.DBusValue;
import org.glavo.oruto.platform.xdg.internal.portal.XDGPlatformBehavior;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformFamily;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link XDGPlatformBehavior} desktop detection and KDE `SingleClick` parsing.
@NotNullByDefault
final class XDGPlatformBehaviorTest {
    /// Verifies KDE portal `SingleClick` toggles item activation policy and ignores unrelated keys.
    @Test
    void detectsDesktopAndAppliesKdeSingleClick() {
        var kde = new XDGPlatformBehavior(null, Runnable::run, "KDE");
        assertEquals(PlatformFamily.LINUX_KDE, kde.currentBehavior().family());
        assertEquals(ItemActivationPolicy.SINGLE_CLICK, kde.currentBehavior().itemActivationPolicy());

        var gnome = new XDGPlatformBehavior(null, Runnable::run, "GNOME");
        assertEquals(PlatformFamily.LINUX_GNOME, gnome.currentBehavior().family());
        assertEquals(ItemActivationPolicy.DOUBLE_CLICK, gnome.currentBehavior().itemActivationPolicy());

        var doubleClick = XDGPlatformBehavior.applySetting(
                PlatformBehavior.LINUX_KDE, XDGPlatformBehavior.KDE_GROUP, "SingleClick", DBusValue.b(false));
        assertEquals(ItemActivationPolicy.DOUBLE_CLICK, doubleClick.itemActivationPolicy());

        var singleClick = XDGPlatformBehavior.applySetting(
                doubleClick, XDGPlatformBehavior.KDE_GROUP, "SingleClick", DBusValue.b(true));
        assertEquals(ItemActivationPolicy.SINGLE_CLICK, singleClick.itemActivationPolicy());

        assertEquals(doubleClick, XDGPlatformBehavior.applySetting(
                doubleClick, "org.freedesktop.appearance", "SingleClick", DBusValue.b(true)));
        assertEquals(doubleClick, XDGPlatformBehavior.applySetting(
                doubleClick, XDGPlatformBehavior.KDE_GROUP, "OtherKey", DBusValue.b(true)));
        assertEquals(doubleClick, XDGPlatformBehavior.applySetting(
                doubleClick, XDGPlatformBehavior.KDE_GROUP, "SingleClick", DBusValue.i(1)));
    }
}
