package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.*;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;

/// SDL structures shared by native calls and portable ABI checks.
@NotNullByDefault
public final class Sdl3Layouts {
    /// The event union has room for every SDL 3.2 event.
    public static final MemoryLayout EVENT = MemoryLayout.sequenceLayout(128, JAVA_BYTE).withByteAlignment(8);
    /// Active ABI, including x86 System V's four-byte long long alignment.
    public static final LayoutModel NATIVE = new LayoutModel((int) ADDRESS.byteSize(),
            ADDRESS.byteSize() == 4 && !System.getProperty("os.name", "").startsWith("Windows") ? 4 : 8);

    /// Static layouts only.
    private Sdl3Layouts() {}

    /// Builds a model with the Windows C alignment rules.
    public static LayoutModel forPointerSize(int bytes) { return new LayoutModel(bytes, 8); }

    /// A pointer-width-specific set of C structures.
    @NotNullByDefault
    public static final class LayoutModel {
        /// Pointer and size_t width in bytes.
        public final int pointerBytes;
        /// Native window fields in declaration order.
        public final StructLayout window;
        /// Native keyboard fields in declaration order.
        public final StructLayout keyboard;
        /// Native motion fields in declaration order.
        public final StructLayout motion;
        /// Native button fields in declaration order.
        public final StructLayout button;
        /// Native wheel fields in declaration order.
        public final StructLayout wheel;
        /// Native finger fields in declaration order.
        public final StructLayout finger;
        /// Native penProximity fields in declaration order.
        public final StructLayout penProximity;
        /// Native penMotion fields in declaration order.
        public final StructLayout penMotion;
        /// SDL_PenAxisEvent.
        public final StructLayout penAxis;
        /// Native penTouch fields in declaration order.
        public final StructLayout penTouch;
        /// Native penButton fields in declaration order.
        public final StructLayout penButton;
        /// Native user fields in declaration order.
        public final StructLayout user;
        /// Native editing fields in declaration order.
        public final StructLayout editing;
        /// Native input fields in declaration order.
        public final StructLayout input;
        /// Native drop fields in declaration order.
        public final StructLayout drop;
        /// Native gamepadAxis fields in declaration order.
        public final StructLayout gamepadAxis;
        /// Native gamepadButton fields in declaration order.
        public final StructLayout gamepadButton;
        /// Native rect fields in declaration order.
        public final StructLayout rect;
        /// Native fRect fields in declaration order.
        public final StructLayout fRect;
        /// Native point fields in declaration order.
        public final StructLayout point;
        /// Native surface fields in declaration order.
        public final StructLayout surface;
        /// Native dialogFileFilter fields in declaration order.
        public final StructLayout dialogFileFilter;
        /// Native displayMode fields in declaration order.
        public final StructLayout displayMode;

        /// Builds Windows x86, SysV i386 or 64-bit field offsets and tail padding.
        public LayoutModel(int bytes, int wideAlignment) {
            if ((bytes != 4 && bytes != 8) || (wideAlignment != 4 && wideAlignment != 8)) {
                throw new IllegalArgumentException("Unsupported C ABI");
            }
            pointerBytes = bytes;
            ValueLayout pointer = bytes == ADDRESS.byteSize() ? ADDRESS : bytes == 4 ? JAVA_INT : JAVA_LONG;
            var wide = JAVA_LONG.withByteAlignment(wideAlignment);
            window = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("data1"), JAVA_INT.withName("data2"));
            keyboard = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("scancode"),
                    JAVA_INT.withName("key"), JAVA_SHORT.withName("mod"), JAVA_SHORT.withName("raw"),
                    JAVA_BYTE.withName("down"), JAVA_BYTE.withName("repeat"));
            motion = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("state"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"), JAVA_FLOAT.withName("xrel"),
                    JAVA_FLOAT.withName("yrel"));
            button = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_BYTE.withName("button"),
                    JAVA_BYTE.withName("down"), JAVA_BYTE.withName("clicks"), JAVA_BYTE.withName("padding"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"));
            wheel = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_FLOAT.withName("x"),
                    JAVA_FLOAT.withName("y"), JAVA_INT.withName("direction"), JAVA_FLOAT.withName("mouse_x"),
                    JAVA_FLOAT.withName("mouse_y"), JAVA_INT.withName("integer_x"), JAVA_INT.withName("integer_y"));
            finger = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    wide.withName("touchID"), wide.withName("fingerID"), JAVA_FLOAT.withName("x"),
                    JAVA_FLOAT.withName("y"), JAVA_FLOAT.withName("dx"), JAVA_FLOAT.withName("dy"),
                    JAVA_FLOAT.withName("pressure"), JAVA_INT.withName("windowID"));
            penProximity = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"));
            penMotion = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("pen_state"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"));
            penAxis = struct(JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("pen_state"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"), JAVA_INT.withName("axis"), JAVA_FLOAT.withName("value"));
            penTouch = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("pen_state"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"), JAVA_BYTE.withName("eraser"),
                    JAVA_BYTE.withName("down"));
            penButton = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("which"), JAVA_INT.withName("pen_state"),
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"), JAVA_BYTE.withName("button"),
                    JAVA_BYTE.withName("down"));
            user = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_INT.withName("code"), pointer.withName("data1"),
                    pointer.withName("data2"));
            editing = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), pointer.withName("text"), JAVA_INT.withName("start"),
                    JAVA_INT.withName("length"));
            input = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), pointer.withName("text"));
            drop = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("windowID"), JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"),
                    pointer.withName("source"), pointer.withName("data"));
            gamepadAxis = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("which"), JAVA_BYTE.withName("axis"), JAVA_BYTE.withName("padding1"),
                    JAVA_BYTE.withName("padding2"), JAVA_BYTE.withName("padding3"), JAVA_SHORT.withName("value"),
                    JAVA_SHORT.withName("padding4"));
            gamepadButton = struct(
                    JAVA_INT.withName("type"), JAVA_INT.withName("reserved"), wide.withName("timestamp"),
                    JAVA_INT.withName("which"), JAVA_BYTE.withName("button"), JAVA_BYTE.withName("down"),
                    JAVA_BYTE.withName("padding1"), JAVA_BYTE.withName("padding2"));
            rect = struct(
                    JAVA_INT.withName("x"), JAVA_INT.withName("y"), JAVA_INT.withName("w"),
                    JAVA_INT.withName("h"));
            fRect = struct(
                    JAVA_FLOAT.withName("x"), JAVA_FLOAT.withName("y"), JAVA_FLOAT.withName("w"),
                    JAVA_FLOAT.withName("h"));
            point = struct(
                    JAVA_INT.withName("x"), JAVA_INT.withName("y"));
            surface = struct(
                    JAVA_INT.withName("flags"), JAVA_INT.withName("format"), JAVA_INT.withName("w"),
                    JAVA_INT.withName("h"), JAVA_INT.withName("pitch"), pointer.withName("pixels"),
                    JAVA_INT.withName("refcount"), pointer.withName("reserved"));
            dialogFileFilter = struct(
                    pointer.withName("name"), pointer.withName("pattern"));
            displayMode = struct(
                    JAVA_INT.withName("displayID"), JAVA_INT.withName("format"), JAVA_INT.withName("w"),
                    JAVA_INT.withName("h"), JAVA_FLOAT.withName("pixel_density"), JAVA_FLOAT.withName("refresh_rate"),
                    JAVA_INT.withName("refresh_rate_numerator"), JAVA_INT.withName("refresh_rate_denominator"), pointer.withName("internal"));
        }
    }

    /// Adds explicit C member and trailing padding.
    private static StructLayout struct(MemoryLayout... members) {
        var layouts = new ArrayList<MemoryLayout>();
        long offset = 0, alignment = 1;
        for (var member : members) {
            long a = member.byteAlignment();
            alignment = Math.max(alignment, a);
            long padding = -offset & (a - 1);
            if (padding != 0) layouts.add(MemoryLayout.paddingLayout(padding));
            layouts.add(member);
            offset += padding + member.byteSize();
        }
        long tail = -offset & (alignment - 1);
        if (tail != 0) layouts.add(MemoryLayout.paddingLayout(tail));
        return MemoryLayout.structLayout(layouts.toArray(MemoryLayout[]::new));
    }

    /// Byte offset of a named member.
    public static long offset(StructLayout layout, String field) {
        return layout.byteOffset(MemoryLayout.PathElement.groupElement(field));
    }

    /// Writes a logical or pixel rectangle to a caller-owned SDL_Rect.
    static MemorySegment rect(Arena arena, int x, int y, int width, int height) {
        return arena.allocateFrom(JAVA_INT, x, y, width, height);
    }

    /// Resolves the pointer field in a text event.
    static String text(MemorySegment event) {
        return Sdl3Bindings.string(event.get(ADDRESS, offset(NATIVE.input, "text")));
    }
}
