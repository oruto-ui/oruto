package org.glavo.oruto.spi.gpu;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Attachment and viewport configuration for a programmable render pass.
@NotNullByDefault
public record GPURenderPassDescriptor(
        String label,
        @Unmodifiable List<GPUColorAttachment> colorAttachments,
        @Nullable GPUDepthAttachment depthAttachment,
        GPUViewport viewport
) {
    /// Validates at least one attachment, matching dimensions across all attachments, and viewport bounds.
    public GPURenderPassDescriptor {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(colorAttachments, "colorAttachments");
        Objects.requireNonNull(viewport, "viewport");
        colorAttachments = List.copyOf(colorAttachments);
        if (colorAttachments.isEmpty() && depthAttachment == null) {
            throw new IllegalArgumentException("Render pass must specify at least one color or depth attachment");
        }
        GPUTexture reference = colorAttachments.isEmpty()
                ? Objects.requireNonNull(depthAttachment).texture()
                : colorAttachments.getFirst().texture();
        int width = reference.width();
        int height = reference.height();
        for (int i = 1; i < colorAttachments.size(); i++) {
            var tex = colorAttachments.get(i).texture();
            if (tex.width() != width || tex.height() != height) {
                throw new IllegalArgumentException("All render pass attachments must share matching dimensions");
            }
        }
        if (depthAttachment != null) {
            var depthTex = depthAttachment.texture();
            if (depthTex.width() != width || depthTex.height() != height) {
                throw new IllegalArgumentException("Depth attachment dimensions must match color attachments");
            }
        }
        GPUCommandValidation.validateViewport(reference, viewport);
    }

    /// Creates an unlabeled render pass descriptor.
    public GPURenderPassDescriptor(
            List<GPUColorAttachment> colorAttachments,
            @Nullable GPUDepthAttachment depthAttachment,
            GPUViewport viewport
    ) {
        this("", colorAttachments, depthAttachment, viewport);
    }
}
