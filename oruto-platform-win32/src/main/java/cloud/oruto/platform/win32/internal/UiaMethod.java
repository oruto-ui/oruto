package cloud.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Native Win64 COM slot signatures, shared by providers and local callers.
@NotNullByDefault
@SuppressWarnings("restricted")
public enum UiaMethod {
    /// query.
    QUERY(ADDRESS, ADDRESS, ADDRESS),
    /// add.
    ADD(ADDRESS),
    /// release.
    RELEASE(ADDRESS),
    /// options.
    OPTIONS(ADDRESS, ADDRESS),
    /// pattern.
    PATTERN(ADDRESS, JAVA_INT, ADDRESS),
    /// property.
    PROPERTY(ADDRESS, JAVA_INT, ADDRESS),
    /// host.
    HOST(ADDRESS, ADDRESS),
    /// navigate.
    NAVIGATE(ADDRESS, JAVA_INT, ADDRESS),
    /// runtime id.
    RUNTIME_ID(ADDRESS, ADDRESS),
    /// bounds.
    BOUNDS(ADDRESS, ADDRESS),
    /// embedded.
    EMBEDDED(ADDRESS, ADDRESS),
    /// focus.
    FOCUS(ADDRESS),
    /// root.
    ROOT(ADDRESS, ADDRESS),
    /// from point.
    FROM_POINT(ADDRESS, JAVA_DOUBLE, JAVA_DOUBLE, ADDRESS),
    /// get focus.
    GET_FOCUS(ADDRESS, ADDRESS),
    /// invoke.
    INVOKE(ADDRESS),
    /// set text.
    SET_TEXT(ADDRESS, ADDRESS),
    /// text.
    TEXT(ADDRESS, ADDRESS),
    /// read only.
    READ_ONLY(ADDRESS, ADDRESS),
    /// set number.
    SET_NUMBER(ADDRESS, JAVA_DOUBLE),
    /// number.
    NUMBER(ADDRESS, ADDRESS),
    /// maximum.
    MAXIMUM(ADDRESS, ADDRESS),
    /// minimum.
    MINIMUM(ADDRESS, ADDRESS),
    /// large change.
    LARGE_CHANGE(ADDRESS, ADDRESS),
    /// small change.
    SMALL_CHANGE(ADDRESS, ADDRESS),
    /// find.
    FIND(ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// realize.
    REALIZE(ADDRESS);

    /// Win64 passes the 24-byte VARIANT in FindItemByProperty by reference.
    final FunctionDescriptor signature;

    /// All provider slots return HRESULT or ULONG.
    UiaMethod(MemoryLayout... args) {
        signature = FunctionDescriptor.of(JAVA_INT, args);
    }

    /// Creates a stateless trampoline shared by every provider of this interface.
    MemorySegment stub() {
        try {
            var target = MethodHandles.lookup().findVirtual(UiaMethod.class, "dispatch",
                    MethodType.methodType(int.class, Object[].class)).bindTo(this);
            return Linker.nativeLinker().upcallStub(target.asCollector(Object[].class, signature.argumentLayouts().size())
                    .asType(signature.toMethodType()), signature, Arena.global());
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /// No Java failure may cross the COM ABI.
    private int dispatch(Object[] args) {
        try {
            return Win32Uia.dispatch(this, args);
        } catch (Throwable failure) {
            return this == ADD || this == RELEASE ? 0 : 0x80004005;
        }
    }

    /// Calls a local provider through its actual vtable and returns the HRESULT.
    public int call(MemorySegment self, int slot, Object... args) throws Throwable {
        var table = self.reinterpret(8).get(ADDRESS, 0);
        var entry = table.reinterpret(8L * (slot + 1)).getAtIndex(ADDRESS, slot);
        return (int) Linker.nativeLinker().downcallHandle(entry, signature).bindTo(self).invokeWithArguments(args);
    }

    /// Consumes a BSTR returned by an automation property.
    public static String consumeString(MemorySegment value) {
        if (value.address() == 0) return "";
        try {
            return value.reinterpret(Integer.MAX_VALUE).getString(0, StandardCharsets.UTF_16LE);
        } finally {
            Call.SysFreeString.invoke(value);
        }
    }
}
