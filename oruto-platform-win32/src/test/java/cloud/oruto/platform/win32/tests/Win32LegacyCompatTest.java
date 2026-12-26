package cloud.oruto.platform.win32.tests;

import cloud.oruto.platform.win32.internal.Win32Abi;
import java.lang.foreign.StructLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// SDK layout and fallback contracts that also run on non-Windows hosts.
@NotNullByDefault
class Win32LegacyCompatTest {
    /// Checks every field against the SDK offsets for both target architectures.
    @Test void layouts() {
        assertThrows(IllegalArgumentException.class, () -> Win32Abi.of(2));
        assertEquals(8, Win32Abi.POINT_LAYOUT.byteSize());
        assertEquals(0, Win32Abi.offset(Win32Abi.POINT_LAYOUT, "x"));
        assertEquals(4, Win32Abi.offset(Win32Abi.POINT_LAYOUT, "y"));
        var x86 = Win32Abi.of(4);
        var x64 = Win32Abi.of(8);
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
            assertEquals(offsets[i++], Win32Abi.offset(x86, field), field);
            assertEquals(offsets[i++], Win32Abi.offset(x64, field), field);
        }
        assertEquals(offsets.length, i);
    }
}
