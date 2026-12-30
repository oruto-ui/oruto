package org.glavo.oruto.image.system.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.png.PNGImageCodecProvider;
import org.glavo.oruto.image.png.PNGImageDecoder;
import org.glavo.oruto.image.system.SystemImageCodecProvider;
import org.junit.jupiter.api.Test;

/// Verifies deterministic precedence: pure-Java codecs (priority 100) beat system codecs (priority -100).
final class SystemImagePriorityCoexistenceTest {
    @Test
    void pureJavaPngWinsOverSystemFallbackWhileSystemCoversRemainingFormats() {
        var png = new PNGImageCodecProvider();
        var sys = new SystemImageCodecProvider();
        assertEquals(100, png.priority());
        assertEquals(-100, sys.priority());
        assertEquals("system", sys.id());

        var registry = ImageCodecRegistry.createDefault();
        assertInstanceOf(PNGImageDecoder.class, registry.findDecoder(ImageFormat.PNG));

        if (!sys.decoders().isEmpty()) {
            assertNotNull(registry.findDecoder(ImageFormat.BMP));
            assertNotNull(registry.findDecoder(ImageFormat.GIF));
            assertNotNull(registry.findDecoder(ImageFormat.WEBP));
        }
    }
}
