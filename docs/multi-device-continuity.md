# Multi-Device Continuity and Display Handoff (Design Notes)

> **Status**: Exploratory architecture and future roadmap note. None of the new optional modules (`:oruto-remote-codec`, `:oruto-continuity`) are implemented yet; this document records the agreed boundaries, reuse of existing foundations, engineering constraints, and phased plan for future work.

## 1. Scope and Architectural Boundary

Multi-device features split into two fundamentally different categories:

- **In Scope — Application-Level Continuity (Optional Pure-Java Modules)**:
  Moving or extending an Oruto application's own windows, docking panels, scenes, pointer/stylus/keyboard/gamepad inputs, clipboard items, files, and lightweight state across devices (desktop, tablet, phone, Linux KMS, browser/PWA). Requires no OS accessibility hooks or privileged input injection, and aligns cleanly with Oruto's `:oruto-arch-checks` guardrails.
- **Out of Scope for Core — OS-Level Global KVM**:
  Controlling arbitrary non-Oruto OS applications across machines (Synergy / Input Leap / Apple Universal Control style) requires platform-specific low-level hooks, input injection, and sensitive system permissions (Windows UIPI limits, macOS Accessibility + Input Monitoring, Wayland `xdg-desktop-portal` `InputCapture`/`RemoteDesktop` or `/dev/uinput`, Android Bluetooth HID/ADB). If ever pursued, it belongs in a separate application or standalone FFM module outside Oruto's core runtime and standard `oruto-platform-*` hosts.

---

## 2. Existing Foundations Already in Oruto

Oruto's architecture already provides most of the underlying primitives required for cross-device continuity:

1. **Immutable `Scene` Decoupled from Host Surfaces**:
   Single-writer UI commits produce immutable `Scene` snapshots rendered against abstract `Surface` capabilities (`oruto-spi`), independent of whether the target is a local window or a remote peer.
2. **Live Web Mirroring & Remote GPU Ladder (`oruto-platform-web`)**:
   `WebMirrorEndpoint` + `MirroringSurfacePresenter` stream native windows and owned popups to browsers with zero GPU readback, zero idle cost when unobserved, separate `observeToken` / `controlToken` credentials, per-peer pointer ID namespacing, and an automatic **WebGPU → WebGL2 → Dirty-Region Planar+LZ4/Deflate Raster** rendering ladder (`WebGPUSession`).
3. **In-Memory `SceneDeltaEngine` (`oruto-scene`)**:
   Already computes incremental `Scene` diffs, coalesces consecutive updates for slow consumers, emits full snapshots for recovery, and attaches ordered `ReliableRecord` control messages.
4. **Adopted External Surfaces, Live Subtree Transfer, & Multi-Input Bridging (`oruto-core`)**:
   - `WindowManager.adopt(WindowSurface, WindowSpec)` mounts sessions onto externally supplied surfaces.
   - `MovableContent` relocates live `Widget` subtrees and `StateOwner` state without destroying scroll positions or local state.
   - `SessionMirrorCoordinator` already bridges remote `ControllerCapability`, `DropTargetCapability`, and IME adapters into a host session.
   - `HostPointerEvent` carries pressure, tilt, twist, and relative deltas; keyboard input separates USB HID `PhysicalKey`, `LogicalKey`, and committed text; `PointerLockCapability` provides unbounded relative pointer deltas.

---

## 3. Cross-Device Display Handoff (Three Tiers)

### Tier 1: Zero-Install Browser / PWA Handoff (`WebMirrorEndpoint`)

Extends the existing live web mirror into active handoff ("move this window to a tablet/laptop and pull it back anytime"):

- **Handoff lifecycle**: When transferred to a remote browser, the local native window can hide and enter `HIBERNATED` (releasing framework VRAM to `0 B`) while enabling `allowRemoteResize(true)` so the remote device's logical size and DPI drive layout. Pulling back un-hibernates the local window cleanly.
- **Transport & browser capability reality**:
  - Over plain LAN `http://`, browsers disable WebGPU (`navigator.gpu`), but **`WebGL2` does not require a Secure Context**—`oruto-platform-web` automatically uses WebGL2 hardware-accelerated rendering rather than dropping to software raster.
  - However, **Secure Context (`https://` / `wss://`)** is required for: encrypted transport of `controlToken` and input streams, WebGPU, Async Clipboard API (`navigator.clipboard.read/write`), Service Worker / PWA installation, and Gamepad API in newer Chromium/Safari releases.
  - Practical pairing options: QR code + mDNS discovery, paired with reverse-proxy / Tailscale HTTPS or guided local TLS when full browser capabilities are desired, and native-to-native encryption in Tier 3.

### Tier 2: Companion Secondary Windows & Offloaded Panels

Instead of moving the entire app, offload a single secondary window or `DockWorkspace` panel (e.g., canvas preview, inspector, timeline, presenter notes) onto a tablet or second machine while sharing the host's live reactive `Signal` state:

- **Preferred migration mechanism (`MovableContent` + `WindowManager.adopt`)**:
  `WindowHostSession.surface` is intentionally `final`, and presentation controllers, accessibility adapters, IME coordinators, popups, and GPU swapchains bind tightly to one host surface lifetime. Rather than adding risky in-place `rebindSurface(...)` mutation, create a fresh `WindowHostSession` on the remote `WindowSurface` via `WindowManager.adopt(...)` and transfer the live subtree across sessions using `MovableContent` (and `DockStateCodec` for panel metadata), retiring or hibernating the old local session cleanly.

### Tier 3: Native-to-Native `SceneDelta` Continuity (`:oruto-remote-codec`)

Implement the planned pure-Java `:oruto-remote-codec` module to drive thin native Oruto clients (desktop, Android, Linux KMS) without video encoding:

- **Key advantages over H.264/HEVC streaming**: Native-DPI crisp text and vector rendering, near-zero bandwidth on static UIs, no video encoder overhead, and local 120 Hz evaluation of `compositionTracks` (scroll/spring animations) plus local cursor prediction on the remote client to hide 10–40 ms Wi-Fi RTT.
- **Content-addressed resource synchronization (critical design pillar)**:
  `SceneDeltaEngine` already handles scene-tree diffs; the primary network challenge is asset delivery. The wire protocol must treat **content-addressed resource caching** (hash-indexed font face slices, glyph sets, `ImageResourceId` payloads, client cache manifest handshake on reconnect, bounded LRU eviction, and backpressure) as a first-class layer.
- **Shared protocol with IDE Remote Preview**: Designing `:oruto-remote-codec` around a clean transport-agnostic frame/delta + input stream lets a future IntelliJ IDEA live preview plugin reuse the exact same wire codec.
- **Explicit capability degradation boundaries**: Non-OSR native child views (`WebView2`, `WKWebView`, `WebKitGTK`) and local-only GPU handles (`ExternalSharedFrame`) cannot cross network boundaries directly and must fall back to OSR pixel frames or explicit placeholders during remote presentation.

---

## 4. Cross-Device Input and Companion Capabilities

### In-App Input Sharing (Zero OS Privileges)

- **Virtual Edge Crossing**: Maintain a logical cross-device layout topology (extending the model of `DisplayTopologyCapability`) across participating Oruto windows. Crossing a linked window edge engages `PointerLockCapability` locally, forwards `relativeDeltaX/Y` and key events to drive a remote cursor inside the target Oruto window, and unlocks upon returning across the boundary.
- **Wireless Peripheral Borrowing**: Stream tablet stylus/touch (`HostPointerEvent` with pressure/tilt/twist), phone gamepad/rotary controls (`ControllerCapability`), or mobile IME (`IMEInputCapability`) directly into the host session via `SessionMirrorCoordinator`.

### High-Value Companion Features Over the Same Channel

- **Clipboard & File Relay**: Pair directly with async per-format `AsyncDataTransfer` / `ClipboardCapability` and streamable `StorageCapability` (transferring heavy payloads only when pasted/dropped).
- **Lightweight State Handoff**: Transfer only compact application state (route URI, document scroll/selection anchor, `DockLayout`) so a native Oruto instance on the target device opens locally with zero streaming latency.
- **Optional Audio Follow**: Stream `oruto-audio` PCM ring-buffer frames to accompany a handed-off media/creative window.

---

## 5. Proposed Module Topology and Phased Plan

All new modules remain strictly optional, reflection-free, `java.desktop`-free, and `Linker`-free to preserve `:oruto-arch-checks` guardrails:

1. **Phase 1 — Browser Handoff & Companion Panel Prototype (`oruto-platform-web`, `oruto-core`, `oruto-widgets-docking`)**:
   - Add handoff mode to `WebMirrorEndpoint` (local window hide + `HIBERNATED`, remote sizing takeover, pull-back restore).
   - Wire `MovableContent` + `WindowManager.adopt(...)` for offloading individual `DockPanel`s to a companion browser/remote surface.
2. **Phase 2 — `:oruto-remote-codec` (Pure Java Wire Protocol)**:
   - Compact binary codec for `SceneDelta`, `ReliableRecord`, content-addressed font/image resource caching, and remote input/clipboard/controller frames (also reusable for IDE live preview).
3. **Phase 3 — `:oruto-continuity` (Optional Multi-Device Mesh Module)**:
   - LAN discovery (mDNS / QR pairing), authenticated encrypted transport (TLS / SPAKE2-paired channel), cross-device topology, in-app edge-crossing pointer/stylus sharing, clipboard/file relay, and lightweight state handoff.
   - Thin native Oruto receiver host (desktop / Android / KMS) consuming `:oruto-remote-codec`.
