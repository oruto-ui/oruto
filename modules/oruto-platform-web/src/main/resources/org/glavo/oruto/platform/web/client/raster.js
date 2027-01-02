export const OPCODE_RASTER = 1;
export const FRAME_HEADER_BYTES = 30;
export const COPY_RECT_BYTES = 24;
export const RECT_ENTRY_HEADER_BYTES = 21;
export const PLANAR_HEADER_BYTES = 5;

export const ENCODING_RAW_RGBA = 0;
export const ENCODING_PLANAR_LZ4 = 1;
export const ENCODING_PLANAR_DEFLATE = 2;

export const PLANAR_FLAG_OPAQUE = 0x01;
export const PLANAR_FLAG_GREEN_DECORRELATE = 0x02;
export const PREDICTOR_NONE = 0;
export const PREDICTOR_SUB_LEFT = 1;
export const PREDICTOR_UP_PREV_ROW = 2;

/// Decompresses a standard raw LZ4 block into dst[0..expectedLength) with strict bounds checks.
export function decodeLZ4Block(src, dst, expectedLength) {
    if (!src || !dst || !Number.isInteger(expectedLength) || expectedLength < 0 || dst.length < expectedLength) {
        return false;
    }
    let srcPos = 0;
    let dstPos = 0;
    const srcEnd = src.length;
    while (srcPos < srcEnd) {
        const token = src[srcPos++];
        let litLen = token >>> 4;
        if (litLen === 15) {
            let ext;
            do {
                if (srcPos >= srcEnd) return false;
                ext = src[srcPos++];
                litLen += ext;
            } while (ext === 255);
        }
        if (srcPos + litLen > srcEnd || dstPos + litLen > expectedLength) {
            return false;
        }
        dst.set(src.subarray(srcPos, srcPos + litLen), dstPos);
        srcPos += litLen;
        dstPos += litLen;
        if (srcPos === srcEnd) break;
        if (srcPos + 2 > srcEnd) return false;
        const offset = src[srcPos] | (src[srcPos + 1] << 8);
        srcPos += 2;
        if (offset === 0 || offset > dstPos) return false;
        let matchLen = (token & 0x0f) + 4;
        if ((token & 0x0f) === 15) {
            let ext;
            do {
                if (srcPos >= srcEnd) return false;
                ext = src[srcPos++];
                matchLen += ext;
            } while (ext === 255);
        }
        if (dstPos + matchLen > expectedLength) return false;
        let ref = dstPos - offset;
        // Byte-by-byte copy handles overlapping matches (e.g. offset == 1 RLE runs).
        for (let i = 0; i < matchLen; i++) {
            dst[dstPos++] = dst[ref++];
        }
    }
    return dstPos === expectedLength;
}

/// Reverses planar delta prediction, green-channel decorrelation, and opaque-alpha elision into RGBA8.
export function unfilterPlanarToRGBA(planar, width, height, flags, rgbaOut) {
    if (!Number.isInteger(width) || !Number.isInteger(height) || width <= 0 || height <= 0) {
        return false;
    }
    if ((flags & 0xf0) !== 0) return false;
    const opaque = (flags & PLANAR_FLAG_OPAQUE) !== 0;
    const greenDec = (flags & PLANAR_FLAG_GREEN_DECORRELATE) !== 0;
    const predictor = (flags >>> 2) & 3;
    if (predictor > PREDICTOR_UP_PREV_ROW) return false;
    const pixelCount = width * height;
    const expected = pixelCount * (opaque ? 3 : 4);
    if (!planar || planar.length !== expected || !rgbaOut || rgbaOut.length < pixelCount * 4) {
        return false;
    }
    const p1Base = pixelCount;
    const p2Base = pixelCount * 2;
    const p3Base = pixelCount * 3;
    if (predictor === PREDICTOR_NONE) {
        let out = 0;
        for (let i = 0; i < pixelCount; i++) {
            const c0 = planar[i];
            const c1 = planar[p1Base + i];
            const c2 = planar[p2Base + i];
            if (greenDec) {
                rgbaOut[out] = (c1 + c0) & 0xff;
                rgbaOut[out + 1] = c0;
                rgbaOut[out + 2] = (c2 + c0) & 0xff;
            } else {
                rgbaOut[out] = c0;
                rgbaOut[out + 1] = c1;
                rgbaOut[out + 2] = c2;
            }
            rgbaOut[out + 3] = opaque ? 255 : planar[p3Base + i];
            out += 4;
        }
    } else if (predictor === PREDICTOR_SUB_LEFT) {
        let out = 0;
        let idx = 0;
        for (let y = 0; y < height; y++) {
            let v0 = 0;
            let v1 = 0;
            let v2 = 0;
            let v3 = 0;
            for (let x = 0; x < width; x++) {
                v0 = (v0 + planar[idx]) & 0xff;
                v1 = (v1 + planar[p1Base + idx]) & 0xff;
                v2 = (v2 + planar[p2Base + idx]) & 0xff;
                if (greenDec) {
                    rgbaOut[out] = (v1 + v0) & 0xff;
                    rgbaOut[out + 1] = v0;
                    rgbaOut[out + 2] = (v2 + v0) & 0xff;
                } else {
                    rgbaOut[out] = v0;
                    rgbaOut[out + 1] = v1;
                    rgbaOut[out + 2] = v2;
                }
                rgbaOut[out + 3] = opaque ? 255 : (v3 = (v3 + planar[p3Base + idx]) & 0xff);
                out += 4;
                idx++;
            }
        }
    } else {
        const rowStride = width * 4;
        let out = 0;
        let idx = 0;
        for (let y = 0; y < height; y++) {
            for (let x = 0; x < width; x++) {
                let v0;
                let v1;
                let v2;
                let v3;
                if (y === 0) {
                    v0 = planar[idx];
                    v1 = planar[p1Base + idx];
                    v2 = planar[p2Base + idx];
                    v3 = opaque ? 255 : planar[p3Base + idx];
                } else {
                    const prevOut = out - rowStride;
                    if (greenDec) {
                        const pg = rgbaOut[prevOut + 1];
                        v0 = (pg + planar[idx]) & 0xff;
                        v1 = (((rgbaOut[prevOut] - pg) & 0xff) + planar[p1Base + idx]) & 0xff;
                        v2 = (((rgbaOut[prevOut + 2] - pg) & 0xff) + planar[p2Base + idx]) & 0xff;
                    } else {
                        v0 = (rgbaOut[prevOut] + planar[idx]) & 0xff;
                        v1 = (rgbaOut[prevOut + 1] + planar[p1Base + idx]) & 0xff;
                        v2 = (rgbaOut[prevOut + 2] + planar[p2Base + idx]) & 0xff;
                    }
                    v3 = opaque ? 255 : (rgbaOut[prevOut + 3] + planar[p3Base + idx]) & 0xff;
                }
                if (greenDec) {
                    rgbaOut[out] = (v1 + v0) & 0xff;
                    rgbaOut[out + 1] = v0;
                    rgbaOut[out + 2] = (v2 + v0) & 0xff;
                } else {
                    rgbaOut[out] = v0;
                    rgbaOut[out + 1] = v1;
                    rgbaOut[out + 2] = v2;
                }
                rgbaOut[out + 3] = v3;
                out += 4;
                idx++;
            }
        }
    }
    return true;
}

/// Parses and strictly validates one unified Opcode 1 raster frame packet.
export function decodeRasterPacket(data) {
    if (!data) return null;
    const isView = ArrayBuffer.isView(data);
    const buffer = isView ? data.buffer : data;
    const baseOffset = isView ? data.byteOffset : 0;
    const byteLength = data.byteLength;
    if (!buffer || byteLength < FRAME_HEADER_BYTES) return null;
    const view = new DataView(buffer, baseOffset, byteLength);
    if (view.getUint8(0) !== OPCODE_RASTER) return null;

    const surfaceId = Number(view.getBigUint64(1));
    const frameId = Number(view.getBigUint64(9));
    const width = view.getUint32(17);
    const height = view.getUint32(21);
    const flags = view.getUint8(25);
    if ((flags & ~1) !== 0) return null;
    const reset = (flags & 1) !== 0;
    const copyCount = view.getUint16(26);
    const rectCount = view.getUint16(28);
    if (width === 0 || height === 0 || (copyCount === 0 && rectCount === 0)) {
        return null;
    }

    let offset = FRAME_HEADER_BYTES;
    const copyRects = [];
    for (let i = 0; i < copyCount; i++) {
        if (offset + COPY_RECT_BYTES > byteLength) return null;
        const srcX = view.getInt32(offset);
        const srcY = view.getInt32(offset + 4);
        const cw = view.getUint32(offset + 8);
        const ch = view.getUint32(offset + 12);
        const dstX = view.getInt32(offset + 16);
        const dstY = view.getInt32(offset + 20);
        offset += COPY_RECT_BYTES;
        if (srcX < 0 || srcY < 0 || dstX < 0 || dstY < 0 || cw === 0 || ch === 0
                || srcX + cw > width || srcY + ch > height
                || dstX + cw > width || dstY + ch > height) {
            return null;
        }
        copyRects.push({srcX, srcY, width: cw, height: ch, dstX, dstY});
    }

    const rects = [];
    for (let i = 0; i < rectCount; i++) {
        if (offset + RECT_ENTRY_HEADER_BYTES > byteLength) return null;
        const x = view.getUint32(offset);
        const y = view.getUint32(offset + 4);
        const w = view.getUint32(offset + 8);
        const h = view.getUint32(offset + 12);
        const encoding = view.getUint8(offset + 16);
        const payloadLength = view.getUint32(offset + 17);
        offset += RECT_ENTRY_HEADER_BYTES;
        if (w === 0 || h === 0 || x + w > width || y + h > height
                || payloadLength === 0 || offset + payloadLength > byteLength) {
            return null;
        }
        const pixelCount = w * h;
        const rawBytes = pixelCount * 4;
        if (encoding === ENCODING_RAW_RGBA) {
            if (payloadLength !== rawBytes) return null;
            rects.push({
                x, y, w, h, encoding,
                payload: new Uint8Array(buffer, baseOffset + offset, payloadLength)
            });
        } else if (encoding === ENCODING_PLANAR_LZ4 || encoding === ENCODING_PLANAR_DEFLATE) {
            if (payloadLength < PLANAR_HEADER_BYTES) return null;
            const planarFlags = view.getUint8(offset);
            const uncompressedBytes = view.getUint32(offset + 1);
            if ((planarFlags & 0xf0) !== 0 || ((planarFlags >>> 2) & 3) > PREDICTOR_UP_PREV_ROW) {
                return null;
            }
            const expectedPlanar = pixelCount * ((planarFlags & PLANAR_FLAG_OPAQUE) !== 0 ? 3 : 4);
            if (uncompressedBytes !== expectedPlanar) return null;
            rects.push({
                x, y, w, h, encoding, planarFlags, uncompressedBytes,
                payload: new Uint8Array(buffer, baseOffset + offset + PLANAR_HEADER_BYTES,
                    payloadLength - PLANAR_HEADER_BYTES)
            });
        } else {
            return null;
        }
        offset += payloadLength;
    }

    if (offset !== byteLength) return null;
    return {surfaceId, frameId, width, height, reset, copyRects, rects};
}
