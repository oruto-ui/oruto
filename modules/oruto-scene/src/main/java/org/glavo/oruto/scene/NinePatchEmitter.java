package org.glavo.oruto.scene;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Expands a {@link NinePatch} directly into standard {@link Canvas#drawImage} calls with no extra opcodes.
@NotNullByDefault
final class NinePatchEmitter {
    /// Upper bound on tiled draw calls emitted per edge or center band before falling back to stretch.
    static final int MAX_TILE_DRAWS = 4096;

    /// Utility holder only.
    private NinePatchEmitter() {}

    /// Emits up to nine stretched slices (or tiled runs) matching {@code destination}.
    static void emit(Canvas canvas, NinePatch patch, Rect destination, ImageSampling sampling, float opacity) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(patch, "patch");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(sampling, "sampling");
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("Invalid opacity: " + opacity);
        }
        if (destination.isEmpty() || opacity == 0f) {
            return;
        }

        var src = patch.sourceRect();
        float scale = patch.sliceScale();
        float rawL = patch.left() * scale;
        float rawR = patch.right() * scale;
        float rawT = patch.top() * scale;
        float rawB = patch.bottom() * scale;

        float hSum = rawL + rawR;
        float vSum = rawT + rawB;
        float hScale = hSum > destination.width() && hSum > 0f ? destination.width() / hSum : 1f;
        float vScale = vSum > destination.height() && vSum > 0f ? destination.height() / vSum : 1f;

        float dstL = rawL * hScale;
        float dstR = rawR * hScale;
        float dstT = rawT * vScale;
        float dstB = rawB * vScale;
        float dstCenterW = Math.max(0f, destination.width() - dstL - dstR);
        float dstCenterH = Math.max(0f, destination.height() - dstT - dstB);

        float[] sx = {src.x(), src.x() + patch.left(), src.maxX() - patch.right(), src.maxX()};
        float[] sy = {src.y(), src.y() + patch.top(), src.maxY() - patch.bottom(), src.maxY()};
        float[] dx = {destination.x(), destination.x() + dstL, destination.x() + dstL + dstCenterW, destination.maxX()};
        float[] dy = {destination.y(), destination.y() + dstT, destination.y() + dstT + dstCenterH, destination.maxY()};

        var id = patch.imageId();
        var edgeMode = patch.edgeMode();
        var centerMode = patch.centerMode();
        boolean drawCenter = patch.drawCenter();

        for (int row = 0; row < 3; row++) {
            float sh = sy[row + 1] - sy[row];
            float dh = dy[row + 1] - dy[row];
            if (sh <= 0f || dh <= 0f) {
                continue;
            }
            for (int col = 0; col < 3; col++) {
                if (row == 1 && col == 1 && !drawCenter) {
                    continue;
                }
                float sw = sx[col + 1] - sx[col];
                float dw = dx[col + 1] - dx[col];
                if (sw <= 0f || dw <= 0f) {
                    continue;
                }
                boolean tileX = (row == 0 || row == 2) && col == 1 && edgeMode == NinePatchRepeatMode.TILE
                        || row == 1 && col == 1 && centerMode == NinePatchRepeatMode.TILE;
                boolean tileY = row == 1 && (col == 0 || col == 2) && edgeMode == NinePatchRepeatMode.TILE
                        || row == 1 && col == 1 && centerMode == NinePatchRepeatMode.TILE;
                if (!tileX && !tileY) {
                    canvas.drawImage(id, new Rect(dx[col], dy[row], dw, dh),
                            new Rect(sx[col], sy[row], sw, sh), sampling, opacity);
                    continue;
                }
                emitTiled(canvas, id, sx[col], sy[row], sw, sh, dx[col], dy[row], dw, dh,
                        scale, tileX, tileY, sampling, opacity);
            }
        }
    }

    /// Tiles a single edge or center band with proportionally sub-cropped trailing tiles.
    private static void emitTiled(Canvas canvas, org.glavo.oruto.base.resource.ImageResourceId id,
                                  float srcX, float srcY, float srcW, float srcH,
                                  float dstX, float dstY, float dstW, float dstH,
                                  float sliceScale, boolean tileX, boolean tileY,
                                  ImageSampling sampling, float opacity) {
        float stepW = tileX ? srcW * sliceScale : dstW;
        float stepH = tileY ? srcH * sliceScale : dstH;
        long cols = tileX ? (long) Math.ceil(dstW / stepW) : 1L;
        long rows = tileY ? (long) Math.ceil(dstH / stepH) : 1L;
        if (cols <= 0 || rows <= 0 || cols > MAX_TILE_DRAWS || rows > MAX_TILE_DRAWS
                || cols * rows > MAX_TILE_DRAWS) {
            canvas.drawImage(id, new Rect(dstX, dstY, dstW, dstH),
                    new Rect(srcX, srcY, srcW, srcH), sampling, opacity);
            return;
        }
        for (long r = 0; r < rows; r++) {
            float y = dstY + r * stepH;
            float tileH = Math.min(stepH, dstY + dstH - y);
            if (tileH <= 0f) {
                continue;
            }
            float cropH = tileY && tileH < stepH ? srcH * (tileH / stepH) : srcH;
            if (cropH <= 0f) {
                continue;
            }
            for (long c = 0; c < cols; c++) {
                float x = dstX + c * stepW;
                float tileW = Math.min(stepW, dstX + dstW - x);
                if (tileW <= 0f) {
                    continue;
                }
                float cropW = tileX && tileW < stepW ? srcW * (tileW / stepW) : srcW;
                if (cropW <= 0f) {
                    continue;
                }
                canvas.drawImage(id, new Rect(x, y, tileW, tileH),
                        new Rect(srcX, srcY, cropW, cropH), sampling, opacity);
            }
        }
    }
}
