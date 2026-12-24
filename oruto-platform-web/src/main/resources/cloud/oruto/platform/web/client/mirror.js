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

// The common stage already applies viewport scaling to these logical coordinates.
export function nativeViewPlacement(m) {
    const inset = [m.clipY - m.y, m.x + m.w - m.clipX - m.clipW,
        m.y + m.h - m.clipY - m.clipH, m.clipX - m.x];
    return {left: m.x + "px", top: m.y + "px", width: m.w + "px", height: m.h + "px",
        clipPath: "inset(" + inset.map(x => Math.max(0, x) + "px").join(" ") + ")",
        display: m.visible && !m.occluded ? "grid" : "none"};
}
