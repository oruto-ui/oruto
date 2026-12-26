package org.glavo.oruto.output.spout;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import static org.glavo.oruto.output.spout.internal.Kernel32Call.*;
import static org.glavo.oruto.output.spout.internal.Spout2Protocol.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Single-writer sender. Use a platform thread because Windows mutex ownership is thread-local.
@NotNullByDefault
@SuppressWarnings({"exports", "restricted"})
public final class Spout2Sender implements SharedTextureSender {
    /// Public sender metadata.
    private final String name, description;
    /// Owns kernel handles and mapped views.
    private final Arena lifetime = Arena.ofShared();
    /// Registry, active sender and texture records.
    private final MemorySegment names, active, info;
    /// Named synchronization objects.
    private final MemorySegment registryLock, activeLock, infoLock, access, semaphore;
    /// Most recently published descriptor.
    private @Nullable SharedTextureDescriptor previous;
    /// Successfully signaled frames.
    private long frames;

    /// Uses the default sender description.
    public Spout2Sender(String name) { this(name, "Oruto"); }

    /// Reserves a unique sender slot and creates the synchronization objects.
    public Spout2Sender(String name, String description) {
        if (!new Spout2OutputProvider().isAvailable()) throw new UnsupportedOperationException("Spout2 requires 64-bit Windows");
        validateSenderName(name);
        this.name = name;
        this.description = Objects.requireNonNull(description);
        try {
            registryLock = mutex(SENDER_NAMES_MUTEX);
            names = map(SENDER_NAMES_MAP, DEFAULT_MAX_SENDERS * MAX_NAME_LENGTH);
            activeLock = mutex(ACTIVE_SENDER_MUTEX);
            active = map(ACTIVE_SENDER_MAP, MAX_NAME_LENGTH);
            acquire(registryLock);
            try {
                if (listSenders(names).contains(name)) throw new IllegalStateException("Sender already exists");
                infoLock = mutex(senderInfoMutexName(name));
                info = map(name, SHARED_TEXTURE_INFO_BYTES);
                access = mutex(accessMutexName(name));
                semaphore = own(CreateSemaphoreW.pointer(NULL, 0, Integer.MAX_VALUE, wide(frameCountSemaphoreName(name))));
                acquire(infoLock);
                try {
                    info.fill((byte) 0);
                } finally {
                    ReleaseMutex.invoke(infoLock);
                }
                acquire(activeLock);
                try {
                    if (!registerSender(names, name)) throw new IllegalStateException("Spout2 registry full");
                    if (readActiveSender(active) == null) writeActiveSender(active, name);
                } finally {
                    ReleaseMutex.invoke(activeLock);
                }
            } finally {
                ReleaseMutex.invoke(registryLock);
            }
        } catch (Throwable failure) {
            lifetime.close();
            throw failure;
        }
    }

    /// UTF-16 Windows object name.
    private MemorySegment wide(String value) { return lifetime.allocateFrom(value, StandardCharsets.UTF_16LE); }

    /// Attaches a kernel reference to this sender.
    private MemorySegment own(MemorySegment handle) {
        handle.reinterpret(0, lifetime, ignored -> CloseHandle.invoke(handle));
        return handle;
    }

    /// Opens or creates a named mutex.
    private MemorySegment mutex(String key) { return own(CreateMutexW.pointer(NULL, 0, wide(key))); }

    /// Maps the complete existing section, including registries of non-default capacity.
    private MemorySegment map(String key, int bytes) {
        var mapping = own(CreateFileMappingW.pointer(MemorySegment.ofAddress(-1), NULL, 4, 0, bytes, wide(key)));
        var view = MapViewOfFile.pointer(mapping, 0xf001f, 0, 0, 0L);
        view.reinterpret(0, lifetime, ignored -> UnmapViewOfFile.invoke(view));
        long size;
        try (var local = Arena.ofConfined()) {
            var mbi = local.allocate(48, 8);
            if (VirtualQuery.invoke(view, mbi, 48L) < 32) throw new IllegalStateException("Invalid section");
            size = mbi.get(ValueLayout.JAVA_LONG, 24);
        }
        long required = key.equals(SENDER_NAMES_MAP) ? MAX_NAME_LENGTH : bytes;
        if (size < required) throw new IllegalStateException("Section too small");
        return view.reinterpret(key.equals(SENDER_NAMES_MAP) ? size : bytes, lifetime, null);
    }

    /// Accepts abandoned mutexes and bounds waits against unresponsive peers.
    private static boolean lock(MemorySegment mutex, int timeout) {
        if (Thread.currentThread().isVirtual()) throw new IllegalStateException("Windows mutex requires a platform thread");
        return switch (WaitForSingleObject.invoke(mutex, timeout)) {
            case 0, 0x80 -> true;
            case 258 -> false;
            default -> throw new IllegalStateException("Mutex wait failed");
        };
    }

    /// Requires an exclusive metadata update.
    private static void acquire(MemorySegment mutex) {
        if (!lock(mutex, 1000)) throw new IllegalStateException("Timed out waiting for Spout2 metadata");
    }

    /// Public name.
    @Override public String senderName() { return name; }
    /// Accepted handle type.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.DXGI_SHARED_HANDLE; }
    /// Successfully notified frames.
    public synchronized long publishedFrameCount() { return frames; }

    /// Skips a frame when another participant holds the image for more than 67 ms.
    @Override public synchronized void publish(SharedRenderTarget target) {
        if (!lifetime.scope().isAlive()) throw new IllegalStateException("Sender closed");
        var desc = target.descriptor();
        if (desc.kind() != handleKind() || desc.handleValue() <= 0 || desc.handleValue() > 0xffffffffL)
            throw new IllegalArgumentException("Expected a legacy DXGI shared handle");
        if (!lock(access, 67)) return;
        try {
            target.flushForExport();
            if (!desc.equals(previous)) {
                if (!lock(infoLock, 67)) return;
                try {
                    writeSharedTextureInfo(info, new SharedTextureInfo((int) desc.handleValue(), desc.width(),
                            desc.height(), desc.nativeFormatCode(), 0, description, 0));
                    previous = desc;
                } finally {
                    ReleaseMutex.invoke(infoLock);
                }
            }
            if (ReleaseSemaphore.invoke(semaphore, 1, NULL) == 0) {
                int error = lastError();
                // ERROR_TOO_MANY_POSTS (298): consumers are behind and the semaphore is already saturated.
                if (error != 298) throw new IllegalStateException("Frame signal failed: " + error);
            }
            frames++;
        } finally {
            ReleaseMutex.invoke(access);
        }
    }

    /// Removes only this registration and transfers the active selection if necessary.
    @Override public synchronized void close() {
        if (!lifetime.scope().isAlive()) return;
        try {
            acquire(registryLock);
            try {
                unregisterSender(names, name);
                try {
                    acquire(activeLock);
                    try {
                        if (name.equals(readActiveSender(active))) {
                            @Unmodifiable List<String> remaining = listSenders(names);
                            @Nullable String next = null;
                            for (var candidate : remaining) {
                                try {
                                    validateSenderName(candidate);
                                    next = candidate;
                                    break;
                                } catch (IllegalArgumentException ignored) {
                                    // Skip external sender names outside Oruto's strict naming rules.
                                }
                            }
                            writeActiveSender(active, next);
                        }
                    } finally {
                        ReleaseMutex.invoke(activeLock);
                    }
                } finally {
                    acquire(infoLock);
                    try {
                        info.fill((byte) 0);
                    } finally {
                        ReleaseMutex.invoke(infoLock);
                    }
                }
            } finally {
                ReleaseMutex.invoke(registryLock);
            }
        } finally {
            lifetime.close();
        }
    }
}
