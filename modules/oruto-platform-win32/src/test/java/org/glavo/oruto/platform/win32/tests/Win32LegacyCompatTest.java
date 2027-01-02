package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32ABI;
import org.glavo.oruto.platform.win32.internal.Win32ClassicDialogs;
import org.glavo.oruto.platform.win32.internal.Win32EventLoop;
import org.glavo.oruto.spi.dialog.FileFilter;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.lang.foreign.StructLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// SDK layout and fallback contracts that also run on non-Windows hosts.
@NotNullByDefault
class Win32LegacyCompatTest {
    /// Checks the double terminator and the two Explorer selection formats.
    @Test void classicDialogs() {
        assertEquals("All Files\0*.*\0\0", Win32ClassicDialogs.filters(List.of()));
        assertEquals("PNG Images\0*.png\0Archives\0*.zip;*.tar.gz\0All Files\0*.*\0\0",
                Win32ClassicDialogs.filters(List.of(new FileFilter("PNG Images", List.of("png")),
                        new FileFilter("Archives", List.of("zip", "tar.gz")))));
        assertEquals(List.of(Path.of("C:\\dir\\file.txt")),
                Win32ClassicDialogs.parse("C:\\dir\\file.txt\0\0", true));
        assertEquals(List.of(Path.of("C:\\dir\\file.txt")),
                Win32ClassicDialogs.parse("C:\\dir\\file.txt\0stale\0\0", false));
        assertEquals(List.of(Path.of("C:\\dir", "a.txt"), Path.of("C:\\dir", "b.txt")),
                Win32ClassicDialogs.parse("C:\\dir\0a.txt\0b.txt\0\0", true));
        assertTrue(Win32ClassicDialogs.parse("\0\0", true).isEmpty());
        assertTrue(Win32ClassicDialogs.parse("dir\0truncated", true).isEmpty());
    }

    /// Verifies the optional symbol policy without requiring a Windows linker.
    @Test void optionalSymbols() {
        assertEquals(Set.of(
                "GetPointerType", "GetPointerPenInfo", "SetProcessDpiAwarenessContext", "SetProcessDPIAware", "GetDpiForWindow", "GetDpiForSystem",
                "GetDpiForMonitor", "GetSystemMetricsForDpi", "AdjustWindowRectExForDpi",
                "DwmGetWindowAttribute", "DwmSetWindowAttribute", "DwmExtendFrameIntoClientArea",
                "AddClipboardFormatListener", "RemoveClipboardFormatListener",
                "UiaReturnRawElementProvider", "UiaHostProviderFromHwnd", "UiaRaiseAutomationEvent",
                "UiaDisconnectProvider", "HidP_GetCaps", "HidP_GetButtonCaps", "HidP_GetValueCaps",
                "HidP_GetUsages", "HidP_GetUsageValue", "GetOpenFileNameW", "GetSaveFileNameW",
                "CommDlgExtendedError", "SHBrowseForFolderW", "SHGetPathFromIDListW",
                "SHCreateItemFromParsingName", "SHGetKnownFolderPath", "SHGetFolderPathW",
                "ILCreateFromPathW", "ILFree", "SHOpenFolderAndSelectItems",
                "SHAppBarMessage",
                "GetDisplayConfigBufferSizes", "QueryDisplayConfig", "DisplayConfigGetDeviceInfo"),
                Win32EventLoop.optionalSymbols());
    }

    /// The single manifest must cover both WNDPROC carriers and by-value structs.
    @Test void metadata() {
        String metadata = Win32PlatformHost.foreignMetadata();
        assertTrue(metadata.contains("struct(int, int)"));
        assertTrue(metadata.contains("struct(int, int, int, int)"));
        String upcalls = metadata.substring(metadata.indexOf("\"upcalls\""));
        assertTrue(upcalls.contains("\"void*\", \"int\", \"long long\", \"long long\""));
        assertTrue(upcalls.contains("\"void*\", \"int\", \"int\", \"int\""));
    }

    /// Checks ClearType rotation across all four `DEVMODEW.dmDisplayOrientation` angles.
    @Test void clearTypeRotation() {
        var rgb = org.glavo.oruto.spi.host.DisplaySubpixelOrder.RGB_HORIZONTAL;
        var bgr = org.glavo.oruto.spi.host.DisplaySubpixelOrder.BGR_HORIZONTAL;
        var none = org.glavo.oruto.spi.host.DisplaySubpixelOrder.NONE;
        assertEquals(rgb, org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(rgb, 0));
        assertEquals(org.glavo.oruto.spi.host.DisplaySubpixelOrder.RGB_VERTICAL,
                org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(rgb, 1));
        assertEquals(bgr, org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(rgb, 2));
        assertEquals(org.glavo.oruto.spi.host.DisplaySubpixelOrder.BGR_VERTICAL,
                org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(rgb, 3));
        assertEquals(rgb, org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(bgr, 2));
        assertEquals(none, org.glavo.oruto.platform.win32.internal.Win32Displays.rotateClearType(none, 1));
    }

    /// Checks every field against the SDK offsets for both target architectures.
    @Test void layouts() {
        assertThrows(IllegalArgumentException.class, () -> Win32ABI.of(2));
        assertEquals(8, Win32ABI.POINT_LAYOUT.byteSize());
        assertEquals(0, Win32ABI.offset(Win32ABI.POINT_LAYOUT, "x"));
        assertEquals(4, Win32ABI.offset(Win32ABI.POINT_LAYOUT, "y"));
        var x86 = Win32ABI.of(4);
        var x64 = Win32ABI.of(8);
        check(x86.wndClass, x64.wndClass, 48, 80,
                "cbSize style lpfnWndProc cbClsExtra cbWndExtra hInstance hIcon hCursor hbrBackground lpszMenuName "
                        + "lpszClassName hIconSm",
                0, 0, 4, 4, 8, 8, 12, 16, 16, 20, 20, 24, 24, 32, 28, 40, 32, 48, 36, 56, 40, 64, 44,
                72);
        check(x86.msg, x64.msg, 28, 48,
                "hwnd message wParam lParam time pt",
                0, 0, 4, 8, 8, 16, 12, 24, 16, 32, 20, 36);
        check(x86.paint, x64.paint, 64, 72,
                "hdc fErase rcPaint fRestore fIncUpdate rgbReserved",
                0, 0, 4, 8, 8, 12, 24, 28, 28, 32, 32, 36);
        check(x86.track, x64.track, 16, 24,
                "cbSize dwFlags hwndTrack dwHoverTime",
                0, 0, 4, 4, 8, 8, 12, 16);
        check(x86.icon, x64.icon, 20, 32,
                "fIcon xHotspot yHotspot hbmMask hbmColor",
                0, 0, 4, 4, 8, 8, 12, 16, 16, 24);
        check(x86.notifyIcon, x64.notifyIcon, 956, 976,
                "cbSize hWnd uID uFlags uCallbackMessage hIcon szTip dwState dwStateMask szInfo uVersion szInfoTitle "
                        + "dwInfoFlags guidItem hBalloonIcon",
                0, 0, 4, 8, 8, 16, 12, 20, 16, 24, 20, 32, 24, 40, 280, 296, 284, 300, 288, 304, 800, 816, 804,
                820, 932, 948, 936, 952, 952, 968);
        check(x86.rawHeader, x64.rawHeader, 16, 24,
                "dwType dwSize hDevice wParam",
                0, 0, 4, 4, 8, 8, 12, 16);
        check(x86.rawList, x64.rawList, 8, 16,
                "hDevice dwType",
                0, 0, 4, 8);
        check(x86.rawDevice, x64.rawDevice, 12, 16,
                "usUsagePage usUsage dwFlags hwndTarget",
                0, 0, 2, 2, 4, 4, 8, 8);
        check(x86.filter, x64.filter, 8, 16,
                "pszName pszSpec",
                0, 0, 4, 8);
        check(x86.openFile, x64.openFile, 88, 152,
                "lStructSize hwndOwner hInstance lpstrFilter lpstrCustomFilter nMaxCustFilter nFilterIndex lpstrFile "
                        + "nMaxFile lpstrFileTitle nMaxFileTitle lpstrInitialDir lpstrTitle Flags nFileOffset nFileExtension "
                        + "lpstrDefExt lCustData lpfnHook lpTemplateName pvReserved dwReserved FlagsEx",
                0, 0, 4, 8, 8, 16, 12, 24, 16, 32, 20, 40, 24, 44, 28, 48, 32, 56, 36, 64, 40, 72, 44, 80, 48,
                88, 52, 96, 56, 100, 58, 102, 60, 104, 64, 112, 68, 120, 72, 128, 76, 136, 80, 144, 84,
                148);
        check(x86.browse, x64.browse, 32, 64,
                "hwndOwner pidlRoot pszDisplayName lpszTitle ulFlags lpfn lParam iImage",
                0, 0, 4, 8, 8, 16, 12, 24, 16, 32, 20, 40, 24, 48, 28, 56);
        check(x86.contrast, x64.contrast, 12, 16,
                "cbSize dwFlags lpszDefaultScheme",
                0, 0, 4, 4, 8, 8);
        assertEquals(952, x86.traySize(false));
        assertEquals(968, x64.traySize(false));
        assertEquals(956, x86.traySize(true));
        assertEquals(976, x64.traySize(true));
    }

    /// Expected offsets are listed as x86 and x64 pairs in declaration order.
    private static void check(StructLayout x86, StructLayout x64, int small, int large, String names, int... offsets) {
        assertEquals(small, x86.byteSize(), names);
        assertEquals(large, x64.byteSize(), names);
        int i = 0;
        for (var field : names.split(" ")) {
            assertEquals(offsets[i++], Win32ABI.offset(x86, field), field);
            assertEquals(offsets[i++], Win32ABI.offset(x64, field), field);
        }
        assertEquals(offsets.length, i);
    }
}
