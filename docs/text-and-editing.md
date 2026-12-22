# Typography, Layout Results, and Atomic Editing Contract

This specification defines the public read-only `TextLayoutResult` contract shared across rendering, editing, and accessibility; the versioned atomic editing and IME protocol; exact platform offset units; and normative Unicode, OpenType, localization, and print-licensing rules.

---

## 1. Read-Only `TextLayoutResult` as Shared Ground Truth

### 1.1 Why Raw `glyphId[]` Streams Are Insufficient
A single `ffi` ligature glyph maps to three logical characters; a family or flag emoji spans multiple Unicode codepoints; and a single logical offset at an LTR/RTL Bidi boundary maps to **two distinct visual caret positions** depending on affinity. Raw `GlyphRunPrimitive` streams cannot reconstruct editing or accessibility geometry on their own.

### 1.2 Immutable Version-Stamped Paragraph Layout Artifact
`kala-ui-media` produces an immutable, paragraph- and revision-indexed **`TextLayoutResult`** consumed jointly by `Scene` encoding, pointer selection, caret navigation, IME candidate anchoring, and screen-reader `Character Extents`:
1. **Structural Mapping**: Retains source text range, resolved font face/instance descriptors, **glyph clusters**, **UAX #29 grapheme clusters**, **permitted caret stops** (including proportional ligature carets), explicit glyph origins and advances, line breaks, `Alphabetic` / `Central` baselines, inline atomic embeds, and visual run ordering. Pure read-only labels may construct reverse edit-lookup tables lazily on first selection or A11y query.
2. **Unified Geometric Queries**:
   - `hitTest(localPoint)` -> `(logicalOffset, CaretAffinity.LEADING | TRAILING)`
   - `caretGeometry(logicalOffset, CaretAffinity)` -> physical caret segment & slope/orientation
   - `moveCaretVisually(logicalOffset, affinity, VisualDirection)` -> next visual stop across mixed Bidi or vertical columns
   - `selectionBoxes(startOffset, endOffset)` & `rangeBounds(startOffset, endOffset)` -> disjoint visual highlight rectangles
3. **Normative Paragraph Shaping Pipeline**:
   - Resolves paragraph Bidi embedding levels (**UAX #9**) -> segments by script, `Locale` (`locl`), vertical orientation (**UAX #50**), and deterministic font-fallback unit (codepoint/cluster with `.notdef` tofu metrics and revisioned async font-load replacement) -> shapes runs -> computes **UAX #14** line breaks using shaped advances, **re-shaping line-break boundaries** whenever breaking splits a ligature, kerning pair, or contextual join -> executes **per-line UAX #9 Rule L2 visual reordering**.
4. **Separated Document Snapshot vs. Layout Snapshot**:
   - Piece Table / B-Tree Rope document snapshots are decoupled from `TextLayoutResult` caches.
   - **Cross-Leaf Grapheme Context**: Rope leaf boundaries propagate UAX #29 boundary state (e.g., odd/even runs of Regional Indicator symbols so flag pairs across chunk splits never mis-segment).
   - **Decomposed Edit Complexity**: Cost is accounted separately across Rope tree lookup ($O(\log N)$), inserted-slice scanning ($O(M)$), dirty-paragraph boundary re-segmentation, and localized paragraph re-shaping/re-layout (`O(paragraphLength)`), rather than claiming `$O(\log N)$` covers end-to-end editing.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Clicking inside an `ffi` ligature or after a 7-codepoint ZWJ family emoji places the caret mid-surrogate or jumps two characters away from the screen-reader highlight box.
- **Acceptance Criterion**: Across mixed Arabic/Latin Bidi, `ffi` ligatures, ZWJ/flag emoji across Rope chunk boundaries, and `VERTICAL_LR` Mongolian runs, `hitTest(caretGeometry(i, affinity).center)` round-trips identically to `(i, affinity)`.

---

## 2. Versioned Atomic Editing, IME Protocol, and Data Transfer Lifecycles

### 2.1 Revision-Stamped Atomic Edit Transactions
While `sessionId` isolates stale callbacks from a *previously focused* field, within the *same* active session the user may move the selection, application logic may format text programmatically, or a remote link may retry a packet.
1. **Atomic Transaction Envelope**: Every IME or programmatic edit request carries:
   `(sessionId, baseEditRevision, opSequence, replaceRange, preeditClauses, committedText, newSelection)`
   where `editRevision` increments on every mutation to **text, selection, or composition state**.
2. **Accept, Deduplicate, or Reject & Resync**:
   - Matching `(sessionId, baseEditRevision)` applies atomically; duplicate `(sessionId, opSequence)` retries are idempotently ignored.
   - On `baseEditRevision` mismatch (e.g., programmatic text replacement raced with an in-flight IME update), the control deterministically rejects or rebases per policy and immediately **resets/resynchronizes the platform IME context** to the authoritative `editRevision`. Platforms whose native protocols omit revision tags track last-known shadow state inside the platform adapter and force an IME reset on divergence.
3. **Complete Lifecycle & Key Arbitration**:
   - Explicitly specifies selection replacement, composition cancel, reconversion, input validation/filtering, switching `readOnly` mid-composition, blur commit/discard policy, and **IME-isolated Undo/Redo grouping** (intermediate `Preedit` updates never enter the undo stack; finalizing `CommitText` records one atomic undo step).
   - **Key & Shortcut Arbitration**: While a `TextInputSession` has an active composition (`hasPreedit == true`), keystrokes consumed by candidate selection/dismissal (`Enter`, `Space`, `Escape`, arrow keys) **must not trigger** enclosing form submission, default dialog buttons, or global single-key shortcuts.

### 2.2 Explicit Per-Platform, Per-Method Offset Units
Offset units are declared explicitly per API contract and **never inferred from transport wire encodings**:

| Boundary / Platform API | Normative Offset Unit & Reference Origin |
| :--- | :--- |
| **Core `Document` & `TextLayoutResult`** | Explicit typed offsets (`Utf16Offset`, `CodePointOffset`, `GraphemeStop`), defaulting to validated UTF-16 indices on `CharSequence` boundaries |
| **Linux / BSD `IBus` (`SurroundingText`)** | **Unicode character (codepoint) count** (`uint` cursor & anchor)—*not* D-Bus UTF-8 byte length |
| **Wayland (`zwp_text_input_v3`)** | **UTF-8 byte offsets** within the current `surrounding_text` / `preedit_string` payload |
| **Android (`InputConnection`)** | **UTF-16 code units** for `deleteSurroundingText(beforeLength, afterLength)` vs. **Unicode codepoints** for `deleteSurroundingTextInCodePoints(...)` |
| **Windows `TSF` / macOS `NSTextInputClient` / Wasm `EditContext`** | **UTF-16 code units** (`ACP` / `NSRange` / JS string indices) |

- **Cluster Safety Rule**: User-driven cursor keys and `Backspace` operate on caret/grapheme rules, whereas **IME protocol range deletions execute on the exact requested unit** (validating surrogate-pair integrity without unconditionally expanding an IME's codepoint edit into deleting an entire base+mark cluster).

### 2.3 Delayed Clipboard (`DataTransfer`) Ownership and Quotas
- When registering a lazy `DataProvider` promise on the OS clipboard, the provider captures an **immutable document/asset snapshot reference** bounded by configurable memory quotas—never holding live mutable widget pointers.
- Defines explicit behavior on **window close, selection-ownership loss, and process exit**: either eagerly flushing plain/standard formats to the OS clipboard manager within a timeout budget or cleanly revoking outstanding promises without dangling native callbacks.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Pressing `Enter` to confirm a Japanese/Chinese IME preedit submits and closes the login dialog, or an IBus surrounding-text deletion after a 3-byte UTF-8 CJK character deletes 3 characters instead of 1 because UTF-8 byte offsets were assumed.
- **Acceptance Criterion**: Live CJK/Japanese IME tests verify `Enter`/`Escape` during active composition affect only preedit state; IBus codepoint offsets, Wayland UTF-8 byte offsets, and Android UTF-16/codepoint deletions all mutate exact expected ranges across ASCII, CJK, and astral emoji.

---

## 3. Normative Unicode, OpenType, Localization, and Print Rules

### 3.1 Standards-Exact Vertical and Complex Script Rules
1. **UAX #50 (`Vertical_Orientation`) Exact Fallback Order**:
   - Orientation is resolved per grapheme cluster. For both **`Tu`** and **`Tr`** (e.g., `U+30FC` Katakana-Hiragana Prolonged Sound Mark `ー`), the shaper **first checks the font for a vertical alternate glyph (`GSUB` `vert`)**; *only when no vertical alternate exists* does `Tu` render upright (`0°`) and `Tr` fall back to engine `90°` clockwise rotation.
2. **Mutually Exclusive Engine Rotation vs. Font Pre-Rotation (`vert` vs. `vrt2`)**:
   - Runs rotated `90°` by the layout engine apply horizontal shaping features and **must never enable `vrt2`**, whereas upright vertical runs enable `vert` (not `vrt2` unless explicitly taking the font-pre-rotated path without engine rotation), preventing double `180°` rotation.
3. **Hebrew vs. Cursive Joining Scripts**:
   - Standard Hebrew uses **UAX #9 Bidi + `GPOS` (`mark` / `mkmk`) diacritic and cantillation positioning** and does **not** pass through the Arabic/Mongolian cursive joining (`isol`/`init`/`medi`/`fina`) state machine.
4. **Traditional Mongolian Unicode 16+ Alignment**:
   - Recognizes `FVS1`–`FVS3` (`U+180B..U+180D`) and `FVS4` (`U+180F`) as Free Variation Selectors and `U+180E` as `MVS`. Following **Unicode 16.0+ (Chapter 13)**, separated case suffixes use `MVS (U+180E)` while retaining full shaping compatibility and regression suites for legacy `NNBSP (U+202F)` texts.

### 3.2 Pinned Versions, Presentation-Only Bidi Isolates, and Font `fsType` Licensing
- **Pinned Standards & Verified Script Matrix**: Releases pin exact Unicode and CLDR data versions and publish the verified `(script, OpenType feature set, reference font)` compatibility matrix for each shaping tier.
- **Localization Contracts (`kala-ui-i18n`)**: Defines deterministic missing-key fallback chains, regional/timezone/number/date formatting overrides, argument validation, and atomic hot-swap semantics. **Unicode Bidi isolate wrappers (`U+2068 FSI` .. `U+2069 PDI`) apply strictly at the formatted presentation layer**—copy-to-clipboard, text search, editable buffer storage, and raw semantic value queries expose clean unpolluted source strings or explicit offset mappings.
- **Font `OS/2.fsType` Licensing & Paginated Vector Printing (`kala-ui-print`)**:
  - Before subsetting or embedding a font into a vector PDF or streaming font bytes to a remote viewer, `kala-ui-media` inspects **OpenType `OS/2.fsType` embedding permissions** (and separate remote-distribution policy flags)—refusing restricted raw font export and falling back to authorized bundled fonts or pre-rasterized glyph bitmaps/outlines where permitted.
  - **`kala-ui-print` Paginated Re-Layout**: Printing **re-layouts content from a paginatable document/report source** rather than dumping a live screen `Scene`—ensuring a 10,000-row virtualized table prints all 10,000 rows across pages with logical selectable text order, searchable Unicode mappings, and deterministic vector/raster fallbacks for unsupported effects or `ExternalSurfacePrimitive`s.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Enabling `vrt2` alongside engine `90°` rotation flips `U+30FC` or Latin runs upside-down (`180°`), or printing a `VirtualList` exports a 1-page PDF containing only the 18 currently visible screen rows.
- **Acceptance Criterion**: `U+30FC` uses the font's `vert` glyph when present and rotates `90°` CW exactly once when absent; `fsType`-restricted fonts never stream raw font tables over Remote UI; paginated print jobs render off-screen items in logical reading order.
