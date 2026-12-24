// The stage transform applies to both the owner canvas and its fixed-position popup descendants.
export function fit(width, height, viewportWidth, viewportHeight) {
    const scale = Math.min(viewportWidth / width, viewportHeight / height);
    return {scale, x: (viewportWidth - width * scale) / 2, y: (viewportHeight - height * scale) / 2};
}

export function logicalPoint(event, rect, scale) {
    return {x: (event.clientX - rect.left) / scale, y: (event.clientY - rect.top) / scale};
}
