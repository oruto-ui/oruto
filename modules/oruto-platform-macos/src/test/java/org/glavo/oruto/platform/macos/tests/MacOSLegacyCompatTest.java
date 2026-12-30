package org.glavo.oruto.platform.macos.tests;

import org.glavo.oruto.platform.macos.MacOSPlatformHost;
import org.glavo.oruto.platform.macos.internal.MacOSBackdropMapper;
import org.glavo.oruto.platform.macos.internal.MacOSObjc;
import org.glavo.oruto.platform.macos.internal.MacOSVersion;
import org.glavo.oruto.spi.surface.WindowBackdrop;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Release boundaries and native signatures independent of the host SDK.
@NotNullByDefault
class MacOSLegacyCompatTest {
    /// Compares numeric components across the change from 10.x to annual releases.
    @Test void releases() {
        for (var version : List.of(new MacOSVersion(10, 9, 5), new MacOSVersion(10, 10, 5),
                new MacOSVersion(10, 11, 6), new MacOSVersion(10, 12, 6), new MacOSVersion(10, 13, 6),
                new MacOSVersion(10, 14, 6), new MacOSVersion(10, 15, 7), new MacOSVersion(11, 7, 10),
                new MacOSVersion(15, 2, 0), new MacOSVersion(26, 0, 0))) {
            int major = version.major(), minor = version.minor(), patch = version.patch();
            assertEquals(version, MacOSVersion.parse(major + "." + minor + (patch == 0 ? "" : "." + patch)));
            assertTrue(version.isAtLeast(major, minor));
            assertTrue(version.isAtLeast(major, minor, patch));
            assertTrue(version.isAtLeast(major - 1, 99, 99));
            assertFalse(version.isAtLeast(major, minor, patch + 1));
            assertFalse(version.isAtLeast(major, minor + 1));
            assertFalse(version.isAtLeast(major + 1, 0));
        }
        assertTrue(MacOSVersion.parse("10.13.2").isAtLeast(10, 13, 2));
        assertFalse(MacOSVersion.parse("10.13.1").isAtLeast(10, 13, 2));
        assertEquals(new MacOSVersion(15, 0, 0), MacOSVersion.parse(" 15 "));
    }

    /// Invalid properties cannot enable optional APIs.
    @Test void malformed() {
        var unknown = new MacOSVersion(0, 0, 0);
        assertEquals(unknown, MacOSVersion.parse(null));
        for (var value : List.of("", " ", "macOS", "-1.0", "10..4", "10.13.", "10.14.x", "26.0.1.2", "99999999999"))
            assertEquals(unknown, MacOSVersion.parse(value), value);
    }

    /// Nil selectors and non-Mac releases require no native access.
    @Test void portableProbes() {
        assertFalse(MacOSObjc.responds(MemorySegment.NULL, "effectiveAppearance"));
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac")) {
            assertEquals(MacOSVersion.parse(System.getProperty("os.version")), MacOSVersion.current());
            assertSame(MacOSVersion.current(), MacOSVersion.current());
        }
    }

    /// Mavericks can clear an effect, Yosemite adds classic materials and Mojave adds semantic ones.
    @Test void materials() {
        for (var value : WindowBackdrop.values()) {
            var mavericks = MacOSVersion.parse("10.9.5");
            assertEquals(value == WindowBackdrop.NONE, MacOSBackdropMapper.isBackdropSupported(value, mavericks));
            assertEquals(0, MacOSBackdropMapper.material(value, mavericks));
            for (int minor = 10; minor <= 13; minor++) {
                var release = new MacOSVersion(10, minor, 0);
                assertTrue(MacOSBackdropMapper.isBackdropSupported(value, release));
                long classic = switch (value) {
                    case NONE -> 0;
                    case MICA -> 1;
                    case MICA_ALT -> 3;
                    case ACRYLIC, LIQUID_GLASS -> 2;
                };
                assertEquals(classic, MacOSBackdropMapper.material(value, release));
            }
            long modern = switch (value) {
                case NONE -> 0;
                case MICA -> 12;
                case MICA_ALT -> 21;
                case ACRYLIC, LIQUID_GLASS -> 13;
            };
            assertEquals(modern, MacOSBackdropMapper.material(value));
            for (var release : List.of("10.14", "10.15.7", "11.0", "15.2", "26.0"))
                assertEquals(modern, MacOSBackdropMapper.material(value, MacOSVersion.parse(release)));
        }
    }

    /// Includes the three NSInteger fields of NSOperatingSystemVersion.
    @Test void metadata() throws IOException {
        try (var stream = Objects.requireNonNull(MacOSPlatformHost.class.getResourceAsStream(
                "/META-INF/native-image/org.glavo.oruto/oruto-platform-macos/reachability-metadata.json"))) {
            var json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(json.contains("struct(long long, long long, long long)"));
            assertEquals(MacOSObjc.metadata(), json);
        }
    }
}
