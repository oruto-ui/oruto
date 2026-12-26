package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacosShortcutMapper;
import org.glavo.oruto.spi.shortcut.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Carbon hot keys delivered by the AppKit event dispatcher.
@NotNullByDefault
final class MacosGlobalShortcuts implements GlobalShortcutCapability, AutoCloseable {
    /// Application signature.
    private static final int SIGNATURE = 0x4f727574;
    /// Process-wide callback routing by user data.
    private static final Map<Long,MacosGlobalShortcuts> OWNERS = new HashMap<>();
    /// Unique registration IDs across host lifetimes.
    private static int sequence;
    /// Stable callback without captured host references.
    private static final MemorySegment STUB = stub("ippp",args -> {
        try {
            @Nullable var owner = OWNERS.get(((MemorySegment)args[2]).address());
            if (owner != null) return owner.trigger((MemorySegment)args[1]);
        } catch (Throwable ignored) { /* Do not unwind through Carbon. */ }
        return -9874;
    });
    /// Owner thread.
    private final MacosPlatformHost host;
    /// Registered keys.
    private final Map<Integer,Key> keys = new HashMap<>();
    /// Carbon event target.
    private final MemorySegment target = (MemorySegment)call("GetApplicationEventTarget");
    /// Stable user-data token.
    private final long token = ++sequence;
    /// Installed handler.
    private MemorySegment handler = NULL;

    /// Listens only for kEventHotKeyPressed.
    MacosGlobalShortcuts(MacosPlatformHost host) {
        this.host=host;
        try (var a = Arena.ofConfined()) {
            var ref = a.allocate(ADDRESS);
            if ((int)call("InstallEventHandler",target,STUB,1L,a.allocateFrom(JAVA_INT,0x6b657962,5),
                    MemorySegment.ofAddress(token),ref)==0) {
                handler=ref.get(ADDRESS,0);
                OWNERS.put(token,this);
            }
        }
    }

    /// Matches both the signature and ID before dispatching.
    private int trigger(MemorySegment event) {
        try (var a = Arena.ofConfined()) {
            var id = a.allocate(8,4);
            if ((int)call("GetEventParameter",event,0x2d2d2d2d,0x686b6964,NULL,8L,NULL,id)!=0
                    || id.get(JAVA_INT,0)!=SIGNATURE) return -9874;
            @Nullable var key = keys.get(id.get(JAVA_INT,4));
            if (key == null) return -9874;
            try { key.action.run(); } catch (Throwable error) { host.report(error); }
            return 0;
        }
    }

    /// Registers one application-scoped hot key.
    @Override public CompletableFuture<@Nullable GlobalShortcutHandle> registerShortcut(GlobalShortcut s, Runnable action) {
        Objects.requireNonNull(action);
        if (handler.address()==0) return CompletableFuture.completedFuture(null);
        var map=MacosShortcutMapper.map(s);
        try (var a=Arena.ofConfined()) {
            var ref=a.allocate(ADDRESS);
            int id=++sequence;
            if ((int)call("RegisterEventHotKey",map.keyCode(),map.modifiers(),a.allocateFrom(JAVA_INT,SIGNATURE,id),
                    target,0,ref)!=0) return CompletableFuture.completedFuture(null);
            var key=new Key(id,s,action,ref.get(ADDRESS,0),keys);
            keys.put(id,key);
            return CompletableFuture.completedFuture(key);
        }
    }

    /// Carbon reference owned until removal.
    @NotNullByDefault
    private record Key(int id, GlobalShortcut shortcut, Runnable action, MemorySegment ref,
                       Map<Integer,Key> keys) implements GlobalShortcutHandle {
        /// True until unregistered.
        @Override public boolean isActive() { return keys.containsKey(id); }
        /// Releases the global chord once.
        @Override public void close() { if (keys.remove(id)!=null) call("UnregisterEventHotKey",ref); }
    }

    /// Detaches the native handler after its keys.
    @Override public void close() {
        List.copyOf(keys.values()).forEach(Key::close);
        if (OWNERS.remove(token)!=null) call("RemoveEventHandler",handler);
        handler=NULL;
    }
}
