package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.*;

/// Client-area pointer shape and shell file-drop registration for one HWND.
@NotNullByDefault
public final class WindowDesktop implements CursorCapability, DropTargetCapability {
    /// Owning client window.
    private final Win32Surface window;
    /// Borrowed shared cursors, never destroyed by the client.
    private final EnumMap<CursorShape, MemorySegment> cursors = new EnumMap<>(CursorShape.class);
    /// Desired client shape.
    private CursorShape current = CursorShape.DEFAULT;
    /// Null disables WM_DROPFILES.
    private @Nullable DropTargetHandler handler;

    /// Defers native operations until attachment.
    WindowDesktop(Win32Surface window) {
        this.window = window;
    }

    /// Maps portable shapes to shared system resources.
    private static MemorySegment load(CursorShape shape) {
        int id = switch (shape) {
            case DEFAULT -> 32512;
            case POINTER, GRAB -> 32649;
            case TEXT -> 32513;
            case CROSSHAIR -> 32515;
            case MOVE, GRABBING -> 32646;
            case NOT_ALLOWED -> 32648;
            case WAIT -> 32514;
            case PROGRESS -> 32650;
            case RESIZE_EW -> 32644;
            case RESIZE_NS -> 32645;
            case RESIZE_NESW -> 32643;
            case RESIZE_NWSE -> 32642;
            case NONE -> 0;
        };
        return id == 0 ? NULL : LoadCursorW.handle(NULL, MemorySegment.ofAddress(id));
    }

    /// Applies the client cursor immediately only while this window owns the pointer.
    @Override
    public void setCursor(CursorShape shape) {
        window.requireLive();
        current = java.util.Objects.requireNonNull(shape);
        try (var arena = Arena.ofConfined()) {
            var point = arena.allocate(Win32ABI.POINT_LAYOUT);
            if (GetCursorPos.exactInt(point) == 0) return;
            long capture = GetCapture.pointer().address();
            if (capture != window.hwnd.address()
                    && WindowFromPoint.pointer(point).address() != window.hwnd.address()) return;
            if (capture == window.hwnd.address()) {
                setCursorMessage(1);
                return;
            }
            long packed = (point.get(JAVA_INT, 0) & 0xffff) | ((long) point.get(JAVA_INT, 4) << 16);
            setCursorMessage(SendMessageW.result(window.hwnd, 0x84, 0L, packed));
        }
    }

    /// Non-client hit codes always delegate to DefWindowProcW.
    public long setCursorMessage(long lParam) {
        if ((lParam & 0xffff) != 1) return Long.MIN_VALUE;
        SetCursor.invoke(cursors.computeIfAbsent(current, WindowDesktop::load));
        return 1;
    }

    /// Whether this window has retained software frame storage.
    public boolean hasStorage() {
        return window.queryCapability(SoftwarePresentCapability.class) instanceof DIBPresenter dib && dib.hasStorage();
    }

    /// Enables shell delivery only while a drop target is registered.
    @Override
    public void setDropHandler(@Nullable DropTargetHandler handler) {
        window.requireLive();
        this.handler = handler;
        DragAcceptFiles.invoke(window.hwnd, handler == null ? 0 : 1);
    }

    /// Releases the handler before window destruction.
    void detach() {
        if (handler != null) DragAcceptFiles.invoke(window.hwnd, 0);
        handler = null;
    }

    /// Preserves native path text alongside CRLF-delimited escaped file URIs.
    public static DataTransfer files(List<Path> paths) {
        String text = paths.stream().map(Path::toString).collect(Collectors.joining("\n"));
        String uris = paths.stream().map(path -> path.toUri().toASCIIString()).collect(Collectors.joining("\r\n"));
        return DataTransfer.builder().putText(text).putBytes(DataTransfer.TEXT_URI_LIST, uris.getBytes(UTF_8)).build();
    }

    /// Copies shell paths before returning ownership of HDROP.
    void drop(MemorySegment handle, int modifiers) {
        try (var arena = Arena.ofConfined()) {
            if (handler == null) return;
            var point = arena.allocate(8, 4);
            DragQueryPoint.number(handle, point);
            int count = DragQueryFileW.number(handle, -1, NULL, 0);
            var paths = new ArrayList<Path>();
            for (int index = 0; index < count; index++) {
                int size = DragQueryFileW.number(handle, index, NULL, 0) + 1;
                var name = arena.allocate(size * 2L, 2);
                if (DragQueryFileW.number(handle, index, name, size) > 0) paths.add(Path.of(name.getString(0, UTF_16LE)));
            }
            float scale = window.metrics().scaleFactor();
            var fileItems = paths.stream().map(Win32Clipboard::filePathItem).toList();
            try (var asyncTransfer = org.glavo.oruto.spi.clipboard.AsyncDataTransfer.ofItems(fileItems, null)) {
                handler.onDropEvent(new HostDropEvent(DropAction.DROP, point.get(JAVA_INT, 0) / scale,
                        point.get(JAVA_INT, 4) / scale, files(paths), modifiers, asyncTransfer));
            }
        } finally {
            DragFinish.invoke(handle);
        }
    }
}
