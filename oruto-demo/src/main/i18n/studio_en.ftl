## Oruto Studio
workspace = WORKSPACE
studio = Clip Studio
controls = Controls
library = Library
notes = Notes & Code
graphics = Graphics & Glass
desktop = Desktop & System
playing = Playing
paused = Paused
transport = Play / Pause
select-all = Select all
reset = Reset
export-clip = Export Clip
gain = Gain { NUMBER($value, minimumFractionDigits: 1, maximumFractionDigits: 1) } dB
ready = Ready
opened = Opened { $page }
dev-tools = F12  ·  Toggle DevTools
clip-count = { $count ->
    [one] { INTEGER($count) } clip
   *[other] { INTEGER($count) } clips
}
