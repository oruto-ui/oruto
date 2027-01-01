package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.a11y.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.UIAInterface.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Lazy HWND fragment server. Native references survive disconnection until final Release.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class Win32UIA implements AccessibilityCapability, AutoCloseable {
    /// UIA_E_ELEMENTNOTAVAILABLE.
    private static final int UNAVAILABLE = 0x80040201;
    /// HRESULT for rejected actions.
    private static final int FAILED = 0x80004005;
    /// Maps every live COM interface pointer to its shared identity.
    private static final Map<Long, Peer> LIVE = new ConcurrentHashMap<>();

    /// Logical or virtual node identity.
    @NotNullByDefault
    private record Key(long id, int row) {}

    /// Native identity with an initial reference owned by this bridge.
    @NotNullByDefault
    private static final class Peer {
        /// The parent bridge is dropped at disconnect.
        volatile @Nullable Win32UIA owner;
        /// Stable semantic identity.
        final Key key;
        /// One count across all interfaces.
        final AtomicInteger refs = new AtomicInteger(1);
        /// Native memory is owned by the last reference.
        final Arena arena = Arena.ofShared();
        /// Fixed interfaces supported throughout this identity's lifetime.
        final Map<UIAInterface, MemorySegment> pointers = new EnumMap<>(UIAInterface.class);

        /// Exposes the patterns applicable to this node.
        Peer(Win32UIA owner, Key key, A11yRole role, boolean root) {
            this.owner = owner;
            this.key = key;
            add(SIMPLE);
            add(FRAGMENT);
            if (root) add(FRAGMENT_ROOT);
            if (key.row >= 0) add(VIRTUAL);
            switch (role) {
                case BUTTON, LINK, CHECKBOX, SWITCH, RADIO, TAB, COMBO_BOX, MENU_ITEM -> add(UIAInterface.BUTTON);
                case TEXT_FIELD -> add(EDIT);
                case SLIDER -> add(RANGE);
                case LIST -> add(ITEMS);
                default -> {}
            }
            for (var pointer : pointers.values()) LIVE.put(pointer.address(), this);
        }

        /// Installs a vtable pointer in a pointer-sized COM object.
        private void add(UIAInterface type) {
            pointers.put(type, arena.allocateFrom(ADDRESS, type.table));
        }

        /// Releases all native objects after UIA and all clients relinquish their references.
        int release() {
            int count = refs.decrementAndGet();
            if (count == 0) {
                for (var pointer : pointers.values()) LIVE.remove(pointer.address());
                arena.close();
            }
            return count;
        }

        /// Returns a new interface reference, null for unsupported patterns.
        int provide(UIAInterface type, MemorySegment out) {
            var value = pointers.getOrDefault(type == UNKNOWN ? SIMPLE : type, NULL);
            if (value.address() != 0) refs.incrementAndGet();
            out.set(ADDRESS, 0, value);
            return 0;
        }

        /// Disconnects without invalidating outstanding IUnknown references.
        void detach() {
            owner = null;
            try {
                if (UiaDisconnectProvider.available()) UiaDisconnectProvider.number(pointers.get(SIMPLE));
            } finally {
                release();
            }
        }
    }

    /// Window owning this fragment hierarchy.
    private final Win32Surface surface;
    /// Native identities materialized on demand.
    private final Map<Key, Peer> peers = new HashMap<>();
    /// Cross-thread upcalls awaiting the platform writer.
    private final Set<FutureTask<Integer>> pending = ConcurrentHashMap.newKeySet();
    /// Current source.
    private @Nullable AccessibilityBridgeHandler handler;
    /// Last reported keyboard focus.
    private @Nullable Long focus;
    /// Whether the subscription has started.
    private boolean attached;

    /// Associates accessibility with a single HWND.
    Win32UIA(Win32Surface surface) {
        this.surface = surface;
    }

    /// Replaces the semantic source, releasing the previous subscription.
    @Override
    public void setHandler(@Nullable AccessibilityBridgeHandler handler) {
        surface.loop.checkOwner();
        if (this.handler != handler) {
            close();
            this.handler = handler;
        }
    }

    /// Handles only UiaRootObjectId requests.
    long getObject(long wParam, long lParam) {
        if (handler == null || (int) lParam != -25) return 0;
        if (!attached) {
            handler.onClientAttached();
            attached = true;
        }
        long pointer = rootProvider();
        return pointer == 0 ? 0 : UiaReturnRawElementProvider.result(surface.hwnd, wParam, lParam,
                MemorySegment.ofAddress(pointer));
    }

    /// Borrowed simple provider for same-thread accessibility diagnostics.
    public long rootProvider() {
        surface.loop.checkOwner();
        @Nullable var root = attached && handler != null ? handler.root() : null;
        return root == null ? 0 : peer(root).pointers.get(SIMPLE).address();
    }

    /// Retrieves a semantic node's canonical provider.
    private Peer peer(A11yNodeSnapshot node) {
        return peers.computeIfAbsent(new Key(node.id(), -1), key ->
                new Peer(this, key, node.role(), handler != null && node.equals(handler.root())));
    }

    /// Announces layout and focus changes and disconnects retired nodes.
    @Override
    public void notifyTreeUpdated(long version, @Unmodifiable List<Long> changedIds, @Nullable Long focusedNodeId) {
        if (!attached || handler == null) return;
        for (var id : changedIds) {
            if (handler.node(id) == null) {
                @Nullable var old = peers.remove(new Key(id, -1));
                if (old != null) old.detach();
                retireRows(id);
            }
        }
        long root = rootProvider();
        if (!changedIds.isEmpty() && root != 0 && UiaRaiseAutomationEvent.available())
            UiaRaiseAutomationEvent.number(MemorySegment.ofAddress(root), 20008);
        if (!Objects.equals(focus, focusedNodeId)) {
            focus = focusedNodeId;
            @Nullable var node = focus == null ? null : handler.node(focus);
            if (node != null && UiaRaiseAutomationEvent.available())
                UiaRaiseAutomationEvent.number(peer(node).pointers.get(SIMPLE), 20005);
        }
    }

    /// Closes the subscription before disconnecting the providers.
    @Override
    public void close() {
        surface.loop.checkOwner();
        var source = handler;
        handler = null;
        focus = null;
        try {
            if (attached && source != null) source.onClientDetached();
        } finally {
            attached = false;
            for (var task : pending) task.cancel(false);
            for (var peer : peers.values()) peer.detach();
            peers.clear();
        }
    }

    /// Resolves references on any thread and marshals tree access to the platform thread.
    static int dispatch(UIAMethod method, Object[] args) throws Exception {
        var peer = LIVE.get(((MemorySegment) args[0]).address());
        if (method == UIAMethod.ADD) return peer.refs.incrementAndGet();
        if (method == UIAMethod.RELEASE) return peer.release();
        if (method == UIAMethod.QUERY) {
            var iid = pointer(args[1], 16);
            var out = pointer(args[2], ADDRESS.byteSize());
            for (var type : UIAInterface.values()) {
                if (iid.mismatch(type.iid) == -1) {
                    peer.provide(type, out);
                    return out.get(ADDRESS, 0).address() == 0 ? 0x80004002 : 0;
                }
            }
            out.set(ADDRESS, 0, NULL);
            return 0x80004002;
        }
        @Nullable var owner = peer.owner;
        if (owner == null) return UNAVAILABLE;
        if (owner.surface.loop.isPlatformThread()) return owner.execute(peer, method, args);
        // Do not let a queued task touch out parameters after the COM call has returned.
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof MemorySegment address) args[i] = MemorySegment.ofAddress(address.address());
        }
        var task = new FutureTask<Integer>(() -> owner.execute(peer, method, args));
        owner.pending.add(task);
        try {
            if (peer.owner == null) return UNAVAILABLE;
            owner.surface.loop.post(() -> {
                if (owner.pending.remove(task)) task.run();
            });
            try {
                return task.get(5, TimeUnit.SECONDS);
            } catch (TimeoutException | InterruptedException timeout) {
                if (owner.pending.remove(task)) return UNAVAILABLE;
                // The writer has claimed the task. The out pointers must remain live until completion.
                boolean interrupted = timeout instanceof InterruptedException;
                try {
                    for (;;) {
                        try {
                            return task.get();
                        } catch (InterruptedException ignored) {
                            interrupted = true;
                        }
                    }
                } finally {
                    if (interrupted) Thread.currentThread().interrupt();
                }
            }
        } finally {
            owner.pending.remove(task);
        }
    }

    /// Borrows a fixed-size ABI argument only for the duration of this call.
    private static MemorySegment pointer(Object argument, long size) {
        return MemorySegment.ofAddress(((MemorySegment) argument).address()).reinterpret(size);
    }

    /// Executes a provider operation against the latest committed tree.
    private int execute(Peer peer, UIAMethod method, Object[] args) {
        var source = handler;
        if (source == null || peer.owner != this) return UNAVAILABLE;
        try (var arena = Arena.ofConfined()) {
            var key = peer.key;
            @Nullable var node = source.node(key.id);
            if (node == null) return UNAVAILABLE;
            if (method == UIAMethod.REALIZE)
                return source.realizeVirtualItem(key.id, key.row) ? 0 : FAILED;
            if (method == UIAMethod.INVOKE) return source.invokeDefaultAction(key.id) ? 0 : FAILED;
            if (method == UIAMethod.SET_NUMBER) {
                if ((node.flags() & A11yFlag.READ_ONLY.mask()) != 0) return FAILED;
                return source.setNumericValue(key.id, (double) args[1]) ? 0 : FAILED;
            }
            if (method == UIAMethod.SET_TEXT) {
                if ((node.flags() & A11yFlag.READ_ONLY.mask()) != 0) return FAILED;
                return source.setTextValue(key.id, ((MemorySegment) args[1]).address() == 0 ? ""
                        : pointer(args[1], Integer.MAX_VALUE).getString(0, StandardCharsets.UTF_16LE)) ? 0 : FAILED;
            }
            var out = switch (method) {
                case FOCUS -> NULL;
                case BOUNDS -> pointer(args[1], 32);
                case PROPERTY -> pointer(args[2], 8 + 2 * ADDRESS.byteSize()).fill((byte) 0);
                case OPTIONS, READ_ONLY -> pointer(args[1], 4);
                case NUMBER, MINIMUM, MAXIMUM, LARGE_CHANGE, SMALL_CHANGE -> pointer(args[1], 8);
                default -> pointer(args[args.length - 1], ADDRESS.byteSize()).fill((byte) 0);
            };
            if (method == UIAMethod.PATTERN) {
                int pattern = (int) args[1];
                for (var type : UIAInterface.values()) {
                    if (pattern != 0 && type.pattern == pattern) return peer.provide(type, out);
                }
                return 0;
            }
            if (method == UIAMethod.OPTIONS) {
                out.set(JAVA_INT, 0, 2); // ProviderOptions_ServerSideProvider
                return 0;
            }
            if (key.row >= 0) {
                node = source.virtualItem(key.id, key.row);
                if (node == null) return UNAVAILABLE;
            }
            var origin = arena.allocate(8, 4);
            float scale = surface.metrics().scaleFactor();
            switch (method) {
                case PROPERTY -> property(arena, node, (int) args[1], out);
                case HOST -> {
                    if (peer.pointers.containsKey(FRAGMENT_ROOT) && UiaHostProviderFromHwnd.available())
                        return UiaHostProviderFromHwnd.number(surface.hwnd, out);
                }
                case EMBEDDED -> {}
                case RUNTIME_ID -> {
                    if (!peer.pointers.containsKey(FRAGMENT_ROOT)) runtimeId(arena, node.id(), out);
                }
                case ROOT -> { return provide(source.root(), FRAGMENT_ROOT, out); }
                case FOCUS -> { return source.setFocus(node.id()) ? 0 : FAILED; }
                case GET_FOCUS -> {
                    @Nullable var id = source.focusedNodeId();
                    return provide(id == null ? null : source.node(id), FRAGMENT, out);
                }
                case FROM_POINT -> {
                    ClientToScreen.check(surface.hwnd, origin);
                    return provide(source.hitTest((float) (((double) args[1] - origin.get(JAVA_INT, 0)) / scale),
                            (float) (((double) args[2] - origin.get(JAVA_INT, 4)) / scale)), FRAGMENT, out);
                }
                case BOUNDS -> {
                    ClientToScreen.check(surface.hwnd, origin);
                    var bounds = node.logicalBounds();
                    out.set(JAVA_DOUBLE, 0, origin.get(JAVA_INT, 0) + bounds.x() * scale);
                    out.set(JAVA_DOUBLE, 8, origin.get(JAVA_INT, 4) + bounds.y() * scale);
                    out.set(JAVA_DOUBLE, 16, bounds.width() * scale);
                    out.set(JAVA_DOUBLE, 24, bounds.height() * scale);
                }
                case NAVIGATE -> { return provide(navigate(source, node, (int) args[1]), FRAGMENT, out); }
                case TEXT -> {
                    boolean redacted = (node.flags() & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0;
                    out.set(ADDRESS, 0, string(arena, redacted ? "" : Objects.requireNonNullElse(node.value(), "")));
                }
                case READ_ONLY -> out.set(JAVA_INT, 0, (node.flags() & A11yFlag.READ_ONLY.mask()) == 0 ? 0 : 1);
                case NUMBER -> {
                    boolean redacted = (node.flags() & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0;
                    out.set(JAVA_DOUBLE, 0, redacted ? 0d : Objects.requireNonNullElse(node.valueNow(), 0d));
                }
                case MINIMUM -> out.set(JAVA_DOUBLE, 0, Objects.requireNonNullElse(node.valueMin(), 0d));
                case MAXIMUM -> out.set(JAVA_DOUBLE, 0, Objects.requireNonNullElse(node.valueMax(), 0d));
                case LARGE_CHANGE, SMALL_CHANGE -> out.set(JAVA_DOUBLE, 0, Double.NaN);
                case FIND -> { return find(key.id, args, out); }
                default -> { return FAILED; }
            }
            return 0;
        } catch (Throwable failure) {
            surface.loop.report(failure);
            return FAILED;
        }
    }

    /// Returns a new reference or the successful empty result.
    private int provide(@Nullable A11yNodeSnapshot node, UIAInterface type, MemorySegment out) {
        return node == null ? 0 : peer(node).provide(type, out);
    }

    /// Disconnects a retired list's virtual identities or evicts unused placeholders.
    private void retireRows(@Nullable Long listId) {
        for (var iterator = peers.values().iterator(); iterator.hasNext();) {
            var peer = iterator.next();
            if (peer.key.row < 0 || (listId == null ? peer.refs.get() != 1 : peer.key.id != listId)) continue;
            iterator.remove();
            peer.detach();
        }
    }

    /// Finds a virtual row by decimal AutomationId without forcing realization.
    private int find(long listId, Object[] args, MemorySegment out) {
        if ((int) args[2] != 30011) return 0x80070057;
        var variant = pointer(args[3], 8 + 2 * ADDRESS.byteSize());
        int index;
        if (variant.get(JAVA_SHORT, 0) == 3) {
            index = variant.get(JAVA_INT, 8);
        } else if (variant.get(JAVA_SHORT, 0) == 8) {
            var bstr = variant.get(ADDRESS, 8);
            if (bstr.address() == 0) return 0;
            try {
                index = Integer.parseInt(pointer(bstr, Integer.MAX_VALUE).getString(0, StandardCharsets.UTF_16LE));
            } catch (NumberFormatException invalid) {
                return 0;
            }
        } else return 0x80070057;
        @Nullable var after = LIVE.get(((MemorySegment) args[1]).address());
        if (index < 0 || after != null && after.key.row >= index) return 0;
        if (peers.size() >= 64) retireRows(null);
        return peers.computeIfAbsent(new Key(listId, index),
                key -> new Peer(this, key, A11yRole.LIST_ITEM, false)).provide(SIMPLE, out);
    }

    /// Resolves parent, siblings and first or last child using published child order.
    private static @Nullable A11yNodeSnapshot navigate(AccessibilityBridgeHandler source,
                                                       A11yNodeSnapshot node, int direction) {
        if (direction == 3 || direction == 4) {
            var children = node.childIds();
            return children.isEmpty() ? null : source.node(direction == 3 ? children.getFirst() : children.getLast());
        }
        var queue = new ArrayDeque<A11yNodeSnapshot>();
        @Nullable var root = source.root();
        if (root != null) queue.add(root);
        while (!queue.isEmpty()) {
            var parent = queue.remove();
            var ids = parent.childIds();
            int index = ids.indexOf(node.id());
            if (index >= 0) {
                if (direction == 0) return parent;
                index += direction == 1 ? 1 : -1;
                return index < 0 || index >= ids.size() ? null : source.node(ids.get(index));
            }
            for (long id : ids) {
                @Nullable var child = source.node(id);
                if (child != null) queue.add(child);
            }
        }
        return null;
    }

    /// Allocates a BSTR transferred to the UIA caller.
    private static MemorySegment string(Arena arena, String value) {
        return SysAllocStringLen.handle(arena.allocateFrom(value, StandardCharsets.UTF_16LE), value.length());
    }

    /// Marshals a UIA property as a zero-initialized VARIANT.
    private static void property(Arena arena, A11yNodeSnapshot node, int id, MemorySegment out) {
        if (id == 30003) {
            out.set(JAVA_SHORT, 0, (short) 3);
            out.set(JAVA_INT, 8, switch (node.role()) {
                case WINDOW, DIALOG -> 50032;
                case BUTTON -> 50000;
                case LINK -> 50005;
                case TEXT_FIELD -> 50004;
                case LIST_ITEM -> 50007;
                case LIST -> 50008;
                case SLIDER -> 50015;
                case TEXT, LIVE_REGION, ALERT -> 50020;
                case STATUS -> 50017;
                case SEPARATOR -> 50038;
                case TOOLTIP -> 50022;
                case IMAGE -> 50006;
                case MENU_BAR -> 50010;
                case TOOLBAR -> 50021;
                case REGION -> 50033;
                case GROUP, RADIO_GROUP -> 50026;
                case CHECKBOX, SWITCH -> 50002;
                case RADIO -> 50013;
                case PROGRESS_BAR -> 50012;
                case TAB_LIST -> 50018;
                case TAB -> 50019;
                case TAB_PANEL -> 50033;
                case COMBO_BOX -> 50003;
                case MENU -> 50009;
                case MENU_ITEM -> 50011;
                case GRID -> 50028;
                case GRID_CELL, ROW, CELL -> 50029;
                case TREE -> 50023;
                case TREE_ITEM -> 50024;
                case TABLE -> 50036;
                case COLUMN_HEADER -> 50035;
            });
        } else if (id == 30086 && (node.role() == A11yRole.CHECKBOX || node.role() == A11yRole.SWITCH)) {
            out.set(JAVA_SHORT, 0, (short) 3);
            out.set(JAVA_INT, 8, (node.flags() & A11yFlag.MIXED.mask()) != 0 ? 2
                    : (node.flags() & A11yFlag.CHECKED.mask()) != 0 ? 1 : 0);
        } else if (id == 30070 && (node.role() == A11yRole.COMBO_BOX || node.role() == A11yRole.MENU
                || node.role() == A11yRole.TREE_ITEM)) {
            out.set(JAVA_SHORT, 0, (short) 3);
            out.set(JAVA_INT, 8, (node.flags() & A11yFlag.EXPANDED.mask()) != 0 ? 1 : 0);
        } else if (id == 30005) {
            out.set(ADDRESS, 8, string(arena, node.name()));
            out.set(JAVA_SHORT, 0, (short) 8);
        } else {
            @Nullable A11yFlag flag = switch (id) {
                case 30008 -> A11yFlag.FOCUSED;
                case 30009 -> A11yFlag.FOCUSABLE;
                case 30010 -> A11yFlag.ENABLED;
                case 30019 -> A11yFlag.PASSWORD;
                case 30079 -> node.role() == A11yRole.RADIO ? A11yFlag.CHECKED : A11yFlag.SELECTED;
                default -> null;
            };
            if (flag != null) {
                out.set(JAVA_SHORT, 0, (short) 11);
                out.set(JAVA_SHORT, 8, (short) ((node.flags() & flag.mask()) == 0 ? 0 : -1));
            }
        }
    }

    /// Transfers a SAFEARRAY of VT_I4 containing the HWND-relative 64-bit identity.
    private static void runtimeId(Arena arena, long id, MemorySegment out) {
        var array = SafeArrayCreateVector.handle((short) 3, 0, 3);
        try {
            var index = arena.allocate(JAVA_INT);
            var value = arena.allocate(JAVA_INT);
            for (int i = 0; i < 3; i++) {
                index.set(JAVA_INT, 0, i);
                value.set(JAVA_INT, 0, i == 0 ? 3 : i == 1 ? (int) id : (int) (id >>> 32));
                if (SafeArrayPutElement.number(array, index, value) < 0)
                    throw new IllegalStateException("Failed to write runtime ID");
            }
            out.set(ADDRESS, 0, array);
        } catch (Throwable failure) {
            SafeArrayDestroy.number(array);
            throw failure;
        }
    }
}
