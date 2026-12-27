// Shared by the WebSocket client and the WebAssembly DOM bridge.
export function bindVideo(video, emit) {
    video.playsInline = true;
    video.preload = "metadata";
    video.controls = false;
    Object.assign(video.style, {pointerEvents: "none", objectFit: "contain", display: "none"});

    let events, blobUrl, pendingSeek, caption, lastPosition, playRequest;
    const tracks = () => Array.from(video.textTracks, (track, index) => ({
        id: track.id || String(index), kind: "SUBTITLE", label: track.label || "",
        language: track.language || "", selected: track.mode === "showing"
    }));
    const select = () => {
        if (caption === undefined) return;
        Array.from(video.textTracks).forEach((track, index) => {
            track.mode = (track.id || String(index)) === caption ? "showing" : "disabled";
        });
    };
    function release() {
        if (!events) return;
        events.abort();
        events = playRequest = pendingSeek = caption = undefined;
        video.pause();
        if (video.readyState) video.currentTime = 0;
        video.removeAttribute("src");
        video.load();
        if (blobUrl) URL.revokeObjectURL(blobUrl);
        blobUrl = undefined;
    }
    function open(m) {
        release();
        events = new AbortController();
        const gen = m.generation, signal = events.signal;
        video.dataset.gen = String(gen);
        const send = (event, fields = {}) => {
            if (!signal.aborted) emit({gen, event, ...fields});
        };
        const on = (name, callback) => video.addEventListener(name, callback, {signal});
        const size = () => ({videoWidth: video.videoWidth, videoHeight: video.videoHeight});
        const position = () => {
            lastPosition = performance.now();
            send("position", {position: video.currentTime});
        };
        lastPosition = -Infinity;
        on("loadedmetadata", () => {
            if (pendingSeek != null) video.currentTime = pendingSeek;
            pendingSeek = undefined;
            select();
            send("prepared", {duration: Number.isFinite(video.duration) ? video.duration : 0,
                ...size(), tracks: tracks()});
        });
        on("playing", () => send("state", {state: "PLAYING"}));
        on("pause", () => {
            if (!video.ended && video.paused && video.readyState) {
                position();
                send("state", {state: "PAUSED"});
            }
        });
        on("waiting", () => { if (!video.paused) send("state", {state: "BUFFERING"}); });
        on("timeupdate", () => {
            if (video.readyState && performance.now() - lastPosition >= 250) position();
        });
        on("seeked", position);
        on("progress", () => {
            const ranges = video.buffered;
            if (ranges.length) send("buffered", {buffered: ranges.end(ranges.length - 1)});
        });
        on("resize", () => send("size", size()));
        on("ended", () => { position(); send("ended"); });
        on("error", () => {
            if (!video.error) return;
            const codes = ["INTERNAL", "IO_ERROR", "IO_ERROR", "DECODE_FAILED", "UNSUPPORTED_FORMAT"];
            send("error", {code: codes[video.error.code] || "INTERNAL", message: video.error.message || "Video error"});
        });
        for (const name of ["addtrack", "removetrack", "change"]) {
            video.textTracks.addEventListener(name, () => {
                if (name === "addtrack") select();
                send("tracks", {tracks: tracks()});
            }, {signal});
        }
        if (m.bytes) {
            const blob = new Blob([new Uint8Array(m.bytes)], {type: m.mimeType || "application/octet-stream"});
            blobUrl = URL.createObjectURL(blob);
        }
        video.src = blobUrl || m.url;
        video.load();
    }
    return m => {
        try {
            switch (m.op) {
                case "open": open(m); break;
                case "play": {
                    const request = playRequest = video.play();
                    request?.catch(error => {
                        if (events && playRequest === request) emit({gen: Number(video.dataset.gen),
                            event: "error", code: "INTERNAL", message: String(error)});
                    });
                    break;
                }
                case "pause": playRequest = undefined; video.pause(); break;
                case "stop": release(); break;
                case "seek":
                    if (video.readyState) video.currentTime = m.seconds;
                    else pendingSeek = m.seconds;
                    break;
                case "volume": video.volume = m.volume; break;
                case "muted": video.muted = m.muted; break;
                case "rate": video.defaultPlaybackRate = video.playbackRate = m.rate; break;
                case "loop": video.loop = m.loop; break;
                case "fit": video.style.objectFit = m.fit; break;
                case "track": caption = m.trackId; select(); break;
            }
        } catch (error) {
            if (events) emit({gen: Number(video.dataset.gen), event: "error", code: "INTERNAL", message: String(error)});
        }
    };
}
