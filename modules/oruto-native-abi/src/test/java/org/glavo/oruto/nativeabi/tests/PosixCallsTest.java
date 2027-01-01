package org.glavo.oruto.nativeabi.tests;

import org.glavo.oruto.nativeabi.PosixCalls;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link PosixCalls} descriptor contracts across Linux and BSD/macOS {@code nfds_t} widths.
final class PosixCallsTest {
    @Test void pollAndIoctlDescriptorsMatchPlatformAbi() {
        var linuxPoll = PosixCalls.pollDescriptor(true);
        assertEquals(JAVA_LONG, linuxPoll.argumentLayouts().get(1));

        var bsdPoll = PosixCalls.pollDescriptor(false);
        assertEquals(JAVA_INT, bsdPoll.argumentLayouts().get(1));

        var ioctl = PosixCalls.ioctlDescriptor();
        assertEquals(3, ioctl.argumentLayouts().size());
        assertEquals(JAVA_LONG, ioctl.argumentLayouts().get(1));
        assertNotNull(PosixCalls.IOCTL_VARIADIC_OPTION);
        assertTrue(PosixCalls.errnoLayout().byteSize() >= 4L);
        assertTrue(PosixCalls.errnoOffset() >= 0L);
    }
}
