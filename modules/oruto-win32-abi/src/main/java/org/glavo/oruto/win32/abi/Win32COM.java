package org.glavo.oruto.win32.abi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;

/// Shared COM vtable helpers, D3D11/DXGI slot constants, and reference-counted {@code IUnknown}
/// callback host base used across Win32 FFM bindings.
///
/// This helper performs no restricted FFM calls; callers supply a {@link SegmentReinterpreter}
/// so native-access ownership stays strictly in consumer modules.
@NotNullByDefault
public final class Win32COM {
    /// Caller-supplied restricted reinterpretation hook matching {@link MemorySegment#reinterpret(long)}.
    @FunctionalInterface
    public interface SegmentReinterpreter {
        /// Returns a view of {@code segment} spanning {@code byteSize} bytes.
        MemorySegment reinterpret(MemorySegment segment, long byteSize);
    }
    /// {@code S_OK}.
    public static final int S_OK = 0;
    /// {@code E_NOINTERFACE}.
    public static final int E_NOINTERFACE = 0x80004002;
    /// {@code E_POINTER}.
    public static final int E_POINTER = 0x80004003;
    /// {@code E_FAIL}.
    public static final int E_FAIL = 0x80004005;

    /// {@code IUnknown::QueryInterface} vtable slot.
    public static final int SLOT_QUERY_INTERFACE = 0;
    /// {@code IUnknown::AddRef} vtable slot.
    public static final int SLOT_ADD_REF = 1;
    /// {@code IUnknown::Release} vtable slot.
    public static final int SLOT_RELEASE = 2;

    /// Shared {@code IUnknown} IID segment.
    public static final MemorySegment IID_IUNKNOWN = Win32GUID.IID_IUNKNOWN;

    /// Static helpers only.
    private Win32COM() {}

    /// Named D3D11 / DXGI vtable slot indices shared across D3D11, WebView2, and Media backends.
    @NotNullByDefault
    public static final class D3D11Slots {
        /// {@code ID3D11Device::CreateTexture2D}.
        public static final int DEVICE_CREATE_TEXTURE_2D = 5;
        /// {@code ID3D11Device::CreateQuery}.
        public static final int DEVICE_CREATE_QUERY = 24;
        /// {@code ID3D11DeviceContext::Map}.
        public static final int CONTEXT_MAP = 14;
        /// {@code ID3D11DeviceContext::Unmap}.
        public static final int CONTEXT_UNMAP = 15;
        /// {@code ID3D11DeviceContext::End}.
        public static final int CONTEXT_END = 28;
        /// {@code ID3D11DeviceContext::GetData}.
        public static final int CONTEXT_GET_DATA = 29;
        /// {@code ID3D11DeviceContext::CopyResource}.
        public static final int CONTEXT_COPY_RESOURCE = 47;
        /// {@code ID3D11DeviceContext::Flush}.
        public static final int CONTEXT_FLUSH = 111;
        /// {@code IDXGIResource::GetSharedHandle}.
        public static final int DXGI_RESOURCE_GET_SHARED_HANDLE = 8;
        /// {@code ID3D11Multithread::SetMultithreadProtected}.
        public static final int MULTITHREAD_SET_PROTECTED = 5;
        /// {@code ID3D11Multithread::GetMultithreadProtected}.
        public static final int MULTITHREAD_GET_PROTECTED = 6;

        /// Constants only.
        private D3D11Slots() {}
    }

    /// Reads the function pointer at {@code index} from a COM object's vtable.
    public static MemorySegment slot(MemorySegment comObject, int index, SegmentReinterpreter reinterpreter) {
        Objects.requireNonNull(reinterpreter, "reinterpreter");
        long ptrSize = ADDRESS.byteSize();
        MemorySegment vtable = reinterpreter.reinterpret(comObject, ptrSize).get(ADDRESS, 0L);
        return reinterpreter.reinterpret(vtable, ptrSize * (index + 1L)).getAtIndex(ADDRESS, index);
    }

    /// Thread-safe, reference-counted {@code IUnknown} callback host keeping the Java object
    /// reachable until native callers balance every outstanding reference with {@code Release}.
    @NotNullByDefault
    public static final class COMCallbackHost implements AutoCloseable {
        /// Global registry keeping live callback hosts strongly reachable across native calls.
        private static final ConcurrentHashMap<Long, COMCallbackHost> LIVE = new ConcurrentHashMap<>();

        /// Native COM object pointer containing the vtable pointer at offset {@code 0}.
        private final MemorySegment object;
        /// Outstanding COM reference count (starts at {@code 1} for the Java creator).
        private final AtomicInteger refs = new AtomicInteger(1);
        /// Supported callback interface identifier.
        private final MemorySegment iid;
        /// Associated Java callback target.
        private final Object target;

        /// Allocates and registers a new COM callback host pointing to {@code vtable}.
        public COMCallbackHost(MemorySegment vtable, MemorySegment iid, Object target) {
            Objects.requireNonNull(vtable, "vtable");
            this.iid = Objects.requireNonNull(iid, "iid");
            this.target = Objects.requireNonNull(target, "target");
            this.object = Arena.ofAuto().allocateFrom(ADDRESS, vtable);
            LIVE.put(this.object.address(), this);
        }

        /// Looks up the live {@link COMCallbackHost} registered for {@code self}, or {@code null} if retired.
        public static @Nullable COMCallbackHost find(MemorySegment self) {
            return LIVE.get(self.address());
        }

        /// Returns the live count of registered callback hosts (intended for diagnostics and tests).
        public static int liveCount() {
            return LIVE.size();
        }

        /// Implements {@code IUnknown::QueryInterface} for {@code IUnknown} and the host's {@code iid}.
        public static int queryInterface(MemorySegment self, MemorySegment requestedIid,
                                         MemorySegment outPtr, SegmentReinterpreter reinterpreter) {
            try {
                Objects.requireNonNull(reinterpreter, "reinterpreter");
                var dst = reinterpreter.reinterpret(outPtr, ADDRESS.byteSize());
                var host = LIVE.get(self.address());
                if (host == null) {
                    dst.set(ADDRESS, 0L, NULL);
                    return E_NOINTERFACE;
                }
                var candidate = reinterpreter.reinterpret(requestedIid, Win32GUID.BYTE_SIZE);
                if (!Win32GUID.matches(candidate, IID_IUNKNOWN) && !Win32GUID.matches(candidate, host.iid)) {
                    dst.set(ADDRESS, 0L, NULL);
                    return E_NOINTERFACE;
                }
                host.refs.incrementAndGet();
                dst.set(ADDRESS, 0L, self);
                return S_OK;
            } catch (Throwable ignored) {
                return E_POINTER;
            }
        }

        /// Implements {@code IUnknown::AddRef}.
        public static int addRef(MemorySegment self) {
            try {
                var host = LIVE.get(self.address());
                return host == null ? 0 : host.addRef();
            } catch (Throwable ignored) {
                return 0;
            }
        }

        /// Implements {@code IUnknown::Release}.
        public static int release(MemorySegment self) {
            try {
                var host = LIVE.get(self.address());
                return host == null ? 0 : host.release();
            } catch (Throwable ignored) {
                return 0;
            }
        }

        /// Returns the native COM object pointer.
        public MemorySegment object() {
            return object;
        }

        /// Returns the associated Java callback target.
        public Object target() {
            return target;
        }

        /// Returns the current reference count.
        public int refCount() {
            return refs.get();
        }

        /// Increments the reference count.
        public int addRef() {
            return refs.incrementAndGet();
        }

        /// Decrements the reference count, removing this host from the live registry at zero.
        public int release() {
            int count = refs.decrementAndGet();
            if (count == 0) {
                LIVE.remove(object.address(), this);
            }
            return count;
        }

        /// Guards idempotent release of the creator's initial reference.
        private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

        /// Releases the creator's initial Java reference idempotently.
        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                release();
            }
        }
    }
}
