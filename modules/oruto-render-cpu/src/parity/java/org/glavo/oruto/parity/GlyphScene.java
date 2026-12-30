package org.glavo.oruto.parity;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.core.scene.*;
import org.glavo.oruto.font.*;
import org.glavo.oruto.image.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.text.ProceduralGlyphs;
import java.lang.foreign.*;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One in-memory CFF face with legacy layers, gradient paints and a real CBDT strike.
@NotNullByDefault
public final class GlyphScene {
    /// Physical dimensions.
    public static final int W = 192, H = 52;
    /// Test image key.
    private static final ImageResourceId IMAGE = new ImageResourceId(1);
    /// In-memory PNG pixels shared with the upload callback.
    public final MemorySegment pixels;
    /// Compact face.
    private final FontFace face;
    /// Common draw list.
    public final Scene scene;

    /// Packs byte operands.
    private static byte[] bytes(int... values) {
        var result = new byte[values.length];
        for (int i = 0; i < values.length; i++) result[i] = (byte) values[i];
        return result;
    }

    /// Prepares a real font, decodes the bitmap from its table and records every glyph mode.
    public GlyphScene() {
        var codecs = ImageCodecRegistry.createDefault();
        byte[] png;
        try (var source = PixelBuffer.wrapBorrowed(MemorySegment.ofArray(bytes(0,255,0,255)),1,1,4,
                PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            png = codecs.encodeToBytes(ImageFormat.PNG,source,EncodeOptions.defaults());
        }
        face = font(png);
        var bitmap = Objects.requireNonNull(face.findBitmapGlyph(3,1));
        try (var image = codecs.decode(bitmap.data())) {
            pixels = MemorySegment.ofArray(image.segment().toArray(ValueLayout.JAVA_BYTE));
        }
        var list = DisplayList.record(c -> {
            for (int i = 0; i < 6; i++) {
                float size = i == 3 ? 24 : 32;
                var run = GlyphRun.of(new FontResourceId(1),size,new int[] {i},new float[1],new float[1],
                        new Rect(0,-size,size,size));
                c.drawGlyphRun(run, 3.25f + i*31, 36, Brush.solid(Color.WHITE));
            }
        });
        scene = Scene.of(1,new Size(W,H),1,Color.BLACK,new DisplayListNode(1,Point.ZERO,list));
    }

    /// Writes the required tables with sorted tags and aligned absolute offsets.
    private static FontFace font(byte[] png) {
        var tables = new TreeMap<String,byte[]>();
        tables.put("head", ByteBuffer.allocate(54).putShort(18,(short)1000).putInt(40,800<<16|800).array());
        tables.put("maxp", bytes(0,0,80,0,0,6));
        tables.put("hhea", ByteBuffer.allocate(36).putInt(4,800<<16|0xff38).putShort(34,(short)1).array());
        tables.put("hmtx", ByteBuffer.allocate(14).putInt(800<<16).array());
        byte[] code = bytes(139,139,21,139,249,80,248,136,139,139,253,80,8,14);
        var cff = ByteBuffer.allocate(31+6*code.length);
        cff.put(bytes(1,0,4,1,0,1,1,1,2,65,0,1,1,1,3,160,17,0,0,0,0,0,6,1));
        for (int i = 0; i <= 6; i++) cff.put((byte)(1+i*code.length));
        for (int i = 0; i < 6; i++) cff.put(code);
        tables.put("CFF ", cff.array());
        tables.put("CPAL", bytes(0,0,0,2,0,1,0,2,0,0,0,14,0,0,0,0,255,255,255,0,0,255));
        var colr = ByteBuffer.allocate(128);
        colr.putShort((short)1).putShort((short)1).putInt(34).putInt(40).putShort((short)1)
                .putInt(44).position(34);
        colr.put(bytes(0,1,0,0,0,1,0,0,0,0)).putInt(1).putShort((short)2).putInt(10);
        colr.put(bytes(10,0,0,6,0,0,4,0,0,16,0,0,0,0,1,244,0,0,0,0,1,244,
                0,0,2,0,0,0,0,64,0,64,0,0,1,64,0));
        tables.put("COLR", colr.array());
        var cbdt = ByteBuffer.allocate(13+png.length).putInt(0x30000).put(bytes(1,1,0,1,1)).putInt(png.length).put(png);
        tables.put("CBDT", cbdt.array());
        var cblc = ByteBuffer.allocate(80).putInt(0x30000).putInt(1).putInt(56).putInt(24).putInt(1);
        cblc.position(48).put(bytes(0,3,0,3,1,1,32,1,0,3,0,3,0,0,0,8,0,1,0,17)).putInt(4).putInt(0).putInt(9+png.length);
        tables.put("CBLC", cblc.array());
        var sfnt = ByteBuffer.allocate(2048).putInt(0x4f54544f).putShort((short)tables.size()).position(12);
        int offset = 12+16*tables.size();
        for (var e : tables.entrySet()) {
            sfnt.putInt(TableTag.of(e.getKey()).value()).putInt(0).putInt(offset).putInt(e.getValue().length);
            sfnt.put(offset,e.getValue());
            offset += (e.getValue().length+3)&~3;
        }
        return FontFace.parse(MemorySegment.ofArray(sfnt.array()));
    }

    /// Replays a vector graph or positions a decoded strike.
    public @Nullable DisplayList color(FontResourceId id, int glyph, float size, Color foreground) {
        if (glyph == 3) return ColorGlyphArtwork.bitmap(Objects.requireNonNull(face.findBitmapGlyph(3,1)),IMAGE,size,false);
        return ColorGlyphArtwork.vector(face,glyph,size,0,foreground);
    }

    /// Emits CFF or terminal outlines.
    public boolean outline(FontResourceId id, int glyph, float size, PathSink sink) {
        var pen = new OutlineAdapter(sink);
        if (glyph < 4) return face.emitOutline(glyph,size,true,pen);
        return ProceduralGlyphs.emit(glyph == 4 ? 0x2500 : 0x28ff,24,12,2,pen);
    }

    /// Verifies independent colors, nonempty regions and PNG round-trip.
    public byte[] cpu() {
        var bytes = new byte[W*H*4];
        var data = MemorySegment.ofArray(bytes);
        var target = CPURenderTarget.of(data,W,H,W*4,ScenePixelFormat.RGBA8_UNORM,SceneAlphaMode.OPAQUE,ColorSpace.SRGB);
        new CPURenderer().render(scene,target,new SceneRenderResources(id -> new SceneImageView(pixels,1,1,4,
                ScenePixelFormat.RGBA8_UNORM,SceneAlphaMode.STRAIGHT,ColorSpace.SRGB),this::outline,this::color));
        for (int i = 0; i < 6; i++) {
            int[] sum = new int[3];
            for (int y = 0; y < H; y++) for (int x = 31*i; x < 31*i+31; x++) {
                for (int k = 0; k < 3; k++) sum[k] += bytes[4*(y*W+x)+k]&255;
            }
            assertTrue(sum[0]+sum[1]+sum[2] > 1000, "Missing glyph " + i);
            if (i == 1) assertTrue(sum[0] > 0 && sum[2] == 0);
            if (i == 2) assertTrue(sum[0] > 0 && sum[2] > 0);
            if (i == 3) assertTrue(sum[1] > 0 && sum[0] == 0);
        }
        var codecs = ImageCodecRegistry.createDefault();
        try (var source = PixelBuffer.wrapBorrowed(data,W,H,W*4,PixelFormat.RGBA8_UNORM,AlphaMode.OPAQUE,ColorSpace.SRGB);
             var decoded = codecs.decode(MemorySegment.ofArray(codecs.encodeToBytes(ImageFormat.PNG,source,EncodeOptions.defaults())))) {
            assertEquals(-1,data.mismatch(decoded.segment()));
        }
        return bytes;
    }
}
