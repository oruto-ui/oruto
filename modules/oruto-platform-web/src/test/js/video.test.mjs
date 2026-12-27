import assert from "node:assert/strict";
import test from "node:test";
import {bindVideo} from "../../main/resources/org/glavo/oruto/platform/web/client/video.js";

class Video extends EventTarget {
    style = {};
    dataset = {};
    textTracks = Object.assign(new EventTarget(), {length: 1, 0: {id: "en", language: "en"}});
    buffered = {length: 2, end: i => 2 + i};
    videoWidth = 640;
    videoHeight = 360;
    duration = 12.5;
    readyState = 0;
    currentTime = 0;
    paused = true;
    load() { this.readyState = 0; this.currentTime = 0; }
    removeAttribute(name) { delete this[name]; }
    pause() { this.paused = true; }
    play() { this.paused = false; return Promise.resolve(); }
    fire(type) { this.dispatchEvent(new Event(type)); }
}

test("video metadata, controls and throttled events follow the current source", () => {
    const video = new Video(), events = [];
    const command = bindVideo(video, event => events.push(event));
    assert.equal(video.style.pointerEvents, "none");
    assert.equal(video.playsInline, true);
    assert.equal(video.controls, false);
    command({op: "fit", fit: "cover"});
    command({op: "volume", volume: 0.5});
    command({op: "muted", muted: true});
    command({op: "rate", rate: 1.5});
    command({op: "loop", loop: true});
    command({op: "open", generation: 1, url: "movie.webm"});
    assert.equal(video.style.objectFit, "cover");
    assert.equal(video.volume, 0.5);
    assert.equal(video.muted, true);
    assert.equal(video.playbackRate, 1.5);
    assert.equal(video.loop, true);
    command({op: "seek", seconds: 2});
    command({op: "track", trackId: "en"});
    command({op: "play"});
    video.readyState = 1;
    video.fire("loadedmetadata");
    assert.equal(video.currentTime, 2);
    assert.deepEqual(events[0], {gen: 1, event: "prepared", duration: 12.5, videoWidth: 640,
        videoHeight: 360, tracks: [{id: "en", language: "en", label: "", kind: "SUBTITLE", selected: true}]});
    video.fire("playing");
    assert.equal(events.at(-1).state, "PLAYING");
    video.fire("waiting");
    assert.equal(events.at(-1).state, "BUFFERING");
    video.fire("progress");
    assert.equal(events.at(-1).buffered, 3);
    for (let i = 0; i < 20; i++) video.fire("timeupdate");
    assert.equal(events.filter(e => e.event === "position").length, 1);
    command({op: "track", trackId: null});
    assert.equal(video.textTracks[0].mode, "disabled");
    command({op: "open", generation: 2, url: "next.mp4"});
    video.error = {code: 3, message: "bad data"};
    video.fire("error");
    assert.deepEqual(events.filter(e => e.event === "error"),
        [{gen: 2, event: "error", code: "DECODE_FAILED", message: "bad data"}]);
    command({op: "stop"});
    video.fire("ended");
    assert.equal(events.at(-1).event, "error");
    assert.equal(video.src, undefined);
});

test("replacement and disposal revoke object URLs and suppress obsolete play failures", async t => {
    const video = new Video(), events = [], urls = [];
    t.mock.method(URL, "createObjectURL", blob => {
        assert.equal(blob.size, 3);
        assert.equal(blob.type, "video/mp4");
        return "blob:" + urls.push(blob);
    });
    const revoke = t.mock.method(URL, "revokeObjectURL", () => {});
    const command = bindVideo(video, event => events.push(event));
    const bytes = new Int8Array([-1, 0, 1]);
    command({op: "open", generation: 1, bytes, mimeType: "video/mp4"});
    assert.deepEqual(new Uint8Array(await urls[0].arrayBuffer()), new Uint8Array([255, 0, 1]));
    video.play = () => Promise.reject(new Error("playback denied"));
    command({op: "play"});
    command({op: "open", generation: 2, bytes, mimeType: "video/mp4"});
    command({op: "play"});
    await Promise.resolve();
    assert.deepEqual(events, [{event: "error", gen: 2, code: "INTERNAL", message: "Error: playback denied"}]);
    command({op: "stop"});
    command({op: "stop"});
    assert.deepEqual(revoke.mock.calls.map(c => c.arguments[0]), ["blob:1", "blob:2"]);
});
