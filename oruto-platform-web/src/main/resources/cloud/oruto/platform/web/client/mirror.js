// The stage transform applies to both the owner canvas and its fixed-position popup descendants.
export function fit(width, height, viewportWidth, viewportHeight) {
    const scale = Math.min(viewportWidth / width, viewportHeight / height);
    return {scale, x: (viewportWidth - width * scale) / 2, y: (viewportHeight - height * scale) / 2};
}

export function logicalPoint(event, rect, scale) {
    return {x: (event.clientX - rect.left) / scale, y: (event.clientY - rect.top) / scale};
}

// Compare against the last transmitted snapshot so small movements accumulate.
export function controllerDelta(pad, previous) {
    const axes = Array.from({length: 4}, (_, i) => pad.axes[i] ?? 0);
    const buttons = Array.from({length: 17}, (_, i) => {
        const b = pad.buttons[i];
        return i === 6 || i === 7 ? b?.value ?? 0 : Number(!!b?.pressed);
    });
    if (previous && axes.every((v, i) => Math.abs(v - previous.axes[i]) <= .004)
        && buttons.every((v, i) => v === previous.buttons[i])) return null;
    return {id: pad.index, axes, buttons};
}
