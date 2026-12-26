package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.glavo.oruto.platform.win32.internal.Call.*;

/// Window-scoped RegisterHotKey registrations.
@NotNullByDefault
final class Win32GlobalShortcuts implements GlobalShortcutCapability, AutoCloseable {
    /// Message-only owner.
    private final MemorySegment mailbox;
    /// App-assigned IDs below the global atom range.
    private final Map<Integer,Key> active = new HashMap<>();
    /// Last allocated ID.
    private int sequence;
    /// Host lifetime.
    private boolean closed;

    /// Binds to the owner thread's message queue.
    Win32GlobalShortcuts(MemorySegment mailbox) { this.mailbox = mailbox; }

    /// Reserves a chord or reports a conflict.
    @Override public CompletableFuture<@Nullable GlobalShortcutHandle> registerShortcut(GlobalShortcut s, Runnable action) {
        Objects.requireNonNull(action);
        if (closed || active.size() == 0xbfff) return CompletableFuture.completedFuture(null);
        do { sequence = sequence % 0xbfff + 1; } while (active.containsKey(sequence));
        var m = Win32ShortcutMapper.map(s);
        if (RegisterHotKey.number(mailbox,sequence,m.modifiers(),m.vk()) == 0)
            return CompletableFuture.completedFuture(null);
        var key = new Key(sequence,s,action);
        active.put(sequence,key);
        return CompletableFuture.completedFuture(key);
    }

    /// Ignores stale WM_HOTKEY messages.
    void trigger(int id) {
        @Nullable var key = active.get(id);
        if (key != null) key.action.run();
    }

    /// Releases all active IDs before destruction of the mailbox.
    @Override public void close() {
        closed = true;
        List.copyOf(active.values()).forEach(Key::close);
    }

    /// One native reservation.
    @NotNullByDefault
    private final class Key implements GlobalShortcutHandle {
        /// Mailbox ID.
        final int id;
        /// Requested chord.
        final GlobalShortcut spec;
        /// Callback.
        final Runnable action;
        /// Successful registration.
        Key(int id, GlobalShortcut spec, Runnable action) { this.id=id; this.spec=spec; this.action=action; }
        /// Original request.
        @Override public GlobalShortcut shortcut() { return spec; }
        /// Checks identity across ID reuse.
        @Override public boolean isActive() { return active.get(id) == this; }
        /// Unregisters once.
        @Override public void close() { if (active.remove(id,this)) UnregisterHotKey.number(mailbox,id); }
    }
}
