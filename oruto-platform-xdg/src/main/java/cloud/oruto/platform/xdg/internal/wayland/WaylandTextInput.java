package cloud.oruto.platform.xdg.internal.wayland;

import cloud.oruto.spi.ime.*;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static cloud.oruto.platform.xdg.internal.wayland.WaylandHost.*;

/// Seat composition enabled only when both compositor and widget focus agree.
@NotNullByDefault
final class WaylandTextInput implements ImeInputCapability, AutoCloseable {
    /// Protocol transport.
    private final WaylandHost host;
    /// Owning surface and text input proxy.
    private final MemorySegment surface, proxy;
    /// Editor endpoint.
    private @Nullable Consumer<ImeEvent> listener;
    /// Pending inbound transaction.
    private final WaylandTextInputState state;
    /// Widget, compositor and protocol focus respectively.
    private boolean active, entered, enabled;
    /// Current input purpose.
    private ImeInputMode mode = ImeInputMode.TEXT;
    /// Editing hints committed when the seat enters the surface.
    private ImeInputOptions options = ImeInputOptions.of(mode);
    /// Last transmitted document state.
    private @Nullable WaylandTextInputState.Context context;
    /// Last known caret geometry.
    private @Nullable ImeAnchor anchor;
    /// Number of commit requests on this proxy.
    private int serial;

    /// A lagging compositor must acknowledge the current serial before the next context update.
    private boolean deferred;

    /// Binds only when the compositor exposes both required globals.
    static @Nullable WaylandTextInput create(WaylandHost host, MemorySegment surface) {
        var manager = host.global("zwp_text_input_manager_v3");
        var seat = host.global("wl_seat");
        if (manager.address() == 0 || seat.address() == 0) return null;
        return new WaylandTextInput(host, surface, host.create(manager, 1, "zwp_text_input_v3", seat));
    }

    /// Observes seat-wide enter and leave notifications.
    private WaylandTextInput(WaylandHost host, MemorySegment surface, MemorySegment proxy) {
        this.host = host;
        this.surface = surface;
        this.proxy = proxy;
        state = new WaylandTextInputState(event -> {
            if (listener != null && mode != ImeInputMode.PASSWORD) listener.accept(event);
        });
        host.listen(proxy, this::event);
    }

    /// Consumes borrowed protocol arguments during dispatch.
    private void event(int op, MemorySegment args) {
        if (op <= 1) {
            if (object(args, 0).address() != surface.address()) return;
            entered = op == 0;
            if (entered) enable();
            else {
                enabled = false;
                state.leave();
            }
            return;
        }
        if (!enabled || mode == ImeInputMode.PASSWORD) return;
        switch (op) {
            case 2 -> state.preeditString(object(args, 0).address() == 0 ? null : string(args, 0),
                    number(args, 1), number(args, 2));
            case 3 -> state.commitString(object(args, 0).address() == 0 ? null : string(args, 0));
            case 4 -> state.deleteSurroundingText(number(args, 0), number(args, 1));
            case 5 -> {
                int done = number(args, 0);
                boolean replay = deferred && done == serial;
                deferred = done != serial;
                state.done(done);
                if (replay && enabled && done == serial) {
                    sendContext();
                    sendAnchor();
                    commit();
                }
            }
            default -> throw new IllegalArgumentException("Unknown text input event");
        }
    }

    /// Flushes double-buffered requests.
    private void commit() {
        host.request(proxy, 7);
        serial++;
    }

    /// Replays state invalidated by a focus change.
    private void enable() {
        if (!entered || !active || enabled) return;
        deferred = false;
        enabled = true;
        host.request(proxy, 1);
        host.request(proxy, 5, WaylandTextInputState.hints(options), WaylandTextInputState.purpose(mode));
        sendContext();
        sendAnchor();
        commit();
    }

    /// Ends the currently enabled protocol generation.
    private void disable() {
        if (enabled) {
            enabled = false;
            host.request(proxy, 2);
            commit();
        }
        state.leave();
    }

    /// Clears previous editor context before negotiating a new purpose.
    @Override public void setActive(boolean value, ImeInputMode next) {
        setActive(value, ImeInputOptions.of(next));
    }

    /// Reconfigure the seat when hints change without a focus change.
    @Override public void setActive(boolean value, ImeInputOptions next) {
        if (active == value && next.equals(options)) return;
        disable();
        context = null;
        anchor = null;
        active = value;
        options = next;
        mode = next.mode();
        enable();
    }

    /// Password fields never supply text.
    @Override public boolean needsSurroundingText() { return active && mode != ImeInputMode.PASSWORD; }

    /// Sends changed document slices only.
    @Override public void updateSurroundingText(String text, int base, int start, int end) {
        if (!needsSurroundingText()) return;
        var next = WaylandTextInputState.Context.slice(text, base, start, end);
        if (next.equals(context)) return;
        context = next;
        if (enabled && !deferred) {
            sendContext();
            commit();
        }
    }

    /// Context offsets are byte positions relative to the transmitted string.
    private void sendContext() {
        if (context == null || !needsSurroundingText()) return;
        state.context(context);
        host.request(proxy, 3, context.text(), context.cursorBytes(), context.anchorBytes());
    }

    /// Sends the surface-local logical caret rectangle.
    private void sendAnchor() {
        if (anchor == null) return;
        var r = anchor.caretLogical();
        host.request(proxy, 6, Math.round(r.x()), Math.round(r.y()),
                Math.max(1, Math.round(r.width())), Math.max(1, Math.round(r.height())));
    }

    /// Updates candidate geometry after layout.
    @Override public void updateAnchor(ImeAnchor next) {
        if (next.equals(anchor)) return;
        anchor = next;
        if (enabled && !deferred) {
            sendAnchor();
            commit();
        }
    }

    /// Resets native composition while retaining the current editor.
    @Override public void cancelComposition() { disable(); enable(); }
    /// Replaces the current editor callback.
    @Override public void setListener(@Nullable Consumer<ImeEvent> next) { listener = next; }
    /// Destroys the proxy before the corresponding wl_surface.
    @Override public void close() { disable(); host.destroy(proxy, 0); }
}
