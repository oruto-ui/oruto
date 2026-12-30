package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Typed LP64 bindings. Descriptor inspection never loads a native library.
@NotNullByDefault
public enum KMSCall {
    /// open entry point.
    open(Library.C, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT)),
    /// close entry point.
    close(Library.C, FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
    /// read entry point.
    read(Library.C, FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG)),
    /// write entry point.
    write(Library.C, FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG)),
    /// pipe entry point.
    pipe(Library.C, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// fcntl entry point.
    fcntl(Library.C, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)),
    /// poll entry point.
    poll(Library.C, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT)),
    /// Optional Linux inotify_init1 entry point.
    inotify_init1(Library.C, FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
    /// Optional Linux inotify_add_watch entry point.
    inotify_add_watch(Library.C, FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT)),
    /// ioctl entry point.
    ioctl(Library.C, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS)),
    /// mmap entry point.
    mmap(Library.C, FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG)),
    /// munmap entry point.
    munmap(Library.C, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG)),
    /// drmModeGetResources entry point.
    drmModeGetResources(Library.DRM, FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    /// drmModeFreeResources entry point.
    drmModeFreeResources(Library.DRM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// drmModeGetConnector entry point.
    drmModeGetConnector(Library.DRM, FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT)),
    /// drmModeFreeConnector entry point.
    drmModeFreeConnector(Library.DRM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// Optional drmModeGetProperty entry point.
    drmModeGetProperty(Library.DRM, FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT)),
    /// Optional drmModeFreeProperty entry point.
    drmModeFreeProperty(Library.DRM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// drmModeGetEncoder entry point.
    drmModeGetEncoder(Library.DRM, FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT)),
    /// drmModeFreeEncoder entry point.
    drmModeFreeEncoder(Library.DRM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// drmModeGetCrtc entry point.
    drmModeGetCrtc(Library.DRM, FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT)),
    /// drmModeFreeCrtc entry point.
    drmModeFreeCrtc(Library.DRM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// drmModeSetCrtc entry point.
    drmModeSetCrtc(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS)),
    /// drmModeAddFB entry point.
    drmModeAddFB(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_BYTE, JAVA_BYTE, JAVA_INT, JAVA_INT, ADDRESS)),
    /// drmModeRmFB entry point.
    drmModeRmFB(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT)),
    /// drmModePageFlip entry point.
    drmModePageFlip(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS)),
    /// drmHandleEvent entry point.
    drmHandleEvent(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS)),
    /// drmModeSetCursor entry point.
    drmModeSetCursor(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)),
    /// drmModeMoveCursor entry point.
    drmModeMoveCursor(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)),
    /// drmSetMaster entry point.
    drmSetMaster(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
    /// drmDropMaster entry point.
    drmDropMaster(Library.DRM, FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
    /// gbm_create_device entry point.
    gbm_create_device(Library.GBM, FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    /// gbm_device_destroy entry point.
    gbm_device_destroy(Library.GBM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// gbm_surface_create entry point.
    gbm_surface_create(Library.GBM, FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)),
    /// gbm_surface_destroy entry point.
    gbm_surface_destroy(Library.GBM, FunctionDescriptor.ofVoid(ADDRESS)),
    /// gbm_surface_lock_front_buffer entry point.
    gbm_surface_lock_front_buffer(Library.GBM, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// gbm_surface_release_buffer entry point.
    gbm_surface_release_buffer(Library.GBM, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS)),
    /// gbm_bo_get_width entry point.
    gbm_bo_get_width(Library.GBM, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// gbm_bo_get_height entry point.
    gbm_bo_get_height(Library.GBM, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// gbm_bo_get_stride entry point.
    gbm_bo_get_stride(Library.GBM, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// gbm_bo_get_handle entry point.
    gbm_bo_get_handle(Library.GBM, FunctionDescriptor.of(MemoryLayout.structLayout(JAVA_LONG), ADDRESS)),
    /// libseat_open_seat entry point.
    libseat_open_seat(Library.SEAT, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)),
    /// libseat_close_seat entry point.
    libseat_close_seat(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libseat_disable_seat entry point.
    libseat_disable_seat(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libseat_get_fd entry point.
    libseat_get_fd(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libseat_dispatch entry point.
    libseat_dispatch(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
    /// libseat_open_device entry point.
    libseat_open_device(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS)),
    /// libseat_close_device entry point.
    libseat_close_device(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
    /// libseat_switch_session entry point.
    libseat_switch_session(Library.SEAT, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
    /// libinput_path_create_context entry point.
    libinput_path_create_context(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)),
    /// libinput_path_add_device entry point.
    libinput_path_add_device(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)),
    /// Optional libinput_path_remove_device entry point.
    libinput_path_remove_device(Library.INPUT, FunctionDescriptor.ofVoid(ADDRESS)),
    /// libinput_unref entry point.
    libinput_unref(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// libinput_suspend entry point.
    libinput_suspend(Library.INPUT, FunctionDescriptor.ofVoid(ADDRESS)),
    /// libinput_resume entry point.
    libinput_resume(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_get_fd entry point.
    libinput_get_fd(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_dispatch entry point.
    libinput_dispatch(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_get_event entry point.
    libinput_get_event(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// libinput_event_destroy entry point.
    libinput_event_destroy(Library.INPUT, FunctionDescriptor.ofVoid(ADDRESS)),
    /// libinput_event_get_type entry point.
    libinput_event_get_type(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_get_keyboard_event entry point.
    libinput_event_get_keyboard_event(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// libinput_event_keyboard_get_key entry point.
    libinput_event_keyboard_get_key(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_keyboard_get_key_state entry point.
    libinput_event_keyboard_get_key_state(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_get_pointer_event entry point.
    libinput_event_get_pointer_event(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// libinput_event_pointer_get_dx entry point.
    libinput_event_pointer_get_dx(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS)),
    /// libinput_event_pointer_get_dy entry point.
    libinput_event_pointer_get_dy(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS)),
    /// libinput_event_pointer_get_absolute_x_transformed entry point.
    libinput_event_pointer_get_absolute_x_transformed(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_INT)),
    /// libinput_event_pointer_get_absolute_y_transformed entry point.
    libinput_event_pointer_get_absolute_y_transformed(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_INT)),
    /// libinput_event_pointer_get_button entry point.
    libinput_event_pointer_get_button(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_pointer_get_button_state entry point.
    libinput_event_pointer_get_button_state(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_pointer_has_axis entry point.
    libinput_event_pointer_has_axis(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
    /// Optional legacy axis source.
    libinput_event_pointer_get_axis_source(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_pointer_get_axis_value entry point.
    libinput_event_pointer_get_axis_value(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_INT)),
    /// libinput_event_get_touch_event entry point.
    libinput_event_get_touch_event(Library.INPUT, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// libinput_event_touch_get_seat_slot entry point.
    libinput_event_touch_get_seat_slot(Library.INPUT, FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    /// libinput_event_touch_get_x_transformed entry point.
    libinput_event_touch_get_x_transformed(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_INT)),
    /// libinput_event_touch_get_y_transformed entry point.
    libinput_event_touch_get_y_transformed(Library.INPUT, FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, JAVA_INT)),
    /// xkb_context_new entry point.
    xkb_context_new(Library.XKB, FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    /// xkb_keymap_new_from_names entry point.
    xkb_keymap_new_from_names(Library.XKB, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT)),
    /// xkb_state_new entry point.
    xkb_state_new(Library.XKB, FunctionDescriptor.of(ADDRESS, ADDRESS)),
    /// xkb_state_update_key entry point.
    xkb_state_update_key(Library.XKB, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT)),
    /// xkb_state_key_get_utf8 entry point.
    xkb_state_key_get_utf8(Library.XKB, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_LONG)),
    /// xkb_state_key_get_one_sym entry point.
    xkb_state_key_get_one_sym(Library.XKB, FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
    /// xkb_state_mod_name_is_active entry point.
    xkb_state_mod_name_is_active(Library.XKB, FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT)),
    /// xkb_context_unref entry point.
    xkb_context_unref(Library.XKB, FunctionDescriptor.ofVoid(ADDRESS)),
    /// xkb_keymap_unref entry point.
    xkb_keymap_unref(Library.XKB, FunctionDescriptor.ofVoid(ADDRESS)),
    /// xkb_state_unref entry point.
    xkb_state_unref(Library.XKB, FunctionDescriptor.ofVoid(ADDRESS));

    /// Native dependencies grouped by feature.
    @NotNullByDefault
    enum Library {
        /// Default C runtime.
        C(""),
        /// Kernel mode setting.
        DRM("libdrm.so.2"),
        /// Hardware scanout.
        GBM("libgbm.so.1"),
        /// Session broker.
        SEAT("libseat.so.1"),
        /// Input event decoding.
        INPUT("libinput.so.10"),
        /// Keyboard translation.
        XKB("libxkbcommon.so.0");

        /// Dynamic library name.
        final String soname;

        /// Records the library name without loading it.
        Library(String soname) { this.soname = soname; }

        /// Whether the entire feature can be used.
        boolean available() { return Native.handles.containsKey(this); }

        /// Discards incomplete implementations as a unit.
        private @Unmodifiable Map<KMSCall, MethodHandle> bind(Linker linker) {
            try {
                var symbols = this == C ? linker.defaultLookup() : SymbolLookup.libraryLookup(soname, Arena.global());
                var result = new EnumMap<KMSCall, MethodHandle>(KMSCall.class);
                for (var call : KMSCall.values()) {
                    if (call.library != this) continue;
                    var address = symbols.find(call.name());
                    if (address.isEmpty() && call.optional()) continue;
                    if (address.isEmpty()) return Map.of();
                    var descriptor = call == poll && KMSOperatingSystem.current() == KMSOperatingSystem.FREEBSD ? BSD_POLL : call.descriptor;
                    var handle = call.variadic()
                            ? linker.downcallHandle(address.get(), descriptor, Linker.Option.firstVariadicArg(2))
                            : call == poll ? linker.downcallHandle(address.get(), descriptor, Linker.Option.captureCallState("errno"))
                            : linker.downcallHandle(address.get(), descriptor);
                    result.put(call, handle);
                }
                return Map.copyOf(result);
            } catch (IllegalArgumentException | LinkageError unavailable) {
                return Map.of();
            }
        }
    }

    /// Native bindings initialized only on supported hosts.
    @NotNullByDefault
    private static final class Native {
        /// Tables for available libraries.
        static final @Unmodifiable Map<Library, @Unmodifiable Map<KMSCall, MethodHandle>> handles = load();

        /// Loads optional stacks independently.
        static @Unmodifiable Map<Library, @Unmodifiable Map<KMSCall, MethodHandle>> load() {
            var result = new EnumMap<Library, Map<KMSCall, MethodHandle>>(Library.class);
            for (var library : Library.values()) {
                var bindings = library.bind(Linker.nativeLinker());
                if (!bindings.isEmpty()) result.put(library, bindings);
            }
            return Map.copyOf(result);
        }
    }

    /// FreeBSD nfds_t is unsigned int.
    private static final FunctionDescriptor BSD_POLL = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT);
    /// Flip callback with vblank timestamp and cookie.
    static final FunctionDescriptor FLIP = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS);
    /// Seat state notification.
    static final FunctionDescriptor SEAT_EVENT = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
    /// Restricted input device open callback.
    static final FunctionDescriptor OPEN = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);
    /// Restricted input device close callback.
    static final FunctionDescriptor CLOSE = FunctionDescriptor.ofVoid(JAVA_INT, ADDRESS);
    /// Owning library.
    private final Library library;
    /// Linux or common signature.
    private final FunctionDescriptor descriptor;

    /// Declares the ABI independently of library availability.
    KMSCall(Library library, FunctionDescriptor descriptor) {
        this.library = library;
        this.descriptor = descriptor;
    }

    /// Whether the loaded library provides this optional symbol.
    boolean bound() {
        return Native.handles.getOrDefault(library, Map.of()).containsKey(this);
    }

    /// Whether direct display access can be attempted.
    public static boolean available() {
        return KMSOperatingSystem.current() != null && Library.C.available() && Library.DRM.available();
    }

    /// libc varargs begin after two fixed arguments.
    private boolean variadic() { return this == open || this == fcntl || this == ioctl; }

    /// Binds a guarded callback to its owning session.
    static MemorySegment callback(Arena arena, MethodHandles.Lookup lookup, Object owner, String name,
                                  FunctionDescriptor descriptor) {
        try {
            var method = lookup.findVirtual(lookup.lookupClass(), name, descriptor.toMethodType());
            return Linker.nativeLinker().upcallStub(method.bindTo(owner), descriptor, arena);
        } catch (NoSuchMethodException | IllegalAccessException failure) {
            throw new AssertionError(failure);
        }
    }

    /// Resolves a handle from a complete binding table.
    private MethodHandle handle() {
        return Native.handles.get(library).get(this);
    }

    /// Restarts interrupted waits and returns false only on timeout.
    static boolean waitReadable(MemorySegment state, MemorySegment descriptors, int count, int timeout) {
        try {
            while (true) {
                int ready = KMSOperatingSystem.current() == KMSOperatingSystem.FREEBSD
                        ? (int) poll.handle().invokeExact(state, descriptors, count, timeout)
                        : (int) poll.handle().invokeExact(state, descriptors, (long) count, timeout);
                if (ready >= 0) return ready > 0;
                int errno = state.get(JAVA_INT, Linker.Option.captureStateLayout().byteOffset(
                        MemoryLayout.PathElement.groupElement("errno")));
                if (errno != 4) throw new IllegalStateException("poll failed with errno " + errno);
            }
        } catch (Throwable failure) {
            throw new IllegalStateException("poll", failure);
        }
    }

    /// Whether this symbol may be absent on older libraries or non-Linux hosts without disabling the library.
    private boolean optional() {
        return this == libinput_event_pointer_get_axis_source
                || this == libinput_path_remove_device
                || this == inotify_init1
                || this == inotify_add_watch
                || this == drmModeGetProperty
                || this == drmModeFreeProperty;
    }

    /// Calls a function returning an integer.
    int result(int a0, MemorySegment a1, int a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, int a1, int a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0) {
        try {
            return (int) handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a byte count.
    long length(int a0, MemorySegment a1, long a2) {
        try {
            return (long) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0) {
        try {
            return (int) handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, long a1, MemorySegment a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(MemorySegment a0, long a1, int a2, int a3, int a4, long a5) {
        try {
            return (MemorySegment) handle().invokeExact(a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, long a1) {
        try {
            return (int) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(int a0) {
        try {
            return (MemorySegment) handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning no value.
    void run(MemorySegment a0) {
        try {
            handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(int a0, int a1) {
        try {
            return (MemorySegment) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2, int a3, int a4, MemorySegment a5, int a6, MemorySegment a7) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3, a4, a5, a6, a7);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2, byte a3, byte a4, int a5, int a6, MemorySegment a7) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3, a4, a5, a6, a7);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1) {
        try {
            return (int) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2, int a3, MemorySegment a4) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, MemorySegment a1) {
        try {
            return (int) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2, int a3, int a4) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(int a0, int a1, int a2, int a3) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(MemorySegment a0, int a1, int a2, int a3, int a4) {
        try {
            return (MemorySegment) handle().invokeExact(a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(MemorySegment a0) {
        try {
            return (MemorySegment) handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning no value.
    void run(MemorySegment a0, MemorySegment a1) {
        try {
            handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Exact native dispatch for the eight-byte GBM handle union.
    MemorySegment handleValue(SegmentAllocator allocator, MemorySegment a0) {
        try {
            return (MemorySegment) handle().invokeExact(allocator, a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, int a1) {
        try {
            return (int) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a coordinate.
    double decimal(MemorySegment a0) {
        try {
            return (double) handle().invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a coordinate.
    double decimal(MemorySegment a0, int a1) {
        try {
            return (double) handle().invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning a pointer.
    MemorySegment pointer(MemorySegment a0, MemorySegment a1, int a2) {
        try {
            return (MemorySegment) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, int a1, MemorySegment a2, long a3) {
        try {
            return (int) handle().invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Calls a function returning an integer.
    int result(MemorySegment a0, MemorySegment a1, int a2) {
        try {
            return (int) handle().invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Canonical manifest for both poll variants and all callback types.
    public static String metadata() {
        var down = new LinkedHashSet<String>();
        for (var call : values()) {
            String options = call.variadic() ? "\"firstVariadicArg\": 2"
                    : call == poll ? "\"captureCallState\": true" : "";
            down.add(entry(call.descriptor, options));
            if (call == poll) down.add(entry(BSD_POLL, options));
        }
        var up = List.of(FLIP, SEAT_EVENT, OPEN, CLOSE).stream().map(d -> entry(d, "")).toList();
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", down)
                + "\n    ],\n    \"upcalls\": [\n" + String.join(",\n", up) + "\n    ]\n  }\n}\n";
    }

    /// Renders a registered foreign signature.
    private static String entry(FunctionDescriptor descriptor, String options) {
        var parameters = descriptor.argumentLayouts().stream().map(KMSCall::type)
                .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
        return "      {\"returnType\": \"" + descriptor.returnLayout().map(KMSCall::type).orElse("void")
                + "\", \"parameterTypes\": [" + parameters + "]"
                + (options.isEmpty() ? "" : ", \"options\": {" + options + "}") + "}";
    }

    /// GraalVM ABI spelling of each supported layout.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "void*";
        if (layout.equals(JAVA_INT)) return "int";
        if (layout.equals(JAVA_BYTE)) return "char";
        if (layout.equals(JAVA_LONG)) return "long long";
        if (layout.equals(JAVA_DOUBLE)) return "double";
        if (layout.equals(MemoryLayout.structLayout(JAVA_LONG))) return "struct(long long)";
        throw new AssertionError(layout);
    }
}
