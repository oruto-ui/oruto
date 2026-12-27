package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Protocol translations require no display server or native libraries.
@NotNullByDefault
final class XdgKeymapAndCursorTest {
    /// Function rows use disjoint scan ranges and never emit printable characters.
    @Test void functionKeys() {
        for (int i = 0; i < 12; i++) {
            int scan = i < 10 ? 59 + i : 77 + i;
            assertEquals(112 + i, XdgKeymap.evdev(scan));
            assertEquals(112 + i, XdgKeymap.keysym(0xffbe + i));
            assertNull(XdgKeymap.x11Key(scan + 8, 0, 0, true).text());
        }
    }

    /// Every letter and digit retains its physical identity and prints separately.
    @Test void alphanumeric() {
        var scans = List.of(30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50,
                49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44);
        for (int i = 0; i < 26; i++) {
            int code = scans.get(i);
            assertEquals('A' + i, XdgKeymap.evdev(code));
            assertEquals('A' + i, XdgKeymap.keysym('a' + i));
            assertEquals('A' + i, XdgKeymap.keysym('A' + i));
            assertEquals(Character.toString('a' + i), XdgKeymap.x11Key(code + 8, 0, 0, true).text());
            assertEquals(Character.toString('A' + i), XdgKeymap.x11Key(code + 8, 0, 1, true).text());
            assertNull(XdgKeymap.x11Key(code + 8, 0, 0, false).text());
        }
        for (int i = 0; i < 10; i++) {
            assertEquals('0' + i, XdgKeymap.evdev(i == 0 ? 11 : i + 1));
            assertEquals('0' + i, XdgKeymap.keysym('0' + i));
        }
        assertEquals("!", XdgKeymap.x11Key(10, 0, 1, true).text());
        assertEquals("?", XdgKeymap.x11Key(61, 0, 1, true).text());
        assertEquals("\u00e9", XdgKeymap.x11Key(11, 0xe9, 0, true).text());
        assertEquals("\ud83d\ude00", XdgKeymap.x11Key(11, 0x101f600, 0, true).text());
        assertNull(XdgKeymap.x11Key(38, 'a', 4, true).text());
    }

    /// Evdev and X keysyms address the same host commands.
    @Test void specialKeysAndButtons() {
        int @Unmodifiable [] codes = {1, 14, 15, 28, 29, 42, 56, 57, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 125, 126};
        int @Unmodifiable [] symbols = {0xff1b, 0xff08, 0xff09, 0xff0d, 0xffe3, 0xffe1, 0xffe9, 32, 0xff50, 0xff52,
                0xff55, 0xff51, 0xff53, 0xff57, 0xff54, 0xff56, 0xff63, 0xffff, 0xffeb, 0xffec};
        int @Unmodifiable [] virtual = {27, 8, 9, 13, 17, 16, 18, 32, 36, 38, 33, 37, 39, 35, 40, 34, 45, 46, 91, 92};
        for (int i = 0; i < codes.length; i++) {
            assertEquals(virtual[i], XdgKeymap.evdev(codes[i]));
            assertEquals(virtual[i], XdgKeymap.keysym(symbols[i]));
        }
        assertEquals(188, XdgKeymap.evdev(51));
        assertEquals(190, XdgKeymap.evdev(52));
        assertEquals(188, XdgKeymap.keysym(','));
        assertEquals(190, XdgKeymap.keysym('.'));
        assertEquals(1, XdgKeymap.modifiers(1));
        assertEquals(2, XdgKeymap.modifiers(4));
        assertEquals(4, XdgKeymap.modifiers(8));
        assertEquals(8, XdgKeymap.modifiers(64));
        assertEquals(15, XdgKeymap.modifiers(0xffff));
        for (int i = 0; i < 5; i++) assertEquals(1 << i, XdgKeymap.evdevButton(0x110 + i));
        assertEquals(1, XdgKeymap.x11Button(1));
        assertEquals(4, XdgKeymap.x11Button(2));
        assertEquals(2, XdgKeymap.x11Button(3));
        assertEquals(0, XdgKeymap.x11Button(4));
        assertEquals(0, XdgKeymap.x11Button(5));
    }

    /// Wayland protocol IDs and X cursor font glyph indices.
    @Test void cursorIds() {
        int @Unmodifiable [] wayland = {1, 4, 9, 8, 13, 15, 6, 5, 16, 17, 26, 27, 28, 29, 0};
        int @Unmodifiable [] x11 = {68, 60, 152, 34, 52, 0, 150, 150, 58, 52, 108, 116, 136, 134, -1};
        assertEquals(wayland.length, CursorShape.values().length);
        for (var shape : CursorShape.values()) {
            assertEquals(wayland[shape.ordinal()], XdgCursorMapper.wayland(shape));
            assertEquals(x11[shape.ordinal()], XdgCursorMapper.x11(shape));
        }
    }

    /// Independent axis adjustments and oversized popup clamping.
    @Test void placement() {
        var area = new Size(100, 100);
        for (var rule : PopupFlipRule.values()) {
            var anchor = new PopupAnchor(new Rect(85, 80, 10, 10), new Point(1, 2), rule);
            boolean x = rule == PopupFlipRule.FLIP_HORIZONTAL || rule == PopupFlipRule.FLIP_BOTH;
            boolean y = rule == PopupFlipRule.FLIP_VERTICAL || rule == PopupFlipRule.FLIP_BOTH;
            assertEquals(3 + (x ? 4 : 0) + (y ? 8 : 0), XdgPopupPositioner.constraints(rule));
            assertEquals(new Rect(x ? 64 : 70, y ? 58 : 80, 30, 20),
                    XdgPopupPositioner.position(anchor, new Size(30, 20), area));
            assertEquals(new Rect(0, 0, 100, 100), XdgPopupPositioner.position(anchor, new Size(200, 300), area));
        }
    }

    /// URI-list uses escaped UTF-8 paths, never form encoding.
    @Test void uriList() {
        var files = List.of(Path.of("a b+#.txt").toAbsolutePath(), Path.of("\u03bb.md").toAbsolutePath());
        var text = XdgUriList.format(files);
        assertTrue(text.contains("a%20b+%23.txt"));
        assertTrue(text.contains("%CE%BB.md"));
        assertTrue(text.endsWith("\r\n"));
        assertEquals(files, XdgUriList.parse(text));
        assertEquals(files, XdgUriList.parse("# comment\n\nfile://remote/share\nbad%\n" + text.replace("\r", "")));
    }
}
