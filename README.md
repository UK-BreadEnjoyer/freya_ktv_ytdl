# Freya KTV
Personal sideload karaoke host for Cameron phone/tablet. Not public, not Play.
Import own audio/video catalogue, QR local-network guest queue, lyrics cache, pinyin/Jyutping/romaji.

## 1.1 — YouTube
- Search YouTube in-app (host + QR guest page) with no API key: the LAN
  server proxies metadata search via public Invidious/Piped instances
  (`GET /api/ytsearch`), with direct-instance fallback in the page and an
  optional YouTube Data API key (host only, stored on-device) tried first.
  Paste-a-link and "Open search on YouTube" always work if search is down.
- Playback is the official YouTube IFrame embed only — stream, no
  download/rip. `yt-embed.html` is served by the LAN server so the player
  gets a real http origin; it reports time/state to the host page, so the
  lyrics/pinyin/Jyutping overlay and line/word highlight follow embed time.
- Mixed queue: uploaded files and YouTube songs play sequentially; guests
  can add either. Embed-blocked videos (101/150) toast and auto-skip.
- Brave: the WebView cannot use Brave's ad-blocking, so ads may show in
  the embed (noted in-app). "Open in Brave" buttons open youtube.com in
  com.brave.browser (fallback: default browser); queue/lyrics don't follow.
- Vocal cut / key change apply to uploaded files only, not streams.

Build: local Gradle binary + recipe in ~/workspace/study-tool-apk/BUILD-NOTES.md
(GRADLE_OPTS must match org.gradle.jvmargs in android/gradle.properties).
Tests: `node web/test.mjs`.
APK: ~/workspace/your_files/ktv-host-1.1.apk (versionCode 2, same signer as 1.0).

## 1.2 — Updates from private GitHub repo (historical; superseded by 1.4)
Repo: UK-BreadEnjoyer/ktv-host (private). App checks
`GET /repos/UK-BreadEnjoyer/ktv-host/releases/latest`.
Private repos need auth and no token is embedded in the APK. Cameron pastes a
fine-grained token (only this repo, Contents read-only) in App updates panel;
stored only on device (localStorage). Optional public fallback repo
(owner/repo) checked without token if private check fails.
Release process: build APK, create GitHub release tag vX.Y with APK asset.

## 1.3 — YouTube paste-link fix
Pasted/guest links fetch real title/artist via YouTube oEmbed (noembed
fallback) before storing/lyric-searching; 《》 titles parsed (e.g.
薛之謙 Joker Xue《肆無忌憚》 -> 肆無忌憚). Placeholder "YouTube song"
entries from <=1.2 are repaired and lyric cache unpoisoned. Embed fallback
chain: IFrame youtube.com -> youtube-nocookie -> plain embed iframe
(referrerpolicy strict-origin-when-cross-origin, widget_referrer, origin);
WebView third-party cookies enabled. Error: tap play retries, queue
auto-skips after 5s. APK: ~/workspace/your_files/ktv-host-1.3.apk (vc4).
Player UI 1.3: no progress bar; big transparent centre -10/play/+10,
bottom big transparent QR/queue/lyrics/next/settings/exit icons,
sliders (vocal/speed/key/volume/offset) in professional settings side
panel, queue side panel.

## 1.4 — Renamed to Freya KTV
Renamed from KTV Host to Freya KTV everywhere user-visible (launcher label,
host page, QR guest page). Package stays `com.cameron.ktvhost` (and internal
storage/bridge names are unchanged), so 1.4 installs in place over 1.3 with
catalogue/queue/settings kept. Updater now checks the public repo
UK-BreadEnjoyer/freya-ktv (`GET /repos/UK-BreadEnjoyer/freya-ktv/releases/latest`),
no token needed or embedded.
APK: ~/workspace/your_files/freya-ktv-1.4.apk (versionCode 5).

## Public repo
Cameron chose public instead of private (27 Dec): repo
UK-BreadEnjoyer/freya-ktv public, updater checks releases with no token.
(Sections 1.1–1.3 above describe the app under its old KTV Host name/repo.)

## 1.5 — Launcher icon
Approved FREYA-style icon (cream/brown/orange microphone + YA bubble) as
launcher icon all densities + adaptive icon. APK:
~/workspace/your_files/freya-ktv-1.5.apk (versionCode 6). Note: icon PNGs
are binary and cannot be pushed via the GitHub connector snapshot; they live
in android/app/src/main/res/mipmap-*/ locally.

## 1.6 — YouTube search + playback fix
Search instances refreshed (api.piped.private.coffee first; old list was
dead/bot-blocked). Embed page now loads from
https://com.cameron.ktvhost/yt-embed.html, intercepted in MainActivity and
served from assets, so YouTube gets the app ID as Referer identity
(error 153 / "This video is unavailable" from file:// + 127.0.0.1 before).
No plain-iframe guess after an IFrame API error, so lyrics no longer
advance while nothing plays. In-app version label fixed (was stuck 1.4).
APK: ~/workspace/your_files/freya-ktv-1.6.apk (versionCode 7), GitHub
release v1.6. Phone check needed: search 肆無忌憚, play it.

## 1.7 — Pinyin, QR add, tap-to-hide controls
Pinyin/Jyutping toggle moved to bottom bar (A icon); roman.json now loads
via the intercepted app-ID origin (file:// fetch was blocked) and empty
roman caches from <=1.6 are invalidated. Guest POST body read as UTF-8
bytes not chars — Chinese titles hung the queue add ("Cannot reach the
host"). Controls auto-hide while playing and tap anywhere toggles them;
YouTube time updates no longer reset the hide timer, iframe tap-through.
APK: ~/workspace/your_files/freya-ktv-1.7.apk (versionCode 8), release
v1.7. Phone check needed. Source push pending at delivery.

## 1.8 — Automatic update prompt
Update check was manual-button only, so the app never told Cameron a new
release existed. Now checks on open, every 10 minutes, and on return to
the app; banner with Download update / Later (Later remembered per tag).
Includes all 1.7 fixes. APK versionCode 9, release v1.8.

## 1.9 / 1.10 — Traditional pinyin, QR tidy, ruby pinyin
Pinyin map merged with FREYA pinyinExtra (4,322 Traditional/less-common
chars; 燈/還/應該/顧 now covered), unknown CJK omitted from roman line,
cache v3. QR box/idle screen show only QR + larger code below, no URL.
1.10: pinyin/Jyutping as ruby above each character like FREYA, current
and next line, per-character highlight. versionCode 11, release v1.10.

## 1.11 — Simplified / Traditional lyrics switch
Bottom-bar 原/简/繁 button cycles original -> simplified -> traditional,
persisted. Conversion tables (OpenCC-derived, from FREYA zhConvert) in
roman.json zhT2S/zhS2T. versionCode 12, release v1.11.

## 1.12 — Intro auto-offset + tap sync
Cannot listen to embed audio (sealed; downloading it would be ripping).
Instead: compare MV duration with official-audio upload duration via
search; difference = extra intro, lyrics shifted automatically once per
song (toast shown, fine-tune in settings). Settings also has
"Singing starts now" tap-sync and "Auto-detect intro" retry.
versionCode 13, release v1.12.

## 1.13 — Tap-line sync
Settings -> Tap line to sync: full lyrics list (ruby pinyin, script
conversion applies), tap line being sung, offset set + saved per song.
versionCode 14, release v1.13.

## 1.14 — Banner, bigger animated lyrics, end cards
Scrolling "Next up" banner at top when queue non-empty. Lyrics bigger,
prev line fades out upward, current/next slide up (0.65s). YouTube
annotations off (iv_load_policy=3), iframe zoom-cropped 1.22x, and
auto-advance 2s before end when a next song is queued so end-cards
don't show. Note: YouTube gives no switch to fully remove end cards;
cards can still appear in last ~20s of a video with nothing queued.
versionCode 15, release v1.14.

## 1.15 — Drag / tap lyric sync on player
Drag vertically on lyrics scrubs offset live (30ms/px, indicator shown,
saved on release); tap prev/current/next line syncs to it instantly.
versionCode 16, release v1.15.

## 1.16 / 1.17 — Line highlight, tap-to-skip, offset mode, back
Line-by-line current line orange. Normal mode: tap line seeks song to
it, drag scrolls lyrics preview, release seeks. Bottom ±s offset-mode
toggle: drag scrubs offset, tap line syncs offset. Proper cog icon.
Android back closes panels/modals/player before exiting (JS __ktvBack).
versionCode 18, release v1.17.

## 1.19 — Smart import names, local analysis
Filename parsing: artist/title/English name any order, 《title>>,
mixed 薛之謙 Joker Xue; LRCLIB lookup tries swapped combos and adopts
real track/artist names. Word-by-word only for local files (streamed
= line-by-line). Local analysis: mid-channel vocal bandpass envelope
finds singing start (sets offset) and onset markers per character.
Heuristic — phone check needed. versionCode 20, release v1.19.

## 1.32 — AI vocal separation (local songs)
UVR MDX-Net (Kim Vocal 2 fp16 ONNX, 33 MB) downloaded once in player
settings (SHA-256 verified), then offline. Native ONNX Runtime
separates uploaded/watched-folder songs chunked on-device; vocal +
instrumental stems cached per song (WAV, ~10 MB/min each). Vocal cut
dial = separated singer level. Centre-channel fallback without stems.
YouTube streams unchanged (no audio access). APK now ~32 MB (ONNX
Runtime arm64 + armv7). versionCode 33, release v1.32.

## 1.67 — Separation engine removed, hook left for Cameron
The UVR MDX-Net / ONNX separation engine, model download and
auto-separation were removed. Buttons, queue, progress/cancel,
stem cache and stem playback routing all stay; existing stems
from older versions still play. Separate taps report
"Separation not available yet" until an engine is plugged in.

## Separation methods (after 1.67): centre / DSP / AI
Three ways to cut the singer, selected per job by method name.
All write/play the same cached stem pair (AAC .m4a, WAV
fallback); re-separating with another method replaces it, last
method wins (`stemInfo` shows `method=dsp|ai`).

- **Centre cut** (web player, instant): side-channel maths in
  the page. No stems, works while streaming local audio, but
  removes centred bass/drums/chords and leaves stereo echo.
- **`dsp`** (`DspSeparationEngine` + `DspSeparationCore`, plain
  Java, no model): adaptive spectral masking. STFT 2048/512,
  own FFT; per-bin instrument-floor tracking (whole-song
  percentile seed + fast-down/slow-up adaptation), singer F0
  tracked from the floor-excess spectrum, harmonic/formant-band
  masking combined with centre dominance as one cue (not a
  centre cut), sibilance and percussion guards, and a decaying
  per-bin tail state + held F0 for echo/reverb suppression in
  mid and side. Same mask on L/R (stereo preserved);
  instrumental = mix - vocal, stems sum exactly to the mix.
  Synthetic test (centred harmonic vocal + 3-tap stereo echo +
  centre bass/piano/drums + stereo pad/arp, 16 s): vocal+echo
  leak into instrumental -19.9 dB vs vocal RMS (centre cut
  leaves -13.1 dB residual RMS), instrument gain -0.95 dB
  (centre cut -27.3 dB), intro instruments -1.6 dB RMS
  (centre cut -13.8 dB). Speed ~1.9 s per minute of audio on
  the build VM; tablet estimate ~4-8 s/min plus decode/encode.
  Limits: centre instruments on the singer's exact harmonics
  are partly removed, harmony vocals at another F0 only get
  centre+excess cues, echo tails in gaps still leak
  (-9 dB in the synthetic gap), dense mixes leak more. It is
  the fast option, not the best-quality one.
- **`ai`** (`AiSeparationEngine` + `Fft7680`, restored from
  pre-1.67 1.66): UVR MDX-Net Kim Vocal 2 fp16 ONNX. Best
  quality, minutes per song. 33 MB model downloaded once in
  settings (SHA-256 verified), then offline; chunked
  on-device inference, NNAPI-vs-XNNPACK provider benchmark,
  crash-marker safe mode. Restoring ONNX Runtime
  (arm64 + armv7) grows the APK from ~0.7 MB to ~32.8 MB
  (debug build measured; model itself is not bundled).

### Native bridge contract (web -> MainActivity.Bridge)
- `stemSeparateUploaded(songId, method)` /
  `stemSeparateDoc(songId, docUri, method)` — method `"dsp"`
  or `"ai"`; return `true` if accepted, `false` if another
  job is busy (queue in web; poll `stemBusy()`/`stemStatus()`)
  or the AI model is missing (status then reports
  `error:AI model not downloaded yet`). Old no-method
  overloads default to `"dsp"`.
- `stemModelStatus()` — AI model: `"missing"` |
  `"downloading:<pct>"` | `"ready"` | `"error:<message>"`.
  `stemDownloadModel()` starts the one-time download;
  progress also arrives via the progress callback
  (kind `"model"`).
- `stemMethodStatus(method)` — `"ready"` for dsp, model state
  for ai. `stemMethods()` — `"dsp:ready,ai:<state>"`.
- Progress/cancel/status/stem playback are
  method-independent (`stemStatus`, `stemCancel`, `stemBusy`,
  `stemInfo`, `stemTiming`, `stemDelete`, `stemPrune`,
  `stemTouch` unchanged).

### Adding another separation engine
Implement `SeparationEngine`
(`android/app/src/main/java/com/cameron/ktvhost/SeparationEngine.java`)
— song file in, vocal + instrumental stem files out, progress
+ cancel — and select it in `StemSeparator.engineFor()`.
Helpers: `StemSeparator.decodeTo44100Stereo(file,
cancellation)`, `StemSeparator.AacWriter` / `WavWriter`,
`StemSeparator.wavTmp()` for the WAV fallback path.

## 1.70 — Stem badge
Cameron-approved stem badge (orange one-box-splits-to-three on dark
circle, inline SVG, no text) at the top-left of song cards whose AI
stems are downloaded/ready — library/search/artist cards, queue rows
(host + controller), controller cards and guest library rows. Legacy
stems with no recorded method count as AI (pre-DSP); DSP/centre/
in-progress songs get no badge. Updates live when separation or a
Separate-all batch finishes (cache cleared on stem progress/prune,
cards/queue/catalogue/controller state re-rendered).

## 1.71 — No Bilibili, read-only trim seconds
- Bilibili removed: no search source, embed/player, paired picture,
  guest or controller Bilibili. YouTube only; a pasted Bilibili link
  gets a plain "YouTube link only" status. A local song that had a
  paired Bilibili picture plays its local audio with no picture; a
  legacy Bilibili-only song toasts and skips instead of crashing.
- Song settings: "Video offset seconds" field removed (stored offset
  data left harmless). Trim Start/End seconds are read-only outputs
  (tabindex -1, skipped by D-pad focus) — only the Start/End trim
  flags edit trim; Clear trim stays.
- Controller mode: Player tab/panel and Open player removed; that
  spot is Leave room (disconnects to local). Home Player tile also
  becomes Leave room while joined and the Open-player bar hides, so
  a controller cannot start the local player. Transport/vocal/volume
  controls live in the controller Queue panel. Host/local Player
  unchanged.

## 1.72 — Controller IS the normal menu; TV tiles; Versions
- Controller: separate controller view/tabs/button removed. Join
  room is a small modal; once joined the normal home tiles/tabs/
  cards/song settings browse and edit the HOST library (local
  library stashed, restored on Leave room; host songs never enter
  the local DB/queue). Player tile becomes Leave room; no local
  player. Queue reorder/remove, transport/vocal/volume (Queue
  tab, both modes), edit name/artist/language/trim/video link,
  fetch/choose/paste lyrics, delete, Separate, separation
  method/auto/Separate-all in Settings, YouTube queue and file
  upload (`POST /ctl/upload`, room-code gated, streamed to the
  host imports cache) all apply on the host and sync back.
  State now carries lyrics/paired/stream id/trim/settings
  (room-code gated LAN only; still no files/URIs/artwork).
- Add your own songs tile: single upload icon (Venn icons gone).
- TV home tiles (from Cameron's TV photo): overscan-safe padding
  (3.5vw/3.2vh), icon centred upper and smaller, label
  bottom-right smaller — no label-over-icon overlap, no right-edge
  clipping, Add label fits.
- Settings → Versions: all GitHub releases listed, current
  marked, tap installs that version via the existing in-app
  download/install flow; older versions warn Android may block
  downgrades (uninstall first if it does).
- Smarter naming/lyrics: known artist aliases canonicalised
  (GEM/G.E.M./邓紫棋 -> G.E.M.邓紫棋, Joker Xue -> 薛之谦, Jay
  Chou -> 周杰伦, ...), known-artist side wins in either title
  order, brackets/official-MV/feat stripped. Lyrics search tries
  title x every artist variant, swapped artist/title, title
  variants, then LRCLIB free-text queries; confident pick accepts
  pinyin title vs Chinese track name (paomo vs 泡沫) on artist
  alias + close duration. Chosen lyrics rename the song to the
  real track/artist unless manually edited.

## 1.73 — Control tile, Disconnect, code-only join
- Controller: Player tile spot is a Control tile (same size/
  position) opening a control window (no video): Restart,
  Back 10s, Play/Pause, Forward 10s, Next, vocal/volume
  steppers, Queue, Settings, Leave room. Host Player unchanged.
- Disconnect button top-right while connected (also Leave room
  in Control/Settings). No local playback while joined — all
  playback on host/TV until disconnect.
- Join: room code only. Remembered host tried first, then LAN
  UDP discovery (broadcast FREYAKTV-DISCOVER <code> on 8766,
  host replies only to its own code), manual IP fallback shown
  only if discovery fails. Host shows IP below room code only
  until a controller connects, then hides it.

## 1.74 — Remote keyboard (Type on TV)
- Controller Control window + Settings: "Type on TV" box,
  paste/type and Send. When the host/TV focuses a text field
  (search, edit name/artist, lyrics paste, link, settings keys)
  the controller is prompted with that field's label and current
  value (password fields blank — value never sent). Send fills
  the host field and fires input/change. Room-code gated LAN
  only, 4000-char cap, values never logged/toasted.

## 1.75 — Assets sync fix
- 1.72–1.74 APKs shipped the stale 1.71 assets/index.html copy
  (web/ was updated, assets/ was not). Assets copy synced,
  workflow now copies web/index.html into assets before every
  build, test asserts they match. Update straight to 1.75.

## 1.76 — Queue trap fix, inline Control box, host settings
Cameron TV/tablet photos 31 Dec: queue side panel kept showing when
scrolling right and could not be closed — closed panels are now
visibility:hidden and their buttons are excluded from D-pad focus,
so the queue only opens from the Queue button and Back/close shuts
it. Controller Control box on home now has the buttons inside it
(transport, vocal/volume arrows + tap-% mute, lyrics sync offset,
character/line mode, A romanisation, script, key, QR, queue,
settings, Type on TV); the box itself is not a button and the old
Control modal is gone. Percentage boxes are clickable everywhere
(player bar, queue tab, settings panel). Player controls are
compact one-line, centre transport lifted clear of lyrics; Up
closes controls, Up again reopens. Home/menu labels stay one line
at any size (nowrap + width-scaled type). YouTube pause/end
recommendation cards are covered (rel=0 already set; YouTube
forces cards on pause, so the frame is covered while paused/ended,
lyrics stay above). Settings in controller are host settings:
separation method/auto/cancel, watched folder (picker opens on
TV), Player/QR, YouTube API key (sent to host, never echoed),
Open search, Check for updates and Versions install all act on
the host. Search keyboard Characters mode removed (Initials/
QWERTY only, stored Characters falls back to Initials) and an
icon-only hide-keyboard button added.
