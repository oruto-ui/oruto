const SINGLE_HEADER = 42;
const BATCH_HEADER = 28;
const ENTRY_HEADER = 20;

export function decodeRasterPacket(data) {
    if (!data || data.byteLength < 1) return null;
    const view = new DataView(data);
    const opcode = view.getUint8(0);
    if (opcode === 1) {
        if (data.byteLength <= SINGLE_HEADER) return null;
        const surfaceId = Number(view.getBigUint64(1));
        const frameId = Number(view.getBigUint64(9));
        const width = view.getUint32(17);
        const height = view.getUint32(21);
        const x = view.getUint32(25);
        const y = view.getUint32(29);
        const w = view.getUint32(33);
        const h = view.getUint32(37);
        const reset = (view.getUint8(41) & 1) !== 0;
        if (width === 0 || height === 0 || w === 0 || h === 0 || x + w > width || y + h > height) {
            return null;
        }
        return {
            surfaceId,
            frameId,
            width,
            height,
            reset,
            rects: [{x, y, w, h, png: new Uint8Array(data, SINGLE_HEADER)}]
        };
    }
    if (opcode === 3) {
        if (data.byteLength < BATCH_HEADER) return null;
        const surfaceId = Number(view.getBigUint64(1));
        const frameId = Number(view.getBigUint64(9));
        const width = view.getUint32(17);
        const height = view.getUint32(21);
        const reset = (view.getUint8(25) & 1) !== 0;
        const rectCount = view.getUint16(26);
        if (width === 0 || height === 0 || rectCount < 1) return null;
        const rects = [];
        let offset = BATCH_HEADER;
        for (let i = 0; i < rectCount; i++) {
            if (offset + ENTRY_HEADER > data.byteLength) return null;
            const x = view.getUint32(offset);
            const y = view.getUint32(offset + 4);
            const w = view.getUint32(offset + 8);
            const h = view.getUint32(offset + 12);
            const pngLength = view.getUint32(offset + 16);
            offset += ENTRY_HEADER;
            if (w === 0 || h === 0 || x + w > width || y + h > height
                    || pngLength === 0 || offset + pngLength > data.byteLength) {
                return null;
            }
            rects.push({x, y, w, h, png: new Uint8Array(data, offset, pngLength)});
            offset += pngLength;
        }
        if (offset !== data.byteLength) return null;
        return {surfaceId, frameId, width, height, reset, rects};
    }
    return null;
}
