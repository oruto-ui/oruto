package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One Wayland display and its default event queue.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class WaylandHost implements XDGDisplay {
    /// Published desktop geometry.
    private final org.glavo.oruto.platform.xdg.internal.XDGDisplays topology = new org.glavo.oruto.platform.xdg.internal.XDGDisplays();

    /// Optional callback receiving Wayland `wl_keyboard::repeat_info(rate, delay)` updates.
    private @Nullable java.util.function.BiConsumer<Integer, Integer> keyboardRepeatListener;

    /// Installs or clears the observer receiving `wl_keyboard::repeat_info(rate, delay)` events.
    public void setKeyboardRepeatListener(@Nullable java.util.function.BiConsumer<Integer, Integer> listener) {
        keyboardRepeatListener = listener;
    }

    /// Delivers `wl_keyboard::repeat_info(rate, delay)` to the installed listener, if any.
    void onKeyboardRepeatInfo(int ratePerSecond, int delayMillis) {
        if (keyboardRepeatListener != null) keyboardRepeatListener.accept(ratePerSecond, delayMillis);
    }

    /// Current output snapshot.
    @Override public org.glavo.oruto.platform.xdg.internal.XDGDisplays topology() { return topology; }

    /// Current blur capability advertised by the background effect manager.
    boolean blurAvailable;
    /// Event payload borrowed until the callback returns.
    @NotNullByDefault
    interface Listener {
        /// Delivers one message with native wl_argument slots.
        void event(int opcode, MemorySegment args);
    }

    /// Protocol entry points.
    private static final @Unmodifiable Map<String, String> CLIENT = Map.ofEntries(
            Map.entry("wl_display_connect", "pp"), Map.entry("wl_display_disconnect", "vp"),
            Map.entry("wl_display_get_fd", "ip"), Map.entry("wl_display_roundtrip", "ip"),
            Map.entry("wl_display_prepare_read", "ip"), Map.entry("wl_display_cancel_read", "vp"),
            Map.entry("wl_display_read_events", "ip"), Map.entry("wl_display_dispatch_pending", "ip"),
            Map.entry("wl_display_flush", "ip"), Map.entry("wl_proxy_marshal_array_flags", "ppipiip"),
            Map.entry("wl_proxy_destroy", "vp"), Map.entry("wl_proxy_add_dispatcher", "ipppp"));
    /// Memory and transfer functions.
    private static final @Unmodifiable Map<String, String> LIBC = Map.ofEntries(
            Map.entry("memfd_create", "ipi"), Map.entry("shm_open", "ipii"), Map.entry("shm_unlink", "ip"),
            Map.entry("ftruncate", "iil"), Map.entry("mmap", "ppliiil"), Map.entry("munmap", "ipl"),
            Map.entry("pipe", "ip"), Map.entry("close", "ii"), Map.entry("read", "lipl"),
            Map.entry("write", "lipl"), Map.entry("poll", "ipli"), Map.entry("fcntl", "iiii"));

    /// All downcalls for native image.
    public static @Unmodifiable Map<String, String> signatures() {
        var signatures = new HashMap<>(CLIENT);
        signatures.putAll(LIBC);
        return Map.copyOf(signatures);
    }

    /// Dispatcher ABI shared by every proxy.
    public static @Unmodifiable List<String> upcalls() { return List.of("ippipp"); }

    /// Shared lifetime for the callback and libraries.
    private final Arena arena = Arena.ofShared();
    /// Event writer.
    final XDGEventLoop loop;
    /// Client ABI.
    private final XDGCall client;
    /// File descriptor operations.
    final XDGCall libc;
    /// Transfer workers joined before unloading libc.
    final ExecutorService transfers = Executors.newVirtualThreadPerTaskExecutor();
    /// Object descriptors.
    private final WaylandProtocolDefs defs = new WaylandProtocolDefs(arena);
    /// Shared dispatcher stub.
    private final MemorySegment stub;
    /// Native connection.
    final MemorySegment display;
    /// Global objects.
    private final Map<String, MemorySegment> globals = new HashMap<>();
    /// Proxy addresses and negotiated versions.
    private final Map<Long, Integer> versions = new HashMap<>();
    /// Event routing.
    private final Map<Long, Listener> listeners = new HashMap<>();
    /// Window and popup identities.
    final Map<Long, WaylandSurface> surfaces = new LinkedHashMap<>();
    /// Live output proxies keyed by global name.
    private final Map<Integer,MemorySegment> monitors = new HashMap<>();
    /// Live `WaylandOutput` accumulators keyed by global name.
    private final Map<Integer,WaylandOutput> outputStates = new HashMap<>();
    /// Optional `wp_color_management_output_v1` proxies keyed by output global name.
    private final Map<Integer,MemorySegment> colorOutputs = new HashMap<>();
    /// Complete geometry through the last wl_output.done.
    private final Map<Integer,org.glavo.oruto.spi.host.DisplayInfo> descriptions = new LinkedHashMap<>();

    /// Integer output scales.
    final Map<Long, Integer> outputs = new HashMap<>();
    /// Input devices.
    final WaylandSeat seat;
    /// Clipboard and drag transfers.
    final WaylandDataDevice data;
    /// Shutdown signal for pipe readers.
    volatile boolean closing;

    /// Negotiates the shell before accepting any windows.
    public WaylandHost(XDGEventLoop loop) {
        this.loop = loop;
        MemorySegment connected = NULL;
        try {
            client = XDGCall.loadAny(arena, java.util.List.of("libwayland-client.so.0", "libwayland-client.so"), CLIENT);
            libc = XDGCall.libc(LIBC);
            var abi = XDGCall.descriptor("ippipp");
            var target = MethodHandles.lookup().findVirtual(WaylandHost.class, "route", abi.toMethodType());
            stub = Linker.nativeLinker().upcallStub(target.bindTo(this), abi, arena);
            connected = client.p("wl_display_connect", NULL);
            if (connected.address() == 0) throw new IllegalStateException("Cannot connect to Wayland");
            display = connected;
            versions.put(display.address(), 1);
            var registry = create(display, 1, "wl_registry");
            listen(registry, (op, args) -> {
                if (op == 0) bind(registry, number(args, 0), string(args, 1), number(args, 2));
                else if (op == 1) {
                    int id = number(args,0);
                    @Nullable var output = monitors.remove(id);
                    if (output != null) {
                        @Nullable var cmOutput = colorOutputs.remove(id);
                        if (cmOutput != null) destroy(cmOutput, 0);
                        outputStates.remove(id);
                        outputs.remove(output.address());
                        if (version(output) >= 3) destroy(output,0);
                        descriptions.remove(id);
                        topology.update(descriptions.values());
                        for (var surface : List.copyOf(surfaces.values())) surface.rescale();
                    }
                }
            });
            sync();
            for (String name : List.of("wl_compositor", "xdg_wm_base", "wl_shm")) {
                if (global(name).address() == 0) throw new IllegalStateException("Missing " + name);
            }
            seat = new WaylandSeat(this);
            data = new WaylandDataDevice(this);
            sync();
        } catch (Throwable failure) {
            if (connected.address() != 0) disconnect(connected);
            transfers.close();
            arena.close();
            throw new IllegalStateException("Cannot initialize Wayland", failure);
        }
    }

    /// Binds supported versions only.
    private void bind(MemorySegment registry, int id, String name, int available) {
        int max = switch (name) {
            case "wl_compositor" -> 6;
            case "wl_subcompositor" -> 1;
            case "wl_seat" -> 7;
            case "xdg_wm_base", "wl_data_device_manager" -> 3;
            case "wl_output" -> 4;
            case "ext_background_effect_manager_v1", "wl_shm", "wp_fractional_scale_manager_v1", "wp_viewporter",
                    "zwp_text_input_manager_v3", "wp_cursor_shape_manager_v1", "zxdg_decoration_manager_v1",
                    "zwp_relative_pointer_manager_v1", "zwp_pointer_constraints_v1",
                    "zwp_idle_inhibit_manager_v1", "xdg_activation_v1", "wp_color_manager_v1",
                    XDGWindowPolicy.XDG_DIALOG_GLOBAL,
                    WaylandPrimarySelection.GLOBAL_NAME -> 1;
            default -> 0;
        };
        if (max == 0 || globals.containsKey(name)) return;
        int version = Math.min(max, available);
        var proxy = send(registry, 0, name, version, 0, id, name, version, NULL);
        if (name.equals("wl_output")) {
            monitors.put(id,proxy);
            outputs.put(proxy.address(), 1);
            var output = new WaylandOutput(id);
            outputStates.put(id, output);
            listen(proxy, (op, a) -> {
                output.event(op,a);
                if (op == 2 || version == 1 && op == 1) {
                    publishOutput(id, output);
                }
                if (op == 3) {
                    outputs.put(proxy.address(), number(a, 0));
                    for (var surface : List.copyOf(surfaces.values())) surface.rescale();
                }
            });
            attachColorOutput(id, proxy);
        } else {
            globals.put(name, proxy);
            if (name.equals("ext_background_effect_manager_v1"))
                listen(proxy, (op, a) -> blurAvailable = (number(a, 0) & 1) != 0);
            if (name.equals("xdg_wm_base")) listen(proxy, (op, a) -> request(proxy, 3, number(a, 0)));
            if (name.equals("wp_color_manager_v1")) {
                listen(proxy, (_, _) -> {});
                for (var entry : monitors.entrySet()) {
                    attachColorOutput(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    /// Publishes an updated [WaylandOutput] snapshot to topology listeners and open surfaces.
    private void publishOutput(int id, WaylandOutput output) {
        @Nullable var info = output.info();
        if (info != null) {
            descriptions.put(id, info);
            topology.update(descriptions.values());
            for (var surface : List.copyOf(surfaces.values())) surface.refreshDisplayInterval();
        }
    }

    /// Attaches `wp_color_management_output_v1` to an output when the compositor advertises `wp_color_manager_v1`.
    private void attachColorOutput(int id, MemorySegment wlOutput) {
        MemorySegment manager = global("wp_color_manager_v1");
        if (manager.address() == 0 || colorOutputs.containsKey(id)) return;
        var cmOutput = create(manager, 1, "wp_color_management_output_v1", wlOutput);
        colorOutputs.put(id, cmOutput);
        listen(cmOutput, (op, _) -> {
            if (op == 0) queryOutputColor(id, cmOutput); // image_description_changed
        });
        queryOutputColor(id, cmOutput);
    }

    /// Requests the current image description for an output and updates gamut/headroom once ready.
    private void queryOutputColor(int id, MemorySegment cmOutput) {
        if (!colorOutputs.containsKey(id)) return;
        var desc = create(cmOutput, 1, "wp_image_description_v1");
        listen(desc, (op, _) -> {
            if (op == 0) {
                destroy(desc, 0); // failed
            } else if (op == 1) {
                var info = create(desc, 1, "wp_image_description_info_v1");
                int[] state = new int[4]; // primariesNamed, tfNamed, maxLum, refLum
                listen(info, (infoOp, a) -> {
                    switch (infoOp) {
                        case 3 -> state[0] = number(a, 0); // primaries_named
                        case 5 -> state[1] = number(a, 0); // tf_named
                        case 6 -> { // luminances(min_lum, max_lum, reference_lum)
                            state[2] = number(a, 1);
                            state[3] = number(a, 2);
                        }
                        case 0 -> { // done (destructor event: destroy proxy directly without request)
                            listeners.remove(info.address());
                            versions.remove(info.address());
                            client.v("wl_proxy_destroy", info);
                            destroy(desc, 0);
                            @Nullable var out = outputStates.get(id);
                            if (out != null) {
                                out.updateColorDescription(state[0], state[1], state[2], state[3]);
                                publishOutput(id, out);
                            }
                        }
                    }
                });
            }
        });
    }

    /// Returns the shortest frame interval across the supplied `wl_output` proxy handles.
    long frameIntervalNanosForOutputs(Set<Long> outputProxies) {
        long best = Long.MAX_VALUE;
        for (var entry : monitors.entrySet()) {
            if (!outputProxies.contains(entry.getValue().address())) continue;
            @Nullable var info = descriptions.get(entry.getKey());
            if (info != null) best = Math.min(best, info.capabilities().frameIntervalNanos());
        }
        return best == Long.MAX_VALUE ? 16_666_667L : best;
    }

    /// Optional global or a null pointer.
    /// Lazily created optional Wayland primary selection handler.
    private @Nullable WaylandPrimarySelection primarySelection;

    /// Returns the Wayland primary selection handler, or {@code null} when the compositor lacks the global.
    public @Nullable WaylandPrimarySelection primarySelection() {
        var manager = global(WaylandPrimarySelection.GLOBAL_NAME);
        var seatProxy = global("wl_seat");
        if (manager.address() == 0 || seatProxy.address() == 0) return null;
        if (primarySelection == null) {
            primarySelection = new WaylandPrimarySelection(this, manager, seatProxy);
        }
        return primarySelection;
    }

    MemorySegment global(String name) { return globals.getOrDefault(name, NULL); }

    /// Protocol version inherited by new child proxies.
    int version(MemorySegment proxy) { return versions.getOrDefault(proxy.address(), 1); }

    /// Reads a signed or unsigned integer argument.
    static int number(MemorySegment args, int index) { return args.get(JAVA_INT, index * 8L); }

    /// Reads an object argument.
    static MemorySegment object(MemorySegment args, int index) { return args.getAtIndex(ADDRESS, index); }

    /// Reads a non-null protocol string.
    static String string(MemorySegment args, int index) {
        return object(args, index).reinterpret(Integer.MAX_VALUE).getString(0);
    }

    /// Handles all callbacks without unwinding through native frames.
    private int route(MemorySegment impl, MemorySegment target, int opcode, MemorySegment message, MemorySegment args) {
        try {
            @Nullable var listener = listeners.get(target.address());
            if (listener != null) listener.event(opcode, args.address() == 0 ? NULL : args.reinterpret(8 * 16));
        } catch (Throwable error) {
            try { loop.report(error); } catch (Throwable ignored) { /* Native boundary. */ }
        }
        return 0;
    }

    /// Associates a dispatcher with a newly constructed proxy.
    void listen(MemorySegment proxy, Listener listener) {
        versions.putIfAbsent(proxy.address(), 1);
        if (listeners.put(proxy.address(), listener) == null) {
            check(client.i("wl_proxy_add_dispatcher", proxy, stub, stub, NULL));
        }
    }

    /// Constructs a proxy with new_id as the first argument.
    MemorySegment create(MemorySegment owner, int op, String type, Object... args) {
        Object[] slots = new Object[args.length + 1];
        slots[0] = NULL;
        System.arraycopy(args, 0, slots, 1, args.length);
        return send(owner, op, type, version(owner), 0, slots);
    }

    /// Marshals a request without a return proxy.
    void request(MemorySegment owner, int op, Object... args) {
        send(owner, op, "", version(owner), 0, args);
    }

    /// Sends the destructor and invalidates the local listener.
    void destroy(MemorySegment owner, int op) {
        if (owner.address() == 0) return;
        listeners.remove(owner.address());
        send(owner, op, "", version(owner), 1);
        versions.remove(owner.address());
    }

    /// Uses wl_argument slots on both AArch64 and x86-64.
    private MemorySegment send(MemorySegment owner, int opcode, String type, int version, int flags, Object... args) {
        try (var scratch = Arena.ofConfined()) {
            var slots = scratch.allocate(8L * Math.max(1, args.length), 8);
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case Integer n -> slots.set(JAVA_INT, 8L * i, n);
                    case MemorySegment p -> slots.setAtIndex(ADDRESS, i, p);
                    case String s -> slots.setAtIndex(ADDRESS, i, scratch.allocateFrom(s));
                    default -> throw new IllegalArgumentException("Invalid Wayland argument");
                }
            }
            var proxy = client.p("wl_proxy_marshal_array_flags", owner, opcode,
                    type.isEmpty() ? NULL : defs.address(type), version, flags, slots);
            if (!type.isEmpty()) {
                if (proxy.address() == 0) throw new IllegalStateException("Cannot create " + type);
                versions.put(proxy.address(), version);
            }
            return proxy;
        }
    }

    /// Converts negative results to display failure.
    private static void check(int result) {
        if (result < 0) throw new IllegalStateException("Wayland display failure");
    }

    /// Synchronizes the initial configuration before creating a swapchain.
    void sync() { check(client.i("wl_display_roundtrip", display)); }

    /// Top-level xdg surface.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        return new WaylandWindowSurface(this, descriptor);
    }

    /// Display poll descriptor.
    @Override public int fd() { return client.i("wl_display_get_fd", display); }

    /// Drains the queue before entering the read section.
    @Override public boolean prepare() {
        while (client.i("wl_display_prepare_read", display) != 0) check(client.i("wl_display_dispatch_pending", display));
        if (client.i("wl_display_flush", display) >= 0) return false;
        if (XDGCall.errno() == (XDGCall.bsd() ? 35 : 11)) return true;
        client.v("wl_display_cancel_read", display);
        throw new IllegalStateException("Wayland flush failed");
    }

    /// Always pairs prepare_read with either read_events or cancel_read.
    @Override public void dispatch(boolean readable, boolean writable) {
        if (readable) check(client.i("wl_display_read_events", display));
        else client.v("wl_display_cancel_read", display);
        check(client.i("wl_display_dispatch_pending", display));
    }

    /// Publishes the current selection.
    @Override public void write(DataTransfer value) { data.write(value); }
    /// Receives asynchronous selection data.
    @Override public CompletableFuture<DataTransfer> readAsync() { return data.readAsync(); }
    /// Enumerates offered MIME types lazily without opening transfer pipes eagerly.
    @Override public CompletableFuture<org.glavo.oruto.spi.clipboard.AsyncDataTransfer> readItemsAsync() { return data.readItemsAsync(); }
    /// Tests the current offer.
    @Override public boolean hasFormat(String mime) { return data.hasFormat(mime); }

    /// Destroys retained registry proxies before dropping the display.
    private void disconnect(MemorySegment connection) {
        for (long proxy : versions.keySet()) {
            if (proxy != connection.address()) client.v("wl_proxy_destroy", MemorySegment.ofAddress(proxy));
        }
        client.v("wl_display_disconnect", connection);
    }

    /// Stops transfers before releasing protocol memory.
    @Override public void close() {
        data.setChangeListener(null);
        closing = true;
        @Nullable RuntimeException first = null;
        try (arena) {
            try {
                for (var surface : List.copyOf(surfaces.values()).reversed()) {
                    try {
                        surface.close();
                    } catch (RuntimeException failure) {
                        if (first == null) first = failure;
                        else first.addSuppressed(failure);
                    }
                }
            } finally {
                try (transfers; seat) {
                    disconnect(display);
                }
            }
        }
        if (first != null) throw first;
    }

    /// Observes changes from the native selection owner.
    @Override public void setChangeListener(@Nullable Runnable listener) { data.setChangeListener(listener); }

    /// Inhibit idle while a visible top-level is active.
    boolean inhibitIdle;

    /// Returns false when the caller should try the session bus instead.
    public boolean inhibit(boolean enabled) {
        if (global("zwp_idle_inhibit_manager_v1").address() == 0) return false;
        inhibitIdle = enabled;
        for (var item : surfaces.values()) {
            if (item instanceof WaylandWindowSurface window) window.refreshInhibitor();
        }
        return true;
    }
}
