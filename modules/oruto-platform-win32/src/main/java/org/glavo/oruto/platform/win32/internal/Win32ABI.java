package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.*;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

/// Windows SDK layouts for one pointer width, independent of the build host.
@NotNullByDefault
public final class Win32ABI {
    /// Distinct name preserves pointer-sized integers when generating both sets of descriptors.
    static final ValueLayout PTR_INT = (ADDRESS.byteSize() == 8 ? JAVA_LONG : JAVA_INT).withName("INT_PTR");
    /// Two signed coordinates passed by value.
    public static final StructLayout POINT_LAYOUT = structLayout(JAVA_INT.withName("x"), JAVA_INT.withName("y"));
    /// Layouts used by the current process.
    public static final Win32ABI CURRENT = of((int) ADDRESS.byteSize());

    /// Pointer size and alignment in bytes.
    public final int ptrSize;
    /// Window class registration.
    public final StructLayout wndClass;
    /// Queued message.
    public final StructLayout msg;
    /// BeginPaint output.
    public final StructLayout paint;
    /// Mouse tracking request.
    public final StructLayout track;
    /// Icon creation parameters.
    public final StructLayout icon;
    /// Full notification area record, including the Vista balloon icon.
    public final StructLayout notifyIcon;
    /// FLASHWINFO.
    public final StructLayout flashInfo;
    /// MINMAXINFO.
    public final StructLayout minMaxInfo;
    /// Relative RAWMOUSE payload.
    public final StructLayout rawMouse;
    /// POINTER_INFO.
    public final StructLayout pointerInfo;
    /// POINTER_PEN_INFO.
    public final StructLayout penInfo;
    /// Raw input message prefix.
    public final StructLayout rawHeader;
    /// Raw input enumeration entry.
    public final StructLayout rawList;
    /// Raw input registration entry.
    public final StructLayout rawDevice;
    /// Common Item Dialog filter pair.
    public final StructLayout filter;
    /// Explorer file dialog parameters.
    public final StructLayout openFile;
    /// Shell folder dialog parameters.
    public final StructLayout browse;
    /// High contrast preferences.
    public final StructLayout contrast;
    /// Shell appbar query record (`APPBARDATA`).
    public final StructLayout appBarData;

    /// Selects the Windows x86 or 64-bit data model.
    public static Win32ABI of(int ptrSize) {
        if (ptrSize != 4 && ptrSize != 8) throw new IllegalArgumentException("Invalid pointer width");
        return new Win32ABI(ptrSize);
    }

    /// Only field widths and alignment depend on the target architecture.
    private Win32ABI(int ptrSize) {
        this.ptrSize = ptrSize;
        var p = ptrSize == 8 ? JAVA_LONG.withByteAlignment(8) : JAVA_INT;
        var d = JAVA_INT;
        var w = JAVA_SHORT;
        wndClass = layout(d.withName("cbSize"), d.withName("style"), p.withName("lpfnWndProc"),
                d.withName("cbClsExtra"), d.withName("cbWndExtra"), p.withName("hInstance"), p.withName("hIcon"),
                p.withName("hCursor"), p.withName("hbrBackground"), p.withName("lpszMenuName"),
                p.withName("lpszClassName"), p.withName("hIconSm"));
        msg = layout(p.withName("hwnd"), d.withName("message"), p.withName("wParam"), p.withName("lParam"),
                d.withName("time"), POINT_LAYOUT.withName("pt"));
        paint = layout(p.withName("hdc"), d.withName("fErase"), sequenceLayout(4, d).withName("rcPaint"),
                d.withName("fRestore"), d.withName("fIncUpdate"), sequenceLayout(32, JAVA_BYTE).withName("rgbReserved"));
        track = layout(d.withName("cbSize"), d.withName("dwFlags"), p.withName("hwndTrack"), d.withName("dwHoverTime"));
        icon = layout(d.withName("fIcon"), d.withName("xHotspot"), d.withName("yHotspot"),
                p.withName("hbmMask"), p.withName("hbmColor"));
        notifyIcon = layout(d.withName("cbSize"), p.withName("hWnd"), d.withName("uID"), d.withName("uFlags"),
                d.withName("uCallbackMessage"), p.withName("hIcon"), sequenceLayout(128, w).withName("szTip"),
                d.withName("dwState"), d.withName("dwStateMask"), sequenceLayout(256, w).withName("szInfo"),
                d.withName("uVersion"), sequenceLayout(64, w).withName("szInfoTitle"), d.withName("dwInfoFlags"),
                sequenceLayout(4, d).withName("guidItem"), p.withName("hBalloonIcon"));
        flashInfo = layout(d.withName("cbSize"), p.withName("hwnd"), d.withName("dwFlags"),
                d.withName("uCount"), d.withName("dwTimeout"));
        minMaxInfo = layout(POINT_LAYOUT.withName("ptReserved"), POINT_LAYOUT.withName("ptMaxSize"),
                POINT_LAYOUT.withName("ptMaxPosition"), POINT_LAYOUT.withName("ptMinTrackSize"),
                POINT_LAYOUT.withName("ptMaxTrackSize"));
        rawMouse = layout(w.withName("usFlags"), d.withName("ulButtons"), d.withName("ulRawButtons"),
                d.withName("lLastX"), d.withName("lLastY"), d.withName("ulExtraInformation"));
        pointerInfo = layout(d.withName("pointerType"), d.withName("pointerId"), d.withName("frameId"),
                d.withName("pointerFlags"), p.withName("sourceDevice"), p.withName("hwndTarget"),
                POINT_LAYOUT.withName("ptPixelLocation"), POINT_LAYOUT.withName("ptHimetricLocation"),
                POINT_LAYOUT.withName("ptPixelLocationRaw"), POINT_LAYOUT.withName("ptHimetricLocationRaw"),
                d.withName("dwTime"), d.withName("historyCount"), d.withName("InputData"), d.withName("dwKeyStates"),
                JAVA_LONG.withByteAlignment(8).withName("PerformanceCount"), d.withName("ButtonChangeType"));
        penInfo = layout(pointerInfo.withName("pointerInfo"), d.withName("penFlags"), d.withName("penMask"),
                d.withName("pressure"), d.withName("rotation"), d.withName("tiltX"), d.withName("tiltY"));
        rawHeader = layout(d.withName("dwType"), d.withName("dwSize"), p.withName("hDevice"), p.withName("wParam"));
        rawList = layout(p.withName("hDevice"), d.withName("dwType"));
        rawDevice = layout(w.withName("usUsagePage"), w.withName("usUsage"), d.withName("dwFlags"), p.withName("hwndTarget"));
        filter = layout(p.withName("pszName"), p.withName("pszSpec"));
        openFile = layout(d.withName("lStructSize"), p.withName("hwndOwner"), p.withName("hInstance"),
                p.withName("lpstrFilter"), p.withName("lpstrCustomFilter"), d.withName("nMaxCustFilter"),
                d.withName("nFilterIndex"), p.withName("lpstrFile"), d.withName("nMaxFile"),
                p.withName("lpstrFileTitle"), d.withName("nMaxFileTitle"), p.withName("lpstrInitialDir"),
                p.withName("lpstrTitle"), d.withName("Flags"), w.withName("nFileOffset"), w.withName("nFileExtension"),
                p.withName("lpstrDefExt"), p.withName("lCustData"), p.withName("lpfnHook"), p.withName("lpTemplateName"),
                p.withName("pvReserved"), d.withName("dwReserved"), d.withName("FlagsEx"));
        browse = layout(p.withName("hwndOwner"), p.withName("pidlRoot"), p.withName("pszDisplayName"),
                p.withName("lpszTitle"), d.withName("ulFlags"), p.withName("lpfn"), p.withName("lParam"), d.withName("iImage"));
        contrast = layout(d.withName("cbSize"), d.withName("dwFlags"), p.withName("lpszDefaultScheme"));
        appBarData = layout(d.withName("cbSize"), p.withName("hWnd"), d.withName("uCallbackMessage"),
                d.withName("uEdge"), sequenceLayout(4, d).withName("rc"), p.withName("lParam"));
    }

    /// Inserts padding before aligned members and at the end of array elements.
    private static StructLayout layout(MemoryLayout... fields) {
        var members = new ArrayList<MemoryLayout>();
        long size = 0, alignment = 1;
        for (var field : fields) {
            alignment = Math.max(alignment, field.byteAlignment());
            long gap = -size & (field.byteAlignment() - 1);
            if (gap != 0) members.add(paddingLayout(gap));
            members.add(field);
            size += gap + field.byteSize();
        }
        long tail = -size & (alignment - 1);
        if (tail != 0) members.add(paddingLayout(tail));
        return structLayout(members.toArray(MemoryLayout[]::new));
    }

    /// Byte offset of a named SDK field.
    public static long offset(StructLayout layout, String name) {
        return layout.byteOffset(PathElement.groupElement(name));
    }

    /// XP's V3 record ends immediately before the Vista balloon icon.
    public int traySize(boolean vistaOrLater) {
        return (int) (vistaOrLater ? notifyIcon.byteSize() : offset(notifyIcon, "hBalloonIcon"));
    }
}
