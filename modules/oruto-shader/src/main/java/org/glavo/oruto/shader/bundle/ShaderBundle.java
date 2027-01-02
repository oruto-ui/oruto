package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.emit.*;
import org.glavo.oruto.shader.ir.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.nio.charset.StandardCharsets.UTF_8;

/// Immutable compiler output. All stages share one source payload per text target.
@NotNullByDefault
public final class ShaderBundle {
    /// Stable offline asset name.
    private final String name;
    /// SHA-256 of the structured source.
    private final byte @Unmodifiable [] digest;
    /// Entry metadata in source order.
    private final @Unmodifiable Map<String, ShaderEntryReflection> entries;
    /// Shared source and individual entry binaries, privately owned.
    private final @Unmodifiable Map<Key, byte @Unmodifiable []> data;

    /// An empty entry name denotes a module-wide payload.
    @NotNullByDefault
    record Key(String entry, ShaderTarget target) {}

    /// Takes ownership of fresh arrays from the compiler or decoder.
    ShaderBundle(String name, byte @Unmodifiable [] digest, Map<String, ShaderEntryReflection> entries,
                 Map<Key, byte @Unmodifiable []> data) {
        this.name = name;
        this.digest = digest;
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        this.data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    /// Compiles the open targets once, retaining declaration order for deterministic encoding.
    public static ShaderBundle compile(String name, ShaderModule module) {
        ShaderValidator.validate(module);
        var entries = new LinkedHashMap<String, ShaderEntryReflection>();
        var data = new LinkedHashMap<Key, byte @Unmodifiable []>();
        data.put(new Key("", ShaderTarget.HLSL_SM_5_0), HLSLEmitter.emit(module).getBytes(UTF_8));
        data.put(new Key("", ShaderTarget.WGSL), WGSLEmitter.emit(module).getBytes(UTF_8));
        data.put(new Key("", ShaderTarget.MSL_2_1), MSLEmitter.emit(module).getBytes(UTF_8));
        for (var function : module.functions()) {
            if (function.stage() == null) continue;
            var entry = ShaderEntryReflection.of(module, function);
            entries.put(entry.name(), entry);
            byte[] code = SPIRVEmitter.emit(module, entry.name());
            SPIRVVerifier.verifyEntry(code, entry.name(), entry.stage());
            data.put(new Key(entry.name(), ShaderTarget.SPIRV_1_3), code);
            byte[] dxbc = DXBCEmitter.emit(module, entry.name());
            DXBCVerifier.verifyEntry(dxbc, entry.stage());
            data.put(new Key(entry.name(), ShaderTarget.DXBC_5_0), dxbc);
            if (entry.stage() == ShaderStage.COMPUTE) {
                data.put(new Key(entry.name(), ShaderTarget.GLSL_430),
                        GLSLEmitter.emit(module, entry.name(), GLSLProfile.GLSL_430).getBytes(UTF_8));
            } else {
                data.put(new Key(entry.name(), ShaderTarget.GLSL_330),
                        GLSLEmitter.emit(module, entry.name(), GLSLProfile.GLSL_330).getBytes(UTF_8));
                data.put(new Key(entry.name(), ShaderTarget.ESSL_3_0),
                        GLSLEmitter.emit(module, entry.name(), GLSLProfile.ESSL_300).getBytes(UTF_8));
            }
        }
        if (name.isBlank() || entries.isEmpty()) throw new IllegalArgumentException("Expected named bundle with entries");
        return new ShaderBundle(name, sourceDigest(module), entries, data);
    }

    /// Hashes ordered declarations and expression trees independently of target formatting.
    public static byte[] sourceDigest(ShaderModule module) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(CanonicalSource.encode(module));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /// Asset label.
    public String bundleName() { return name; }

    /// Returns a defensive copy of the source identity.
    public byte[] sourceDigestSha256() { return digest.clone(); }

    /// Metadata indexed by the exact backend entry name.
    public @Unmodifiable Map<String, ShaderEntryReflection> entries() { return entries; }

    /// Exposes trusted storage only within the codec package.
    @Unmodifiable Map<Key, byte @Unmodifiable []> payloads() { return data; }

    /// Returns an independent copy of the requested binary or shared source.
    public byte[] payload(String entryName, ShaderTarget target) {
        if (!entries.containsKey(entryName)) throw new IllegalArgumentException("Unknown entry: " + entryName);
        byte @Nullable [] bytes = data.get(new Key(entryName, target));
        if (bytes == null) bytes = data.get(new Key("", target));
        if (bytes == null) throw new IllegalArgumentException("Missing target: " + target);
        return bytes.clone();
    }
}
