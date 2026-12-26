package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.UUID;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.platform.win32.internal.UiaMethod.*;
import static java.lang.foreign.ValueLayout.*;

/// Interface identities and slot order defined by UIAutomationCore.h.
@NotNullByDefault
enum UiaInterface {
    /// IUnknown shares the simple provider identity.
    UNKNOWN("00000000-0000-0000-c000-000000000046", 0),
    /// IRawElementProviderSimple.
    SIMPLE("d6dd68d1-86fd-4332-8666-9abedea2d24c", 0, OPTIONS, PATTERN, PROPERTY, HOST),
    /// IRawElementProviderFragment.
    FRAGMENT("f7063da8-8359-439c-9297-bbc5299a7d87", 0, NAVIGATE, RUNTIME_ID, BOUNDS, EMBEDDED, FOCUS, ROOT),
    /// IRawElementProviderFragmentRoot.
    FRAGMENT_ROOT("620ce2a5-ab8f-40a9-86cb-de3c75599b58", 0, FROM_POINT, GET_FOCUS),
    /// IInvokeProvider.
    BUTTON("54fcb24b-e18e-47a2-b4d3-eccbe77599a2", 10000, INVOKE),
    /// IValueProvider.
    EDIT("c7935180-6fb3-4201-b174-7df73adbf64a", 10002, SET_TEXT, TEXT, READ_ONLY),
    /// IRangeValueProvider.
    RANGE("36dc7aef-33e6-4691-afe1-2be7274b3d33", 10003, SET_NUMBER, NUMBER, READ_ONLY,
            MAXIMUM, MINIMUM, LARGE_CHANGE, SMALL_CHANGE),
    /// IItemContainerProvider.
    ITEMS("e747770b-39ce-4382-ab30-d8fb3f336f24", 10019, FIND),
    /// IVirtualizedItemProvider.
    VIRTUAL("cb98b665-2d35-4fac-ad35-f3c60d0c0b8b", 10020, REALIZE);

    /// Little-endian Windows IID.
    final MemorySegment iid;

    /// Zero for interfaces that are not patterns.
    final int pattern;

    /// Process-wide immutable executable targets, never bound to application state.
    final MemorySegment table;

    /// Creates the shared table with the IUnknown prefix.
    UiaInterface(String guid, int pattern, UiaMethod... slots) {
        this.pattern = pattern;
        var id = UUID.fromString(guid);
        long hi = id.getMostSignificantBits();
        iid = Arena.global().allocate(16, 8);
        iid.set(JAVA_INT, 0, (int) (hi >>> 32));
        iid.set(JAVA_SHORT, 4, (short) (hi >>> 16));
        iid.set(JAVA_SHORT, 6, (short) hi);
        iid.set(JAVA_LONG, 8, Long.reverseBytes(id.getLeastSignificantBits()));
        table = Arena.global().allocate(ADDRESS, slots.length + 3);
        table.setAtIndex(ADDRESS, 0, QUERY.stub());
        table.setAtIndex(ADDRESS, 1, ADD.stub());
        table.setAtIndex(ADDRESS, 2, RELEASE.stub());
        for (int i = 0; i < slots.length; i++) table.setAtIndex(ADDRESS, i + 3L, slots[i].stub());
    }
}
