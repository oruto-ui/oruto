## Shell & Titlebar
app-title = Oruto Chat
status-online = Online
btn-screenshot = Screenshot
tooltip-toggle-theme = Toggle theme
tooltip-language = Language
lang-auto = Auto (System)
backend-cpu = CPU
backend-raster = Raster

## Navigation Rail & Sidebar
nav-all = All chats
nav-groups = Groups
nav-direct = Direct messages
nav-screenshot = Take screenshot
chats-title = Chats
filter-all = All
filter-groups = Groups
filter-direct = Direct
search-chats = Search chats...
flag-pin = PIN
flag-mute = MUTE
flag-pin-mute = PIN · MUTE
status-typing = typing...
menu-pin-toggle = Pin / Unpin
menu-mute-toggle = Mute / Unmute
menu-mark-unread = Mark as Unread

## Workspace Header, Announcement & Search
tooltip-search-messages = Search messages
tooltip-toggle-drawer = Toggle info drawer
tooltip-dismiss-announcement = Dismiss announcement
tooltip-close-search = Close message search
btn-edit = Edit
search-messages-placeholder = Filter messages in this conversation...
dialog-announcement-title = Edit Group Announcement
dialog-announcement-placeholder = Write a pinned notice for group members...
btn-save = Save
btn-cancel = Cancel
announcement-empty = No group announcement yet.
announcement-updated-toast = Group announcement updated
announcement-updated-system = You updated the group announcement

## Messages, Roles & Context Actions
self-name = You
role-owner = Owner
role-admin = Admin
role-bot = Bot
menu-reply = Reply
menu-copy-text = Copy Text
menu-pin-desktop = Pin to Desktop
menu-recall = Recall
msg-recalled-system = You recalled a message
preview-image = [Image] { $text }
preview-sticker = [Sticker] { $label }
replying-to = Replying to { $sender }: { $preview }

## Composer & Emoji Popover
btn-emoji = Emoji
btn-image = Image
btn-paste-image = Paste Image
toggle-hide-capture = Hide on capture
hotkey-on = Ctrl+Alt+A: On
hotkey-off = Hotkey: Off
composer-hint = Enter to send · Shift+Enter for newline · Drop images anywhere
btn-send = Send
tab-emoji = Emoji
tab-stickers = Stickers
tooltip-cancel-reply = Cancel reply
tooltip-remove-attachment = Remove attachment

## Right Drawer & Lightbox
section-announcement = Announcement
section-shared-media = Shared Media ({ INTEGER($count) })
section-members = Members ({ INTEGER($total) } · { INTEGER($online) } online)
search-members = Search members...
menu-mention = Mention
menu-direct-message = Direct Message
toast-thread-note = Started local thread note for { $name }
btn-copy = Copy
btn-pin = Pin
btn-save-png = Save PNG
btn-close = Close

## Dialogs & Toasts
dlg-attach-image = Attach Image
dlg-filter-images = Images
dlg-save-image = Save Image
dlg-save-screenshot = Save Screenshot
dlg-filter-png = PNG Image
toast-file-picker-unavailable = File picker unavailable on this host.
toast-attached = Attached { $name }
toast-read-image-failed = Could not read image file.
toast-clipboard-unavailable = Clipboard unavailable on this host.
toast-clipboard-no-image = No image found in clipboard.
toast-clipboard-pasted = Pasted image from clipboard
toast-clipboard-invalid = Invalid clipboard image.
toast-clipboard-copy-unavailable = Clipboard image copy unavailable.
toast-copied = Copied to clipboard
toast-image-copied = Image copied to clipboard
toast-hotkey-released = Global screenshot hotkey released.
toast-hotkey-unavailable = Global shortcuts unavailable on this host.
toast-hotkey-failed = Could not register Ctrl+Alt+A (already in use or denied).
toast-hotkey-active = Global hotkey Ctrl+Alt+A active.
toast-save-unavailable = File save dialog unavailable.
toast-saved = Saved { $name }
toast-save-failed = Save failed.
toast-screenshot-sent = Screenshot sent ({ INTEGER($width) } × { INTEGER($height) })
toast-screenshot-unavailable = Screen capture was unavailable or cancelled.
toast-screenshot-failed = Failed to open screenshot overlay.
toast-screenshot-cancelled = Screenshot cancelled.
toast-screenshot-copied = Screenshot copied to clipboard.
toast-pin-copied = Pinned image copied to clipboard.
toast-pin-failed = Unable to pin image window.

## Screenshot Overlay
overlay-window-title = Oruto Screenshot
overlay-hint = Drag to select · Double-click or Enter to send · Esc to cancel
overlay-size = { INTEGER($width) } × { INTEGER($height) }
tool-rect = Rectangle
tool-ellipse = Ellipse
tool-arrow = Arrow
tool-brush = Brush
tool-mosaic = Mosaic
tool-undo = Undo
tool-pin = Pin
tool-save = Save
tool-copy = Copy
tool-cancel = Cancel
tool-send = Send

## Stickers
sticker-smile = Happy
sticker-thumbs = Nice!
sticker-rocket = Launch
sticker-party = Celebrate
sticker-coffee = Coffee
sticker-fire = Hot Fix
sticker-ship = Ship It
sticker-wow = Awesome

## Dates & Member Titles
time-today = Today
time-yesterday = Yesterday
time-today-at = Today { $time }
title-rendering-lead = Rendering Lead
title-typography = Typography & Text
title-design-systems = Design Systems
title-platform-win32 = Platform Win32
title-vulkan = Vulkan Backend
title-build-release = Build & Release
title-accessibility = Accessibility
title-shaders = Shaders & Glass
title-automated-checks = Automated Checks
title-developer = Developer

## Conversations & Announcements
conv-core-title = Oruto Core Engineering
conv-core-sub = 10 members · 7 online
conv-design-title = Design & Motion Studio
conv-design-sub = 7 members · 4 online
conv-maya-sub = Online · Rendering Lead
conv-ops-title = Release Ops
conv-ops-sub = 5 members · muted
conv-devon-sub = Online · Typography & Text
conv-saved-title = Saved Messages
conv-saved-sub = Notes, images & screenshots
ann-core = Release freeze Friday 18:00. Run ./gradlew check --configuration-cache before pushing. Report WebView or screenshot regressions here with annotated captures.
ann-design = Use semantic ThemePalette tokens for every surface and border so Light, Dark, and High Contrast stay balanced.
ann-ops = All examples keep zero java.desktop and zero reflection. Verify with :oruto-arch-checks:check.

## Seeded Messages
seed-core-1 = Maya Lin pinned a group announcement
seed-core-2 = Morning everyone! WebView2 Z-order and visibility sync landed cleanly on Win32.
seed-core-3 = Verified on both D3D11 and Vulkan — scrolling, minimize/restore, and modal occlusion all pass 100%.
seed-core-4 = Latest 60 Hz frame pacing snapshot after sparse-strip reuse:
seed-core-5 = Super clean curve! We're ready to dogfood the new standalone Chat example with the QQ-style screenshot tool.
seed-core-6 = Check complete: all core modules and architecture guardrails passed with zero reflection.
seed-design-1 = Elena Sato created Design & Motion Studio
seed-design-2 = Sharing the updated liquid glass refraction study for light and dark surfaces.
seed-design-3 = Optical bevel IOR 1.52 dispersion test:
seed-maya-1 = Hey! Could you grab a quick screenshot of the new composer bar when you get a chance?
seed-maya-2 = You can click the scissors icon or press Ctrl+Alt+A to annotate and send it right here.
seed-ops-1 = Release Ops checklist updated
seed-ops-2 = Scheme C split keeps examples clean and minimal-privilege with zero native access in Chat.
seed-ops-3 = Headless smoke checks enabled across example-common and example-chat.
seed-devon-1 = HarfRust color emoji fallback is wired through ExampleFonts.resources().
seed-devon-2 = Awesome, emojis and monospace shortcuts both render crisply.
seed-saved-1 = Personal scratchpad — saved locally in memory
seed-saved-2 = Tip: Drop PNG/JPG/WebP images onto the window or paste from clipboard with Ctrl+V.

## Offline Auto-Replies
reply-image = Got the screenshot — super sharp! I'll check the layout details and follow up shortly.
reply-sticker = Love that sticker! Ready to ship the next milestone.
reply-hello = Hey! Everything is running smoothly on the latest build.
reply-screen = Try the screenshot button or Ctrl+Alt+A — you can annotate, pin, or send straight here.
reply-maya = Sounds great! I'll review it right after the frame pacing check.
reply-default = Received — nice work on the shader timing pass.
