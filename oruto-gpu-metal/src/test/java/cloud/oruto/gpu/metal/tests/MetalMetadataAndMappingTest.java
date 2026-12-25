package cloud.oruto.gpu.metal.tests;

import cloud.oruto.gpu.metal.*;
import cloud.oruto.gpu.metal.internal.*;
import cloud.oruto.gpu.metal.internal.MetalBlendMapper.Factors;
import cloud.oruto.spi.gpu.*;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static cloud.oruto.gpu.metal.internal.MetalStructs.*;
import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the portable ABI contracts without linking a single system symbol.
@NotNullByDefault
class MetalMetadataAndMappingTest {
    /// Every downcall must match the checked-in AOT manifest.
    @Test void metadata() throws IOException {
        String path = "META-INF/native-image/cloud.oruto/oruto-gpu-metal/reachability-metadata.json";
        try (@Nullable InputStream stream = MetalGpuHal.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            var json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(MetalObjc.metadata(), json);
            assertFalse(json.contains("reflection"));
        }
    }

    /// Discovery and HAL construction are safe even on hosts with no Metal framework.
    @Test void provider() {
        var provider = ServiceLoader.load(GpuHalProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("metal")).findFirst().orElseThrow();
        assertEquals(GpuBackendKind.METAL, provider.kind());
        assertEquals(100, provider.priority());
        assertInstanceOf(MetalGpuHal.class, provider.create());
        assertTrue(MetalGpuHalProvider.isAvailable("Mac OS X", 8));
        assertTrue(MetalGpuHalProvider.isAvailable("macOS", 8));
        assertFalse(MetalGpuHalProvider.isAvailable("Mac OS X", 4));
        assertFalse(MetalGpuHalProvider.isAvailable("Linux", 8));
        assertFalse(MetalGpuHalProvider.isAvailable("Windows 11", 8));
        assertEquals(MetalGpuHalProvider.isAvailable(System.getProperty("os.name"), ADDRESS.byteSize()), provider.isAvailable());
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class, MetalGpuHal::createDefault);
    }

    /// Only eight-bit color attachments perform automatic sRGB conversion.
    @Test void formats() {
        for (var format : GpuTextureFormat.values()) {
            int linear = switch (format) {
                case RGBA8_UNORM -> 70;
                case BGRA8_UNORM -> 80;
                case R8_UNORM -> 10;
                case RGBA16_FLOAT -> 115;
                case DEPTH32_FLOAT -> 252;
            };
            int usage = GpuTextureUsage.SAMPLED.mask();
            assertEquals(linear, MetalFormats.pixelFormat(format, usage));
            assertEquals(linear == 70 || linear == 80 ? linear + 1 : linear,
                    MetalFormats.pixelFormat(format, usage | GpuTextureUsage.RENDER_TARGET.mask()));
        }
    }

    /// All four blend factors and the shader branch must agree with the pipeline contract.
    @Test void blend() {
        var layer = GpuPipelineKind.LAYER_COMPOSITE;
        for (var mode : GpuBlendState.values()) {
            var expected = switch (mode) {
                case DUAL_SOURCE_LCD -> new Factors(1, 16, 1, 18);
                case SRC_OVER_PREMULTIPLIED -> new Factors(1, 5, 1, 5);
                case MULTIPLY, OVERLAY, DARKEN, LIGHTEN, SRC -> new Factors(1, 0, 1, 0);
                case CLEAR -> new Factors(0, 0, 0, 0);
                case DST_OVER -> new Factors(9, 1, 9, 1);
                case SRC_IN -> new Factors(8, 0, 8, 0);
                case DST_IN -> new Factors(0, 4, 0, 4);
                case SRC_OUT -> new Factors(9, 0, 9, 0);
                case DST_OUT -> new Factors(0, 5, 0, 5);
                case SRC_ATOP -> new Factors(8, 5, 8, 5);
                case PLUS -> new Factors(1, 1, 1, 1);
                case SCREEN -> new Factors(1, 3, 1, 5);
            };
            assertEquals(expected, MetalBlendMapper.factors(mode));
            int operation = switch (mode) {
                case CLEAR -> -1;
                case MULTIPLY -> 1;
                case OVERLAY -> 2;
                case DARKEN -> 3;
                case LIGHTEN -> 4;
                default -> 0;
            };
            assertEquals(operation, MetalBlendMapper.advanced(layer, mode));
            assertEquals(mode == GpuBlendState.CLEAR ? GpuBlendState.DST_OUT : mode, MetalBlendMapper.effective(layer, mode));
        }
        assertEquals(0, MetalBlendMapper.advanced(GpuPipelineKind.SDF_BOX, GpuBlendState.CLEAR));
        assertThrows(UnsupportedOperationException.class,
                () -> MetalBlendMapper.advanced(GpuPipelineKind.SDF_BOX, GpuBlendState.MULTIPLY));
    }

    /// Checks native member offsets and concrete argument bytes for both 64-bit ABIs.
    @Test void layouts() {
        assertEquals(24, ORIGIN.byteSize());
        assertEquals(24, SIZE.byteSize());
        assertEquals(48, REGION.byteSize());
        assertEquals(48, VIEWPORT.byteSize());
        assertEquals(32, SCISSOR.byteSize());
        assertEquals(32, CLEAR_COLOR.byteSize());
        assertEquals(16, CG_SIZE.byteSize());
        assertEquals(16, ORIGIN.byteOffset(groupElement("z")));
        assertEquals(16, SIZE.byteOffset(groupElement("depth")));
        assertEquals(24, REGION.byteOffset(groupElement("size")));
        assertEquals(40, VIEWPORT.byteOffset(groupElement("zfar")));
        assertEquals(24, SCISSOR.byteOffset(groupElement("height")));
        assertEquals(24, CLEAR_COLOR.byteOffset(groupElement("alpha")));
        try (var arena = Arena.ofConfined()) {
            assertArrayEquals(new long[]{0, 0, 0}, origin(arena).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{5, 9, 1}, size(arena, 5, 9).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{1, 2, 0, 3, 4, 1}, region(arena, 1, 2, 3, 4).toArray(JAVA_LONG));
            assertArrayEquals(new long[]{5, 6, 7, 8}, scissor(arena, 5, 6, 7, 8).toArray(JAVA_LONG));
            assertArrayEquals(new double[]{1, 2, 3, 4, 0, 1},
                    viewport(arena, new GpuViewport(1, 2, 3, 4)).toArray(JAVA_DOUBLE));
            assertArrayEquals(new double[]{.1, .2, .3, .4}, clearColor(arena, .1, .2, .3, .4).toArray(JAVA_DOUBLE));
            assertArrayEquals(new double[]{125, 240}, drawableSize(arena, 125, 240).toArray(JAVA_DOUBLE));
        }
    }
}
