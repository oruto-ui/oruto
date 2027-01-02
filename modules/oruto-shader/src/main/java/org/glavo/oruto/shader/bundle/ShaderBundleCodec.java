package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.emit.SPIRVVerifier;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static java.nio.charset.StandardCharsets.UTF_8;

/// OSHD version one. Big-endian lengths and counts occupy four bytes, enum tags one.
/// The header contains magic, a two-byte version and the 32-byte source digest.
/// UTF-8 strings and binary blobs carry byte lengths. Empty payload keys denote shared code.
@NotNullByDefault
public final class ShaderBundleCodec {
    /// OSHD in network byte order.
    private static final int MAGIC = 0x4f534844;
    /// Independent cursor over borrowed bytes.
    private final ByteBuffer input;

    /// Decoding never retains the caller's segment.
    private ShaderBundleCodec(ByteBuffer input) { this.input = input; }

    /// Writes metadata and binaries in stable declaration order.
    public static byte[] encode(ShaderBundle bundle) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeShort(1);
            out.write(bundle.sourceDigestSha256());
            text(out, bundle.bundleName());
            out.writeInt(bundle.entries().size());
            for (var entry : bundle.entries().values()) {
                text(out, entry.name());
                out.writeByte(entry.stage().ordinal());
                out.writeInt(entry.uniformSizeBytes());
                out.writeInt(entry.uniforms().size());
                for (var f : entry.uniforms()) {
                    text(out, f.name());
                    out.writeByte(f.type().ordinal());
                    out.writeInt(f.offsetBytes());
                    out.writeInt(f.sizeBytes());
                }
                out.writeInt(entry.bindings().size());
                for (var b : entry.bindings()) {
                    text(out, b.name());
                    out.writeByte(b.kind().ordinal());
                    out.writeInt(b.set());
                    out.writeInt(b.binding());
                    out.writeInt(b.hlslRegister());
                }
                out.writeInt(entry.vertexInputs().size());
                for (var a : entry.vertexInputs()) {
                    text(out, a.semanticName());
                    out.writeInt(a.semanticIndex());
                    out.writeInt(a.location());
                    out.writeByte(a.type().ordinal());
                    out.writeInt(a.offsetBytes());
                    out.writeBoolean(a.perInstance());
                }
            }
            out.writeInt(bundle.payloads().size());
            for (var p : bundle.payloads().entrySet()) {
                text(out, p.getKey().entry());
                out.writeByte(p.getKey().target().ordinal());
                out.writeInt(p.getValue().length);
                out.write(p.getValue());
            }
        } catch (IOException impossible) {
            throw new AssertionError(impossible);
        }
        return bytes.toByteArray();
    }

    /// Writes standard UTF-8 rather than Java modified UTF-8.
    private static void text(DataOutputStream out, String text) throws IOException {
        byte[] data = text.getBytes(UTF_8);
        out.writeInt(data.length);
        out.write(data);
    }

    /// Rejects malformed tables, unknown tags, truncation and trailing data.
    public static ShaderBundle decode(byte @Unmodifiable [] bytes) {
        return decode(MemorySegment.ofArray(bytes));
    }

    /// Supports both mapped and heap-backed bundles.
    public static ShaderBundle decode(MemorySegment bytes) {
        check(bytes.byteSize() <= Integer.MAX_VALUE);
        try {
            return new ShaderBundleCodec(bytes.asByteBuffer()).read();
        } catch (java.nio.BufferUnderflowException | CharacterCodingException ex) {
            throw new IllegalArgumentException("Truncated or malformed OSHD bundle", ex);
        }
    }

    /// Common corruption diagnostic.
    private static void check(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Invalid OSHD bundle");
    }

    /// Rejects negative sizes and indices.
    private int number() {
        int n = input.getInt();
        check(n >= 0);
        return n;
    }

    /// No table or blob can contain more items than remaining bytes.
    private int count() {
        int n = number();
        check(n <= input.remaining());
        return n;
    }

    /// Reads an enum without reflective lookup.
    private <T> T tag(T[] values) {
        int i = Byte.toUnsignedInt(input.get());
        check(i < values.length);
        return values[i];
    }

    /// Decodes a bounded UTF-8 string without replacement characters.
    private String text() throws CharacterCodingException {
        int n = count();
        var slice = input.slice(input.position(), n);
        input.position(input.position() + n);
        return UTF_8.newDecoder().decode(slice).toString();
    }

    /// Names in reflection are never empty.
    private String name() throws CharacterCodingException {
        String s = text();
        check(!s.isBlank());
        return s;
    }

    /// Validates each field range and descriptor namespace before exposing metadata.
    private ShaderEntryReflection entry() throws CharacterCodingException {
        String name = name();
        var stage = tag(ShaderStage.values());
        int size = number();
        check(size % 16 == 0);
        var fields = new ArrayList<UniformFieldReflection>();
        int end = 0;
        for (int i = count(); i > 0; i--) {
            var field = new UniformFieldReflection(name(), tag(ShaderType.values()), number(), number());
            check(field.offsetBytes() >= end && field.offsetBytes() % field.type().std140Alignment() == 0
                    && field.sizeBytes() == field.type().std140Size() && field.offsetBytes() <= size - field.sizeBytes());
            end = field.offsetBytes() + field.sizeBytes();
            fields.add(field);
        }
        var resources = new ArrayList<ResourceBindingReflection>();
        var slots = new HashSet<Long>();
        var registers = new HashSet<Long>();
        var names = new HashSet<String>();
        for (int i = count(); i > 0; i--) {
            var b = new ResourceBindingReflection(name(), tag(ResourceKind.values()), number(), number(), number());
            long file = switch (b.kind()) {
                case UNIFORM_BUFFER -> 0;
                case SAMPLED_IMAGE, DEPTH_IMAGE, READ_ONLY_STORAGE_BUFFER -> 1;
                case SAMPLER, COMPARISON_SAMPLER -> 2;
                case STORAGE_BUFFER, STORAGE_IMAGE -> 3;
            };
            check(slots.add(((long) b.set() << 32) | b.binding()) && names.add(b.name())
                    && registers.add((file << 32) | b.hlslRegister()));
            resources.add(b);
        }
        var attributes = new ArrayList<VertexAttributeReflection>();
        var locations = new HashSet<Integer>();
        int offset = 0;
        for (int i = count(); i > 0; i--) {
            String semantic = name();
            int index = number(), location = number();
            var type = tag(ShaderType.values());
            check(stage == ShaderStage.VERTEX && locations.add(location) && number() == offset);
            int flag = Byte.toUnsignedInt(input.get());
            check(flag <= 1);
            attributes.add(new VertexAttributeReflection(semantic, index, location, type, offset, flag != 0));
            offset += type.componentCount() * 4;
        }
        return new ShaderEntryReflection(name, stage, size, fields, resources, attributes);
    }

    /// The shared source is stored once regardless of entry count.
    private ShaderBundle read() throws CharacterCodingException {
        check(input.getInt() == MAGIC && input.getShort() == 1);
        byte[] digest = new byte[32];
        input.get(digest);
        String name = name();
        var entries = new LinkedHashMap<String, ShaderEntryReflection>();
        for (int i = count(); i > 0; i--) {
            var e = entry();
            check(entries.put(e.name(), e) == null);
        }
        check(!entries.isEmpty());
        var payloads = new LinkedHashMap<ShaderBundle.Key, byte @Unmodifiable []>();
        var covered = new HashSet<String>();
        for (int i = count(); i > 0; i--) {
            String key = text();
            var target = tag(ShaderTarget.values());
            check(key.isEmpty() || entries.containsKey(key));
            byte[] data = new byte[count()];
            check(data.length != 0);
            input.get(data);
            if (target == ShaderTarget.SPIRV_1_3) {
                check(!key.isEmpty());
                SPIRVVerifier.verifyEntry(data, key, entries.get(key).stage());
            } else if (target == ShaderTarget.DXBC_5_0) {
                check(!key.isEmpty());
                DXBCVerifier.verifyEntry(data, entries.get(key).stage());
            } else UTF_8.newDecoder().decode(ByteBuffer.wrap(data));
            check(payloads.put(new ShaderBundle.Key(key, target), data) == null);
            covered.add(key);
        }
        check(!input.hasRemaining() && (covered.contains("") || covered.containsAll(entries.keySet())));
        return new ShaderBundle(name, digest, entries, payloads);
    }
}
