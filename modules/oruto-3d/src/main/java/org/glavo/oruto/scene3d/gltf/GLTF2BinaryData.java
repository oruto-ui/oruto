package org.glavo.oruto.scene3d.gltf;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.glavo.oruto.scene3d.math.Mat4;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decodes glTF 2.0 buffers, {@code bufferView} slices, and {@code accessor} streams including normalized integers,
/// interleaved {@code byteStride}, omitted {@code bufferView} zero-fill, and {@code sparse} accessor overrides.
@NotNullByDefault
final class GLTF2BinaryData {
    /// glTF signed 8-bit integer component type.
    static final int COMPONENT_BYTE = 5120;
    /// glTF unsigned 8-bit integer component type.
    static final int COMPONENT_UNSIGNED_BYTE = 5121;
    /// glTF signed 16-bit integer component type.
    static final int COMPONENT_SHORT = 5122;
    /// glTF unsigned 16-bit integer component type.
    static final int COMPONENT_UNSIGNED_SHORT = 5123;
    /// glTF unsigned 32-bit integer component type.
    static final int COMPONENT_UNSIGNED_INT = 5125;
    /// glTF IEEE 754 32-bit floating-point component type.
    static final int COMPONENT_FLOAT = 5126;

    /// Parsed buffer view metadata.
    @NotNullByDefault
    record BufferView(int bufferIndex, int byteOffset, int byteLength, int byteStride) {}

    /// Parsed accessor metadata.
    @NotNullByDefault
    record Accessor(
            @Nullable Integer bufferViewIndex,
            int byteOffset,
            int componentType,
            boolean normalized,
            int count,
            String type,
            int componentCount,
            @Nullable Sparse sparse
    ) {}

    /// Parsed sparse accessor override metadata.
    @NotNullByDefault
    record Sparse(
            int count,
            int indicesBufferView,
            int indicesByteOffset,
            int indicesComponentType,
            int valuesBufferView,
            int valuesByteOffset
    ) {}

    /// Decoded raw buffer payloads.
    private final byte[][] buffers;
    /// Parsed buffer views.
    private final BufferView[] bufferViews;
    /// Parsed accessors.
    private final Accessor[] accessors;
    /// Cumulative decoded bytes across buffers and embedded/external images.
    private long totalDecodedBytes;
    /// Configured upper bound on cumulative buffer bytes.
    private final long maxTotalBufferBytes;

    /// Constructs a validated binary data table.
    private GLTF2BinaryData(byte[][] buffers, BufferView[] bufferViews, Accessor[] accessors,
                            long totalDecodedBytes, long maxTotalBufferBytes) {
        this.buffers = buffers;
        this.bufferViews = bufferViews;
        this.accessors = accessors;
        this.totalDecodedBytes = totalDecodedBytes;
        this.maxTotalBufferBytes = maxTotalBufferBytes;
    }

    /// Parses root {@code buffers}, {@code bufferViews}, and {@code accessors} with strict bounds validation.
    static GLTF2BinaryData parse(Map<String, @Nullable Object> root,
                                 byte @Nullable [] glbBinChunk,
                                 @Nullable Function<String, byte @Nullable []> resourceResolver,
                                 GLTF2LoadOptions options) throws GLTF2Exception {
        long totalBytes = 0L;
        long maxBytes = options.maxTotalBufferBytes();

        @Nullable List<@Nullable Object> bufferList = GLTF2JSON.optArray(root, "buffers", "root");
        byte[][] buffers;
        if (bufferList == null) {
            buffers = new byte[0][];
        } else {
            buffers = new byte[bufferList.size()][];
            for (int i = 0; i < bufferList.size(); i++) {
                String ctx = "buffers[" + i + "]";
                Map<String, @Nullable Object> bufObj = GLTF2JSON.asObject(bufferList.get(i), ctx);
                long declaredLen = GLTF2JSON.requireLong(bufObj, "byteLength", ctx);
                if (declaredLen < 0L) {
                    throw new GLTF2Exception(ctx + ".byteLength must be non-negative: " + declaredLen);
                }
                if (declaredLen > maxBytes) {
                    throw new GLTF2Exception(ctx + ".byteLength (" + declaredLen
                            + ") exceeds maxTotalBufferBytes (" + maxBytes + ")");
                }
                @Nullable String uri = GLTF2JSON.optString(bufObj, "uri", ctx);
                byte[] data;
                if (uri == null) {
                    if (i == 0 && glbBinChunk != null) {
                        data = glbBinChunk;
                    } else {
                        throw new GLTF2Exception(ctx + " omits uri without a GLB BIN chunk");
                    }
                } else if (isDataUri(uri)) {
                    data = decodeDataUri(uri, totalBytes, maxBytes, ctx);
                } else {
                    String safeUri = GLTF2Loader.validateExternalUri(uri, ctx);
                    if (resourceResolver == null) {
                        throw new GLTF2Exception(ctx + " references external URI '" + safeUri
                                + "' without a resource resolver");
                    }
                    @Nullable byte[] resolved = resourceResolver.apply(safeUri);
                    if (resolved == null) {
                        throw new GLTF2Exception(ctx + " external URI could not be resolved: " + safeUri);
                    }
                    data = resolved;
                }
                if (data.length < declaredLen) {
                    throw new GLTF2Exception(ctx + " data length (" + data.length
                            + ") is shorter than declared byteLength (" + declaredLen + ")");
                }
                totalBytes = addCheckedBytes(totalBytes, data.length, maxBytes, ctx);
                buffers[i] = data;
            }
        }

        @Nullable List<@Nullable Object> viewList = GLTF2JSON.optArray(root, "bufferViews", "root");
        BufferView[] bufferViews;
        if (viewList == null) {
            bufferViews = new BufferView[0];
        } else {
            bufferViews = new BufferView[viewList.size()];
            for (int i = 0; i < viewList.size(); i++) {
                String ctx = "bufferViews[" + i + "]";
                Map<String, @Nullable Object> viewObj = GLTF2JSON.asObject(viewList.get(i), ctx);
                int bufferIndex = GLTF2JSON.requireInt(viewObj, "buffer", ctx);
                if (bufferIndex < 0 || bufferIndex >= buffers.length) {
                    throw new GLTF2Exception(ctx + ".buffer index out of bounds: " + bufferIndex);
                }
                long byteOffset = GLTF2JSON.optLong(viewObj, "byteOffset", 0L, ctx);
                long byteLength = GLTF2JSON.requireLong(viewObj, "byteLength", ctx);
                int byteStride = GLTF2JSON.optInt(viewObj, "byteStride", 0, ctx);
                if (byteOffset < 0L || byteLength < 0L) {
                    throw new GLTF2Exception(ctx + " byteOffset/byteLength must be non-negative");
                }
                if (byteStride != 0 && (byteStride < 4 || byteStride > 252 || (byteStride & 3) != 0)) {
                    throw new GLTF2Exception(ctx + ".byteStride must be a multiple of 4 in [4, 252], got " + byteStride);
                }
                long end = safeAdd(byteOffset, byteLength, ctx);
                if (end > buffers[bufferIndex].length) {
                    throw new GLTF2Exception(ctx + " range [" + byteOffset + ", " + end
                            + ") exceeds buffer[" + bufferIndex + "] length " + buffers[bufferIndex].length);
                }
                if (byteOffset > Integer.MAX_VALUE || byteLength > Integer.MAX_VALUE) {
                    throw new GLTF2Exception(ctx + " exceeds 32-bit addressable range");
                }
                bufferViews[i] = new BufferView(bufferIndex, (int) byteOffset, (int) byteLength, byteStride);
            }
        }

        @Nullable List<@Nullable Object> accessorList = GLTF2JSON.optArray(root, "accessors", "root");
        Accessor[] accessors;
        if (accessorList == null) {
            accessors = new Accessor[0];
        } else {
            if (accessorList.size() > options.maxAccessorCount()) {
                throw new GLTF2Exception("Accessor count (" + accessorList.size()
                        + ") exceeds maxAccessorCount (" + options.maxAccessorCount() + ")");
            }
            accessors = new Accessor[accessorList.size()];
            for (int i = 0; i < accessorList.size(); i++) {
                String ctx = "accessors[" + i + "]";
                Map<String, @Nullable Object> accObj = GLTF2JSON.asObject(accessorList.get(i), ctx);
                @Nullable Integer bufferViewIndex = GLTF2JSON.optBoxedInt(accObj, "bufferView", ctx);
                long byteOffset = GLTF2JSON.optLong(accObj, "byteOffset", 0L, ctx);
                int componentType = GLTF2JSON.requireInt(accObj, "componentType", ctx);
                int componentSize = componentByteSize(componentType, ctx);
                boolean normalized = GLTF2JSON.optBoolean(accObj, "normalized", false, ctx);
                if (normalized && (componentType == COMPONENT_FLOAT || componentType == COMPONENT_UNSIGNED_INT)) {
                    throw new GLTF2Exception(ctx + ".normalized is not allowed for componentType " + componentType);
                }
                int count = GLTF2JSON.requireInt(accObj, "count", ctx);
                if (count < 0) {
                    throw new GLTF2Exception(ctx + ".count must be non-negative: " + count);
                }
                String type = GLTF2JSON.requireString(accObj, "type", ctx);
                int componentCount = typeComponentCount(type, ctx);
                if (byteOffset < 0L || byteOffset > Integer.MAX_VALUE) {
                    throw new GLTF2Exception(ctx + ".byteOffset out of range: " + byteOffset);
                }

                if (bufferViewIndex != null) {
                    if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.length) {
                        throw new GLTF2Exception(ctx + ".bufferView index out of bounds: " + bufferViewIndex);
                    }
                    BufferView bv = bufferViews[bufferViewIndex];
                    validateAccessorSpan(bv, byteOffset, componentSize, componentCount, count, ctx);
                } else if (byteOffset != 0L) {
                    throw new GLTF2Exception(ctx + ".byteOffset must be 0 when bufferView is omitted");
                }

                @Nullable Sparse sparse = null;
                @Nullable Map<String, @Nullable Object> sparseObj = GLTF2JSON.optObject(accObj, "sparse", ctx);
                if (sparseObj != null) {
                    sparse = parseSparse(sparseObj, bufferViews, componentSize, componentCount, count, ctx + ".sparse");
                }

                accessors[i] = new Accessor(bufferViewIndex, (int) byteOffset, componentType, normalized,
                        count, type, componentCount, sparse);
            }
        }

        return new GLTF2BinaryData(buffers, bufferViews, accessors, totalBytes, maxBytes);
    }

    /// Parses and bounds-checks an accessor's {@code sparse} override descriptor.
    private static Sparse parseSparse(Map<String, @Nullable Object> sparseObj, BufferView[] bufferViews,
                                      int valueComponentSize, int valueComponentCount, int accessorCount,
                                      String ctx) throws GLTF2Exception {
        int sparseCount = GLTF2JSON.requireInt(sparseObj, "count", ctx);
        if (sparseCount < 0 || sparseCount > accessorCount) {
            throw new GLTF2Exception(ctx + ".count (" + sparseCount
                    + ") must be in [0, " + accessorCount + "]");
        }
        Map<String, @Nullable Object> idxObj = GLTF2JSON.requireObject(sparseObj, "indices", ctx);
        int idxView = GLTF2JSON.requireInt(idxObj, "bufferView", ctx + ".indices");
        long idxOffset = GLTF2JSON.optLong(idxObj, "byteOffset", 0L, ctx + ".indices");
        int idxCompType = GLTF2JSON.requireInt(idxObj, "componentType", ctx + ".indices");
        int idxCompSize = switch (idxCompType) {
            case COMPONENT_UNSIGNED_BYTE -> 1;
            case COMPONENT_UNSIGNED_SHORT -> 2;
            case COMPONENT_UNSIGNED_INT -> 4;
            default -> throw new GLTF2Exception(ctx + ".indices.componentType unsupported: " + idxCompType);
        };
        if (idxView < 0 || idxView >= bufferViews.length) {
            throw new GLTF2Exception(ctx + ".indices.bufferView out of bounds: " + idxView);
        }
        if (idxOffset < 0L || idxOffset > Integer.MAX_VALUE) {
            throw new GLTF2Exception(ctx + ".indices.byteOffset out of range: " + idxOffset);
        }
        validateTightSpan(bufferViews[idxView], idxOffset, (long) idxCompSize, sparseCount, ctx + ".indices");

        Map<String, @Nullable Object> valObj = GLTF2JSON.requireObject(sparseObj, "values", ctx);
        int valView = GLTF2JSON.requireInt(valObj, "bufferView", ctx + ".values");
        long valOffset = GLTF2JSON.optLong(valObj, "byteOffset", 0L, ctx + ".values");
        if (valView < 0 || valView >= bufferViews.length) {
            throw new GLTF2Exception(ctx + ".values.bufferView out of bounds: " + valView);
        }
        if (valOffset < 0L || valOffset > Integer.MAX_VALUE) {
            throw new GLTF2Exception(ctx + ".values.byteOffset out of range: " + valOffset);
        }
        long valElemBytes = (long) valueComponentSize * valueComponentCount;
        validateTightSpan(bufferViews[valView], valOffset, valElemBytes, sparseCount, ctx + ".values");

        return new Sparse(sparseCount, idxView, (int) idxOffset, idxCompType, valView, (int) valOffset);
    }

    /// Verifies that an accessor's strided element span stays completely within its {@link BufferView}.
    private static void validateAccessorSpan(BufferView bv, long byteOffset, int componentSize,
                                             int componentCount, int count, String ctx) throws GLTF2Exception {
        if (byteOffset > bv.byteLength) {
            throw new GLTF2Exception(ctx + ".byteOffset (" + byteOffset
                    + ") exceeds bufferView.byteLength (" + bv.byteLength + ")");
        }
        if (count == 0) {
            return;
        }
        long elemSize = (long) componentSize * componentCount;
        long stride = bv.byteStride != 0 ? bv.byteStride : elemSize;
        if (bv.byteStride != 0 && bv.byteStride < elemSize) {
            throw new GLTF2Exception(ctx + " element size (" + elemSize
                    + ") exceeds bufferView.byteStride (" + bv.byteStride + ")");
        }
        long span = safeAdd(safeMultiply(count - 1L, stride, ctx), elemSize, ctx);
        long end = safeAdd(byteOffset, span, ctx);
        if (end > bv.byteLength) {
            throw new GLTF2Exception(ctx + " data range [" + byteOffset + ", " + end
                    + ") exceeds bufferView.byteLength (" + bv.byteLength + ")");
        }
    }

    /// Verifies that a tightly packed sparse array stays within its {@link BufferView}.
    private static void validateTightSpan(BufferView bv, long byteOffset, long elemBytes, int count, String ctx)
            throws GLTF2Exception {
        if (byteOffset > bv.byteLength) {
            throw new GLTF2Exception(ctx + ".byteOffset (" + byteOffset
                    + ") exceeds bufferView.byteLength (" + bv.byteLength + ")");
        }
        if (count == 0) {
            return;
        }
        long span = safeMultiply(count, elemBytes, ctx);
        long end = safeAdd(byteOffset, span, ctx);
        if (end > bv.byteLength) {
            throw new GLTF2Exception(ctx + " data range [" + byteOffset + ", " + end
                    + ") exceeds bufferView.byteLength (" + bv.byteLength + ")");
        }
    }

    /// Returns the number of bytes occupied by a single scalar component.
    static int componentByteSize(int componentType, String ctx) throws GLTF2Exception {
        return switch (componentType) {
            case COMPONENT_BYTE, COMPONENT_UNSIGNED_BYTE -> 1;
            case COMPONENT_SHORT, COMPONENT_UNSIGNED_SHORT -> 2;
            case COMPONENT_UNSIGNED_INT, COMPONENT_FLOAT -> 4;
            default -> throw new GLTF2Exception(ctx + ".componentType unsupported: " + componentType);
        };
    }

    /// Returns the scalar component count for a glTF accessor {@code type}.
    static int typeComponentCount(String type, String ctx) throws GLTF2Exception {
        return switch (type) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            case "MAT4" -> 16;
            default -> throw new GLTF2Exception(ctx + ".type unsupported: " + type);
        };
    }

    /// Returns validated accessor metadata for {@code accessorIndex}.
    Accessor accessor(int accessorIndex, String ctx) throws GLTF2Exception {
        if (accessorIndex < 0 || accessorIndex >= accessors.length) {
            throw new GLTF2Exception(ctx + " accessor index out of bounds: " + accessorIndex);
        }
        return accessors[accessorIndex];
    }

    /// Extracts a raw copy of the bytes referenced by {@code bufferViewIndex} (used for embedded images).
    byte[] readBufferViewBytes(int bufferViewIndex, String ctx) throws GLTF2Exception {
        if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.length) {
            throw new GLTF2Exception(ctx + " bufferView index out of bounds: " + bufferViewIndex);
        }
        BufferView bv = bufferViews[bufferViewIndex];
        byte[] src = buffers[bv.bufferIndex];
        byte[] copy = new byte[bv.byteLength];
        System.arraycopy(src, bv.byteOffset, copy, 0, bv.byteLength);
        return copy;
    }

    /// Tracks and bounds cumulative decoded image bytes when loading embedded data URIs.
    byte[] decodeImageDataUri(String uri, String ctx) throws GLTF2Exception {
        byte[] data = decodeDataUri(uri, totalDecodedBytes, maxTotalBufferBytes, ctx);
        totalDecodedBytes = addCheckedBytes(totalDecodedBytes, data.length, maxTotalBufferBytes, ctx);
        return data;
    }

    /// Tracks and bounds cumulative external resource bytes against {@code maxTotalBufferBytes}.
    void trackExternalBytes(int byteCount, String ctx) throws GLTF2Exception {
        totalDecodedBytes = addCheckedBytes(totalDecodedBytes, byteCount, maxTotalBufferBytes, ctx);
    }

    /// Reads an accessor as a tightly packed {@code float[]} array, applying normalization and sparse overrides.
    float[] readFloats(int accessorIndex, @Nullable String expectedType, String ctx) throws GLTF2Exception {
        Accessor acc = accessor(accessorIndex, ctx);
        if (expectedType != null && !acc.type.equals(expectedType)) {
            throw new GLTF2Exception(ctx + " expected accessor type " + expectedType + ", got " + acc.type);
        }
        int compCount = acc.componentCount;
        long totalFloatsLong = safeMultiply(acc.count, compCount, ctx);
        if (totalFloatsLong > Integer.MAX_VALUE) {
            throw new GLTF2Exception(ctx + " accessor exceeds maximum float array size");
        }
        long byteEstimate = safeMultiply(totalFloatsLong, Float.BYTES, ctx);
        if (byteEstimate > maxTotalBufferBytes) {
            throw new GLTF2Exception(ctx + " expanded accessor size (" + byteEstimate
                    + ") exceeds maxTotalBufferBytes (" + maxTotalBufferBytes + ")");
        }

        float[] out = new float[(int) totalFloatsLong];
        int compSize = componentByteSize(acc.componentType, ctx);

        if (acc.bufferViewIndex != null) {
            BufferView bv = bufferViews[acc.bufferViewIndex];
            ByteBuffer bb = ByteBuffer.wrap(buffers[bv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            int elemBytes = compSize * compCount;
            int stride = bv.byteStride != 0 ? bv.byteStride : elemBytes;
            int baseStart = bv.byteOffset + acc.byteOffset;
            for (int i = 0; i < acc.count; i++) {
                int elemPos = baseStart + i * stride;
                int outPos = i * compCount;
                readElementAsFloats(bb, elemPos, acc.componentType, acc.normalized, compCount, compSize, out, outPos);
            }
        }

        @Nullable Sparse sparse = acc.sparse;
        if (sparse != null && sparse.count > 0) {
            BufferView idxBv = bufferViews[sparse.indicesBufferView];
            BufferView valBv = bufferViews[sparse.valuesBufferView];
            ByteBuffer idxBuf = ByteBuffer.wrap(buffers[idxBv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer valBuf = ByteBuffer.wrap(buffers[valBv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            int idxStart = idxBv.byteOffset + sparse.indicesByteOffset;
            int valStart = valBv.byteOffset + sparse.valuesByteOffset;
            int idxStep = componentByteSize(sparse.indicesComponentType, ctx + ".sparse.indices");
            int valStep = compSize * compCount;
            for (int s = 0; s < sparse.count; s++) {
                int target = readUnsignedIndex(idxBuf, idxStart + s * idxStep, sparse.indicesComponentType,
                        ctx + ".sparse.indices[" + s + "]");
                if (target < 0 || target >= acc.count) {
                    throw new GLTF2Exception(ctx + ".sparse index out of bounds: " + target
                            + " (count=" + acc.count + ")");
                }
                readElementAsFloats(valBuf, valStart + s * valStep, acc.componentType, acc.normalized,
                        compCount, compSize, out, target * compCount);
            }
        }
        return out;
    }

    /// Reads an integer index or joint accessor into a tightly packed {@code int[]}, applying sparse overrides.
    int[] readUnsignedInts(int accessorIndex, String expectedType, boolean allowByteShortInt, String ctx)
            throws GLTF2Exception {
        Accessor acc = accessor(accessorIndex, ctx);
        if (!acc.type.equals(expectedType)) {
            throw new GLTF2Exception(ctx + " expected accessor type " + expectedType + ", got " + acc.type);
        }
        boolean validComp = switch (acc.componentType) {
            case COMPONENT_UNSIGNED_BYTE, COMPONENT_UNSIGNED_SHORT -> true;
            case COMPONENT_UNSIGNED_INT -> allowByteShortInt;
            default -> false;
        };
        if (!validComp) {
            throw new GLTF2Exception(ctx + " unsupported unsigned integer componentType: " + acc.componentType);
        }
        int compCount = acc.componentCount;
        long totalLong = safeMultiply(acc.count, compCount, ctx);
        if (totalLong > Integer.MAX_VALUE) {
            throw new GLTF2Exception(ctx + " accessor exceeds maximum int array size");
        }
        long byteEstimate = safeMultiply(totalLong, Integer.BYTES, ctx);
        if (byteEstimate > maxTotalBufferBytes) {
            throw new GLTF2Exception(ctx + " expanded accessor size (" + byteEstimate
                    + ") exceeds maxTotalBufferBytes (" + maxTotalBufferBytes + ")");
        }

        int[] out = new int[(int) totalLong];
        int compSize = componentByteSize(acc.componentType, ctx);

        if (acc.bufferViewIndex != null) {
            BufferView bv = bufferViews[acc.bufferViewIndex];
            ByteBuffer bb = ByteBuffer.wrap(buffers[bv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            int stride = bv.byteStride != 0 ? bv.byteStride : compSize * compCount;
            int baseStart = bv.byteOffset + acc.byteOffset;
            for (int i = 0; i < acc.count; i++) {
                int elemPos = baseStart + i * stride;
                int outPos = i * compCount;
                for (int c = 0; c < compCount; c++) {
                    out[outPos + c] = readUnsignedIndex(bb, elemPos + c * compSize, acc.componentType, ctx);
                }
            }
        }

        @Nullable Sparse sparse = acc.sparse;
        if (sparse != null && sparse.count > 0) {
            BufferView idxBv = bufferViews[sparse.indicesBufferView];
            BufferView valBv = bufferViews[sparse.valuesBufferView];
            ByteBuffer idxBuf = ByteBuffer.wrap(buffers[idxBv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer valBuf = ByteBuffer.wrap(buffers[valBv.bufferIndex]).order(ByteOrder.LITTLE_ENDIAN);
            int idxStart = idxBv.byteOffset + sparse.indicesByteOffset;
            int valStart = valBv.byteOffset + sparse.valuesByteOffset;
            int idxStep = componentByteSize(sparse.indicesComponentType, ctx + ".sparse.indices");
            int valStep = compSize * compCount;
            for (int s = 0; s < sparse.count; s++) {
                int target = readUnsignedIndex(idxBuf, idxStart + s * idxStep, sparse.indicesComponentType,
                        ctx + ".sparse.indices[" + s + "]");
                if (target < 0 || target >= acc.count) {
                    throw new GLTF2Exception(ctx + ".sparse index out of bounds: " + target
                            + " (count=" + acc.count + ")");
                }
                int valPos = valStart + s * valStep;
                int outPos = target * compCount;
                for (int c = 0; c < compCount; c++) {
                    out[outPos + c] = readUnsignedIndex(valBuf, valPos + c * compSize, acc.componentType, ctx);
                }
            }
        }
        return out;
    }

    /// Reads a {@code MAT4} float accessor converting glTF column-major order into Oruto row-major {@link Mat4}.
    Mat4[] readMat4ColumnMajor(int accessorIndex, String ctx) throws GLTF2Exception {
        Accessor acc = accessor(accessorIndex, ctx);
        if (acc.componentType != COMPONENT_FLOAT) {
            throw new GLTF2Exception(ctx + " MAT4 accessor must use FLOAT componentType");
        }
        float[] raw = readFloats(accessorIndex, "MAT4", ctx);
        Mat4[] out = new Mat4[acc.count];
        for (int i = 0; i < acc.count; i++) {
            int o = i * 16;
            out[i] = columnMajorToMat4(raw, o);
        }
        return out;
    }

    /// Converts 16 glTF column-major floats starting at {@code offset} into a row-major {@link Mat4}.
    static Mat4 columnMajorToMat4(float[] m, int offset) {
        return new Mat4(
                m[offset], m[offset + 4], m[offset + 8], m[offset + 12],
                m[offset + 1], m[offset + 5], m[offset + 9], m[offset + 13],
                m[offset + 2], m[offset + 6], m[offset + 10], m[offset + 14],
                m[offset + 3], m[offset + 7], m[offset + 11], m[offset + 15]);
    }

    /// Reads one element's components into {@code out} starting at {@code outPos}, normalizing integers when requested.
    private static void readElementAsFloats(ByteBuffer bb, int bytePos, int componentType, boolean normalized,
                                            int componentCount, int compSize, float[] out, int outPos)
            throws GLTF2Exception {
        for (int c = 0; c < componentCount; c++) {
            int pos = bytePos + c * compSize;
            float value = switch (componentType) {
                case COMPONENT_BYTE -> {
                    byte b = bb.get(pos);
                    yield normalized ? Math.max(b / 127.0f, -1.0f) : b;
                }
                case COMPONENT_UNSIGNED_BYTE -> {
                    int ub = bb.get(pos) & 0xFF;
                    yield normalized ? ub / 255.0f : ub;
                }
                case COMPONENT_SHORT -> {
                    short s = bb.getShort(pos);
                    yield normalized ? Math.max(s / 32767.0f, -1.0f) : s;
                }
                case COMPONENT_UNSIGNED_SHORT -> {
                    int us = bb.getShort(pos) & 0xFFFF;
                    yield normalized ? us / 65535.0f : us;
                }
                case COMPONENT_UNSIGNED_INT -> Integer.toUnsignedLong(bb.getInt(pos));
                case COMPONENT_FLOAT -> {
                    float f = bb.getFloat(pos);
                    if (!Float.isFinite(f)) {
                        throw new GLTF2Exception("Non-finite float value in accessor at byte offset " + pos);
                    }
                    yield f;
                }
                default -> throw new GLTF2Exception("Unsupported componentType: " + componentType);
            };
            out[outPos + c] = value;
        }
    }

    /// Reads an unsigned integer component, rejecting {@code UINT} values exceeding signed 32-bit {@code int} range.
    private static int readUnsignedIndex(ByteBuffer bb, int bytePos, int componentType, String ctx)
            throws GLTF2Exception {
        return switch (componentType) {
            case COMPONENT_UNSIGNED_BYTE -> bb.get(bytePos) & 0xFF;
            case COMPONENT_UNSIGNED_SHORT -> bb.getShort(bytePos) & 0xFFFF;
            case COMPONENT_UNSIGNED_INT -> {
                long unsigned = Integer.toUnsignedLong(bb.getInt(bytePos));
                if (unsigned > Integer.MAX_VALUE) {
                    throw new GLTF2Exception(ctx + " unsigned int index exceeds signed 32-bit range: " + unsigned);
                }
                yield (int) unsigned;
            }
            default -> throw new GLTF2Exception(ctx + " invalid unsigned index componentType: " + componentType);
        };
    }

    /// Returns {@code true} if {@code uri} uses the RFC 2397 {@code data:} scheme.
    static boolean isDataUri(String uri) {
        return uri.regionMatches(true, 0, "data:", 0, 5);
    }

    /// Decodes a base64 {@code data:} URI after validating the estimated decoded length against {@code maxBytes}.
    static byte[] decodeDataUri(String uri, long currentBytes, long maxBytes, String ctx) throws GLTF2Exception {
        int comma = uri.indexOf(',');
        if (comma < 0) {
            throw new GLTF2Exception(ctx + " data URI is missing ',' separator");
        }
        String header = uri.substring(5, comma).toLowerCase(Locale.ROOT);
        if (!header.endsWith(";base64")) {
            throw new GLTF2Exception(ctx + " data URI must be base64-encoded");
        }
        // Compute exact decoded size before allocating to defend against memory bombs.
        int start = comma + 1;
        long nonWs = 0L;
        int pad = 0;
        for (int i = start; i < uri.length(); i++) {
            char ch = uri.charAt(i);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                continue;
            }
            if (ch == '=') {
                pad++;
            } else if (pad > 0) {
                throw new GLTF2Exception(ctx + " invalid base64 padding in data URI");
            }
            nonWs++;
        }
        if (pad > 2 || (nonWs % 4L) != 0L) {
            throw new GLTF2Exception(ctx + " invalid base64 length in data URI");
        }
        long estimated = nonWs == 0L ? 0L : (nonWs / 4L) * 3L - pad;
        addCheckedBytes(currentBytes, estimated, maxBytes, ctx);
        try {
            if (nonWs == (long) (uri.length() - start)) {
                return Base64.getDecoder().decode(uri.substring(start));
            }
            StringBuilder cleaned = new StringBuilder((int) nonWs);
            for (int i = start; i < uri.length(); i++) {
                char ch = uri.charAt(i);
                if (ch != ' ' && ch != '\t' && ch != '\r' && ch != '\n') {
                    cleaned.append(ch);
                }
            }
            return Base64.getDecoder().decode(cleaned.toString());
        } catch (IllegalArgumentException e) {
            throw new GLTF2Exception(ctx + " invalid base64 payload in data URI: " + e.getMessage(), e);
        }
    }

    /// Adds {@code delta} to {@code current}, failing if it overflows or exceeds {@code maxBytes}.
    private static long addCheckedBytes(long current, long delta, long maxBytes, String ctx) throws GLTF2Exception {
        long next = safeAdd(current, delta, ctx);
        if (next > maxBytes) {
            throw new GLTF2Exception(ctx + " exceeds maxTotalBufferBytes (" + maxBytes + ")");
        }
        return next;
    }

    /// Overflow-checked non-negative addition.
    private static long safeAdd(long a, long b, String ctx) throws GLTF2Exception {
        try {
            return Math.addExact(a, b);
        } catch (ArithmeticException e) {
            throw new GLTF2Exception(ctx + " integer overflow in byte offset calculation", e);
        }
    }

    /// Overflow-checked non-negative multiplication.
    private static long safeMultiply(long a, long b, String ctx) throws GLTF2Exception {
        try {
            return Math.multiplyExact(a, b);
        } catch (ArithmeticException e) {
            throw new GLTF2Exception(ctx + " integer overflow in size calculation", e);
        }
    }
}
