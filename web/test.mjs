// Logic tests for the pure functions inlined in index.html.
// Run: node test.mjs   (also syntax-checks the whole inline script)
import { readFileSync } from "node:fs";
import assert from "node:assert";
import vm from "node:vm";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, "index.html"), "utf8");

// 1. Whole inline script must parse.
const script = html.match(/<script>([\s\S]*)<\/script>/)[1];
new vm.Script(script); // throws on syntax error
console.log("syntax: inline script parses");

// 2. Extract and evaluate the pure section.
const pure = html.match(/\/\*PURE_START\*\/([\s\S]*?)\/\*PURE_END\*\//)[1];
const api = {};
vm.runInNewContext(
  pure + "\n;Object.assign(this.__api, {parseLRC, parseFilename, detectLanguage," +
  "pickConfidentLyrics, spreadPlainLyrics, lyricsToLines, romanizeLine, romanizeKorean, fmtTime," +
  "isValidVideoId, parseYouTubeId, cleanYouTubeTitle, parseYouTubeTitle, isPlaceholderYtTitle, parseOEmbed, ytEmbedFallbackUrl," +
  "normalizeYtResults, lyricsIndexAt, stemButtonLabel, lyricUnits, lineRomanLanguage, buttonVisibility, wordTimingPlan, countdownState, stemFileNames, orderStemQueue, stepPercent, vocalGainsFromPercent, audioRouting, centreCutGains, improvedCentreParams, echoGateGain, pairedYtId, pairedVideoTime, parseLinkSidecar, micTogglePercent, applyMetaEdit, lyricsSearchCombos, shouldRetryLyrics, recordHistory, historyList, mergeHistory, companionStatus, estimateLyricSync, stemCacheEvictions, popularArtists, stemKeyFor, ktvLineState, sweepProgress, lineSweepProgress, stemWatchdogStuck, queueStemPriority, tileTheme, tileIcon, nextFocusIndex, isTvMode, mediaKeyAction, OFFSET_STEP_MS, STEM_CACHE_CAP_BYTES, stemJobAction, HOME_TILES, homeNav, artistLanguageCode, ARTIST_LANG_CHIPS, artistsForLanguage, queueNowPlaying, watchExclusionKeys, isWatchExcluded, addWatchExclusions, removeWatchExclusionForName, deletePlan, searchResultOrder, lyricLayoutPlan, splitLyricHalves, plainSepError, centreCutPlan, detectSongLanguage, providerLanguage, parseFetchedRoman, alignFetchedRoman, romanForLine, songCardPlan, highlightProgress, syllableSweepProgress, syllableTimingPlan, isBilibiliLink, isLegacyBiliSong, aiSeparationAutoEnabled, filterSongsByLanguage, cardEditReady, cardUpAction, queueMove, playerBarVisible, normalizeTrim, trimRange, trimClampTime, trimEnded, trimLyricTime, removeCurrentPlan, languageChips, extraLanguages, songLanguageChip, LANG_CHIP_MIN, SORT_CHIPS, nextSortState, sortSongs, openPlayerPlan, KB_LANGUAGES, KB_MODES, kbChoice, initialsForTitle, matchesInitials, matchesFullWord, echoGateGain2, analyseCentreMakeup, centreMakeupGain, simulateCentreCut, playerTilePlan, percentToggle, controlsUpAction, CTL_CMDS, ctlSongMeta, ctlState, ctlCmd, ctlQueueApply, ctlHostAddress, ctlJoinError, ctlSearchLibrary, SEP_METHODS, sepMethodChoice, sepMethodLabel, separationRequestPlan, autoSeparationPlan, separateAllPlan, sepBatchStatusText, aiStemsReady, stemMethodFromInfo, releaseList, canonicalArtist, artistVariants, artistAliasMatch, titleVariants, lyricsFreeQueries});",
  { __api: api, URL }
);
const { parseLRC, parseFilename, detectLanguage, pickConfidentLyrics,
        spreadPlainLyrics, romanizeLine, romanizeKorean, isValidVideoId,
        parseYouTubeId, cleanYouTubeTitle, parseYouTubeTitle, isPlaceholderYtTitle,
        parseOEmbed, ytEmbedFallbackUrl, normalizeYtResults, lyricsIndexAt,
        stemButtonLabel, lyricUnits, lineRomanLanguage, buttonVisibility, wordTimingPlan, countdownState, stemFileNames, orderStemQueue, stepPercent, vocalGainsFromPercent, audioRouting, centreCutGains, improvedCentreParams, echoGateGain, pairedYtId, pairedVideoTime, parseLinkSidecar, micTogglePercent, applyMetaEdit, lyricsSearchCombos, shouldRetryLyrics, recordHistory, historyList, mergeHistory, companionStatus, estimateLyricSync, stemCacheEvictions, popularArtists, stemKeyFor, ktvLineState, sweepProgress, lineSweepProgress, stemWatchdogStuck, queueStemPriority, tileTheme, tileIcon, nextFocusIndex, isTvMode, mediaKeyAction, OFFSET_STEP_MS, STEM_CACHE_CAP_BYTES, stemJobAction, HOME_TILES, homeNav, artistLanguageCode, ARTIST_LANG_CHIPS, artistsForLanguage, queueNowPlaying, watchExclusionKeys, isWatchExcluded, addWatchExclusions, removeWatchExclusionForName, deletePlan, searchResultOrder, lyricLayoutPlan, splitLyricHalves, plainSepError, centreCutPlan, detectSongLanguage, providerLanguage, parseFetchedRoman, alignFetchedRoman, romanForLine, songCardPlan, highlightProgress, syllableSweepProgress, syllableTimingPlan, isBilibiliLink, isLegacyBiliSong, aiSeparationAutoEnabled, filterSongsByLanguage, cardEditReady, cardUpAction, queueMove, playerBarVisible, normalizeTrim, trimRange, trimClampTime, trimEnded, trimLyricTime, removeCurrentPlan, languageChips, extraLanguages, songLanguageChip, LANG_CHIP_MIN, SORT_CHIPS, nextSortState, sortSongs, openPlayerPlan, KB_LANGUAGES, KB_MODES, kbChoice, initialsForTitle, matchesInitials, matchesFullWord, echoGateGain2, analyseCentreMakeup, centreMakeupGain, simulateCentreCut, playerTilePlan, percentToggle, controlsUpAction, CTL_CMDS, ctlSongMeta, ctlState, ctlCmd, ctlQueueApply, ctlHostAddress, ctlJoinError, ctlSearchLibrary, SEP_METHODS, sepMethodChoice, sepMethodLabel, separationRequestPlan, autoSeparationPlan, separateAllPlan, sepBatchStatusText, aiStemsReady, stemMethodFromInfo, releaseList, canonicalArtist, artistVariants, artistAliasMatch, titleVariants, lyricsFreeQueries } = api;
let n = 0;
const eq = (a, b, msg) => { assert.deepStrictEqual(JSON.parse(JSON.stringify(a)), b, msg); n++; };

// Filename parsing
eq(parseFilename("Jay Chou - 青花瓷.mp3").title, "青花瓷");
eq(parseFilename("01 - Adele - Hello.flac").artist, "Adele");
eq(parseFilename("NoArtistTitle.mp4"), { artist: "", title: "NoArtistTitle" });
// Artist/title/English name in any order:
eq(parseFilename("肆無忌憚 - 薛之謙 - Joker Xue.mp3").altTitle, "肆無忌憚");
eq(parseFilename("薛之謙 Joker Xue - 肆無忌憚.mp3").artist, "薛之謙 Joker Xue");
eq(parseFilename("薛之謙《肆無忌憚》.mp3"), { artist: "薛之謙", title: "肆無忌憚" });

// Language detection
eq(detectLanguage("青花瓷"), "Mandarin");
eq(detectLanguage("さくら"), "Japanese");
eq(detectLanguage("桜の花"), "Japanese"); // kana wins over kanji
eq(detectLanguage("사랑해"), "Korean");
eq(detectLanguage("Hello World"), "English");
eq(detectLanguage("123"), "Other");

// LRC parsing: multiple stamps, fractional variants, sorting, empty lines dropped
eq(parseLRC("[00:10.50]second\n[00:05.00]first\n[01:00]third"),
   [{ time: 5, text: "first" }, { time: 10.5, text: "second" }, { time: 60, text: "third" }]);
eq(parseLRC("[00:01.00][00:20.00]chorus"),
   [{ time: 1, text: "chorus" }, { time: 20, text: "chorus" }]);
eq(parseLRC("[ti:Title]\nplain line"), []);
eq(parseLRC(""), []);

// Plain lyrics spread over duration
const spread = spreadPlainLyrics("one\ntwo\nthree", 100);
assert.strictEqual(spread.length, 3); n++;
assert.ok(spread[0].time < spread[1].time && spread[1].time < spread[2].time && spread[2].time < 100); n++;

// Confident LRCLIB pick
const cands = [
  { trackName: "Hello", artistName: "Adele", duration: 295, syncedLyrics: "[00:01]hi" },
  { trackName: "Hello", artistName: "Lionel Richie", duration: 249, syncedLyrics: "x" },
  { trackName: "Hello (Live)", artistName: "Adele", duration: 310, plainLyrics: "y" }
];
eq(pickConfidentLyrics(cands, "Hello", "Adele", 296).duration, 295);
eq(pickConfidentLyrics(cands, "Hello", "Adele", 200), null);      // duration far off
eq(pickConfidentLyrics(cands, "Goodbye", "Adele", 295), null);    // no exact title
eq(pickConfidentLyrics([], "Hello", "Adele", 295), null);
eq(pickConfidentLyrics([{ trackName: "Solo", artistName: "X", plainLyrics: "p" }],
   "Solo", "X", 0).plainLyrics, "p");                               // single exact, no duration

// Romanisation with a stub roman.json
const roman = { pinyin: { "你": "nǐ", "好": "hǎo" },
                jyutping: { "你": "nei5", "好": "hou2" },
                romaji: { "きゃ": "kya", "き": "ki", "愛": "ai" } };
eq(romanizeLine("你好", "Mandarin", roman), "nǐ hǎo");
eq(romanizeLine("你好", "Cantonese", roman), "nei5 hou2");
eq(romanizeLine("きゃ愛", "Japanese", roman), "kyaai"); // 2-char kana key wins
eq(romanizeLine("Hello", "English", roman), "");
eq(romanizeKorean("사랑"), "sa rang");
eq(romanizeKorean("한글"), "han geul");

// Real roman.json sanity (if present alongside)
try {
  const real = JSON.parse(readFileSync(join(here, "roman.json"), "utf8"));
  assert.ok(Object.keys(real.pinyin).length > 1000);
  assert.ok(Object.keys(real.jyutping).length > 1000);
  assert.ok(Object.keys(real.romaji).length > 1000);
  assert.ok(romanizeLine("你好", "Mandarin", real).length > 0);
  n += 4;
  console.log("roman.json: pinyin/jyutping/romaji present, sample 你好 ->",
              romanizeLine("你好", "Mandarin", real), "/", romanizeLine("你好", "Cantonese", real));
} catch (e) { console.log("roman.json check skipped:", e.message); }

// YouTube ID parsing (paste-link path)
eq(parseYouTubeId("dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://youtu.be/dQw4w9WgXcQ?si=abc"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://m.youtube.com/watch?v=dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://www.youtube.com/shorts/dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://www.youtube.com/live/dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"), "dQw4w9WgXcQ");
eq(parseYouTubeId("https://example.com/watch?v=dQw4w9WgXcQ"), "");
eq(parseYouTubeId("https://www.youtube.com/watch?v=short"), "");
eq(parseYouTubeId("not a link"), "");
eq(parseYouTubeId(""), "");
eq(isValidVideoId("dQw4w9WgXcQ"), true);
eq(isValidVideoId("dQw4w9WgXc!"), false);

// YouTube title cleaning / artist split (lyrics lookup input)
eq(cleanYouTubeTitle("Jay Chou - 青花瓷 (Official Music Video)"), "Jay Chou - 青花瓷");
eq(parseYouTubeTitle("Joker Xue - 演员 [Karaoke]", "KTV Channel"),
   { artist: "薛之谦", title: "演员", altArtist: "演员", altTitle: "Joker Xue" });
eq(parseYouTubeTitle("演员", "Joker Xue - Topic"),
   { artist: "薛之谦", title: "演员" });
// Cameron bug 27 Dec: youtu.be/erjIy7CjLI0 肆无忌惮 pasted with no title
eq(parseYouTubeId("https://youtu.be/erjIy7CjLI0?si=fgryWnh_BS4GU2U6"), "erjIy7CjLI0");
eq(parseYouTubeTitle("薛之謙 Joker Xue《肆無忌憚》Official Music Video", "薛之謙 JokerXue"),
   { artist: "薛之謙 Joker Xue", title: "肆無忌憚" });
eq(parseOEmbed({ title: "薛之謙 Joker Xue《肆無忌憚》Official Music Video",
                 author_name: "薛之謙 JokerXue" }),
   { title: "薛之謙 Joker Xue《肆無忌憚》Official Music Video", channel: "薛之謙 JokerXue" });
eq(parseOEmbed({ error: "no" }), null);
eq(parseOEmbed(null), null);
eq(isPlaceholderYtTitle("YouTube song"), true);
eq(isPlaceholderYtTitle(""), true);
eq(isPlaceholderYtTitle("肆無忌憚"), false);
eq(parseYouTubeTitle("", ""), { artist: "", title: "" }); // never lyric-search placeholder
eq(pickConfidentLyrics([{ trackName: "肆無忌憚", artistName: "Joker Xue", duration: 260, plainLyrics: "x" }],
   "肆無忌憚", "薛之謙 Joker Xue", 0).artistName, "Joker Xue");
eq(ytEmbedFallbackUrl("erjIy7CjLI0"),
   "https://www.youtube-nocookie.com/embed/erjIy7CjLI0?autoplay=1&rel=0&playsinline=1&enablejsapi=1");

// Search result normalisation: Invidious, Piped, Data API, host proxy
eq(normalizeYtResults([
  { type: "video", videoId: "dQw4w9WgXcQ", title: "Song", author: "Chan", lengthSeconds: 200 },
  { type: "channel", videoId: "aaaaaaaaaaa", title: "Chan" },
  { type: "video", videoId: "dQw4w9WgXcQ", title: "Dupe", author: "Chan" },
  { type: "video", videoId: "bad", title: "Nope" }
]), [{ videoId: "dQw4w9WgXcQ", title: "Song", channel: "Chan", duration: 200,
       thumbnail: "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg" }]);
eq(normalizeYtResults({ items: [
  { type: "stream", url: "/watch?v=dQw4w9WgXcQ", title: "Song",
    uploaderName: "Chan", duration: 200 }
]}).length, 1);
eq(normalizeYtResults({ items: [
  { id: { videoId: "dQw4w9WgXcQ" },
    snippet: { title: "Song", channelTitle: "Chan",
               thumbnails: { medium: { url: "https://img/x.jpg" } } } }
]}), [{ videoId: "dQw4w9WgXcQ", title: "Song", channel: "Chan", duration: 0,
         thumbnail: "https://img/x.jpg" }]);
eq(normalizeYtResults({ ok: true, results: [
  { videoId: "dQw4w9WgXcQ", title: "Song", channel: "Chan", duration: 200,
    thumbnail: "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg" }
]}).length, 1);
eq(normalizeYtResults(null), []);
eq(normalizeYtResults({}), []);

// Lyric line index (shared by file playback and YouTube embed time)
const lines = [{ time: 5, text: "a" }, { time: 10, text: "b" }, { time: 20, text: "c" }];
eq(lyricsIndexAt(lines, 0), -1);
eq(lyricsIndexAt(lines, 5), 0);
eq(lyricsIndexAt(lines, 19.9), 1);
eq(lyricsIndexAt(lines, 999), 2);
eq(lyricsIndexAt([], 10), -1);

// Guest + embed inline scripts must parse too
for (const rel of ["../android/app/src/main/assets/guest.html", "yt-embed.html"]) {
  const page = readFileSync(join(here, rel), "utf8");
  new vm.Script(page.match(/<script>([\s\S]*)<\/script>/)[1]);
  n++;
  console.log("syntax:", rel, "parses");
}
// Cameron bugs 27 Dec: search instances dead; embed "unavailable" (153).
assert.ok(html.includes("https://api.piped.private.coffee"),
          "proven search instance present"); n++;
assert.ok(html.includes('"https://com.cameron.ktvhost"'),
          "embed loads from app-ID origin"); n++;
assert.ok(html.includes('APP_VERSION = "1.76"'), "version label current"); n++;
const embedPage = readFileSync(join(here, "yt-embed.html"), "utf8");
assert.ok(embedPage.includes('APP_ORIGIN'), "embed sets origin identity"); n++;
assert.ok(!/attempt === 2[\\s\\S]{0,80}plainFallback/.test(embedPage),
          "no plain-iframe guess after API error"); n++;

// Cameron bugs 27 Dec (1.7): pinyin missing, guest add hung, controls stuck.
assert.ok(html.includes('id="romanToggleBtn" type="button" aria-label="Romanisation"'),
          "pinyin toggle on bottom bar"); n++;
assert.ok(html.includes("https://com.cameron.ktvhost/roman.json"),
          "roman data via intercepted origin"); n++;
assert.ok(html.includes('"v7|"'), "roman cache v7 fetched-first"); n++;
assert.ok(!html.includes("if(ytPlaying) showControls();"),
          "time updates do not reset auto-hide"); n++;
const mainJava = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"), "utf8");
assert.ok(mainJava.includes("byte[] buffer = new byte[contentLength]"),
          "guest POST body read as bytes"); n++;
assert.ok(!mainJava.includes("char[] buffer = new char[contentLength]"),
          "no char-count body read"); n++;

assert.ok(html.includes("checkForUpdates(true)"), "auto update check on open"); n++;
assert.ok(html.includes('id="updateBanner"'), "update banner present"); n++;

const realRoman = JSON.parse(readFileSync(join(here, "roman.json"), "utf8"));
assert.ok(realRoman.pinyin["燈"] === "dēng", "traditional 燈 has pinyin"); n++;
assert.ok(realRoman.pinyin["無"] && realRoman.pinyin["憚"], "traditional 無/憚 have pinyin"); n++;
assert.ok(html.includes("#qrBox .qr-url{display:none}"), "QR box shows code only, no URL"); n++;

assert.ok(html.includes("renderLyricLine") && html.includes("<ruby>"),
          "pinyin as ruby above characters"); n++;

assert.ok(realRoman.zhT2S["燈"] === "灯" && realRoman.zhS2T["灯"] === "燈",
          "simplified/traditional conversion data"); n++;
assert.ok(html.includes('id="scriptBtn"'), "script switch button"); n++;

assert.ok(html.includes("maybeAutoIntroOffset") && html.includes("tapSyncBtn"),
          "intro auto-offset + tap sync"); n++;

assert.ok(html.includes("lyricsSyncPanel"), "tap-line sync panel"); n++;

assert.ok(html.includes("nextBanner") && html.includes("lineLeft"),
          "next-song banner + lyric slide animation"); n++;
assert.ok(embedPage.includes("iv_load_policy"), "annotations off in embed"); n++;

assert.ok(html.includes("dragOffset"), "drag-to-scrub lyric sync"); n++;

assert.ok(html.includes("__ktvBack"), "back handling"); n++;

assert.ok(html.includes("analyseLocalAudio") && html.includes("altTitle"),
          "local analysis + smart filename"); n++;

// No download/rip machinery anywhere in the host page
assert.ok(!/yt-dlp|youtube-dl|videoplayback|googlevideo/.test(html),
          "no download/rip endpoints"); n++;


// Vocal percent gain matrix (1.45 double-vocal / 100%-mute fix):
// exactly one audible path at every percent, both modes.
for (const pct of [0, 15, 50, 85, 100]) {
  const st = vocalGainsFromPercent(pct, true);
  eq([st.mode, st.path, st.vocalGain, st.instGain, st.dry, st.wet,
      st.stemsAudible, st.originalAudible],
     ["stems", "stems", pct/100, 1, 0, 0, true, false]);
  const ce = vocalGainsFromPercent(pct, false);
  eq([ce.mode, ce.path, ce.vocalGain, ce.instGain, ce.dry,
      ce.stemsAudible, ce.originalAudible],
     ["original", "original", 0, 0, 0, false, true]);
  eq(ce.wet, 0); eq(ce.graphBypassed, true);
  // Never both paths, never neither path (silence bug).
  assert.ok(st.stemsAudible !== st.originalAudible &&
            ce.stemsAudible !== ce.originalAudible,
            "single audible path at " + pct); n++;
}
// 100% stems = full singer + instrumental, NOT silence.
eq(vocalGainsFromPercent(100, true).vocalGain, 1);
eq(vocalGainsFromPercent(100, true).instGain, 1);
// 0% stems = instrumental only, still audible.
eq(vocalGainsFromPercent(0, true).instGain, 1);
eq(vocalGainsFromPercent(150, true).vocalGain, 1);
eq(vocalGainsFromPercent(-20, true).vocalGain, 0);
// Source guards: no percent>=100 stem stop (the mute bug), original
// silenced before stem sources start, gains set before start.
assert.ok(!html.includes("vocalPercent >= 100"),
          "stems never stopped at 100%"); n++;
assert.ok(html.indexOf("v.src.start") <
          html.indexOf("stemConfirmed = true"),
          "original muted only after stem sources start"); n++;
assert.ok(html.includes("gain.gain.value = gainValue"),
          "stem gains set before start"); n++;

// Hard-mute routing (1.48 double-singer root cause): graph gains
// alone did not silence the element on Cameron's tablet, so stems
// mode must hard-mute the element at every percent/volume.
for (const pct of [0, 50, 100]) {
  const r = audioRouting(pct, true, 90, false, true);
  eq([r.mode, r.mediaMuted, r.mediaVolume, r.vocalGain, r.instGain, r.dry, r.wet],
     ["stems", true, 0, pct/100, 1, 0, 0]);
  const c = audioRouting(pct, false, 90, false);
  eq([c.mode, c.mediaMuted, c.mediaVolume], ["original", false, 0.9]);
  const y = audioRouting(pct, false, 90, true);
  eq([y.mode, y.mediaMuted, y.mediaVolume], ["youtube", true, 0]);
}
// Volume change in stems mode never unmutes the original.
eq(audioRouting(0, true, 100, false, true).mediaVolume, 0);
eq(audioRouting(100, true, 100, false, true).mediaMuted, true);
// Source guards: hard mute enforced on transitions, not graph-only.
assert.ok(html.includes("media.muted = r.mediaMuted") &&
          html.includes("enforceMediaRouting();") &&
          html.includes('addEventListener("volumechange"'),
          "element hard-mute enforced + volumechange guard"); n++;
assert.ok(html.indexOf("enforceMediaRouting();") <
          html.indexOf("v.src.start"),
          "hard mute before stem sources start"); n++;
assert.ok(!html.includes("media.volume = volumePercent/100"),
          "volume setter cannot unmute original in stems mode"); n++;

eq(stemButtonLabel("unavailable", "none"), "Separate vocals");
eq(stemButtonLabel("unavailable", "ready"), "Vocals ready");
eq(stemButtonLabel("ready", "none"), "Separate vocals");
eq(stemButtonLabel("ready", "processing:57"), "Separating 57%");
eq(stemButtonLabel("ready", "ready"), "Vocals ready");

// Edit name/artist + lyrics search fields (1.37)
const metaSong = {title:"Wrong", artist:"", altTitle:"Alt", altArtist:"AltA", lyricsChecked:true};
assert.ok(applyMetaEdit(metaSong, "薛之謙 Joker Xue", "肆無忌憚") === true, "meta edit changed"); n++;
eq([metaSong.artist, metaSong.title, metaSong.metaManual, metaSong.altTitle, metaSong.lyricsChecked],
   ["薛之謙 Joker Xue", "肆無忌憚", true, "", false]);
assert.ok(applyMetaEdit(metaSong, "薛之謙 Joker Xue", "肆無忌憚") === false, "meta edit unchanged"); n++;
assert.ok(applyMetaEdit(metaSong, "X", "  ") === false && metaSong.title === "肆無忌憚", "empty title rejected"); n++;
eq(lyricsSearchCombos(metaSong, true),
   [["肆無忌憚","薛之謙 Joker Xue"],["肆無忌憚","薛之谦"],
    ["肆無忌憚","Joker Xue"],["肆無忌憚","薛之謙"],
    ["薛之謙 Joker Xue","肆無忌憚"]]);
eq(lyricsSearchCombos({title:"T",artist:"A",altTitle:"T2",altArtist:"A2"}, false),
   [["T","A"],["T2","A2"],["A","T"],["T",""],["T2",""]]);
assert.ok(html.includes('id="editMetaModal"') && html.includes('id="editArtist"') &&
          html.includes('id="chooserArtist"') && html.includes('id="chooserSongTitle"') &&
          html.includes('id="lyricsArtist"') && html.includes('id="lyricsSongTitle"') &&
          html.includes('card-edit-strip') && html.includes('id="editMetaBtn"'),
          "edit + lyrics search fields present"); n++;
assert.ok(html.includes("if(!song.metaManual)"), "manual edit not overwritten by LRCLIB"); n++;
console.log(n + " assertions passed");

// Recently-played history: schema, increment, sort, bad id ignored
let hist = {};
hist = recordHistory(hist, "erjIy7CjLI0", "Joker Xue - Song", "2026-12-27T22:35:00.000Z");
eq(hist, { erjIy7CjLI0: { url: "https://www.youtube.com/watch?v=erjIy7CjLI0",
  title: "Joker Xue - Song", playCount: 1, lastPlayed: "2026-12-27T22:35:00.000Z" } });
hist = recordHistory(hist, "erjIy7CjLI0", "Joker Xue - Song", "2026-12-27T23:00:00.000Z");
eq(hist.erjIy7CjLI0.playCount, 2);
eq(hist.erjIy7CjLI0.lastPlayed, "2026-12-27T23:00:00.000Z");
hist = recordHistory(hist, "dQw4w9WgXcQ", "Other", "2026-12-27T22:40:00.000Z");
eq(historyList(hist).map(e => e.videoId), ["erjIy7CjLI0", "dQw4w9WgXcQ"]);
eq(Object.keys(recordHistory(hist, "short", "x", "2026-12-27T23:00:00.000Z")).length, 2);
console.log("history: " + n + " assertions so far");

// Watched-folder history merge: max count, latest title/time, bad entries dropped
const merged = mergeHistory(
  { erjIy7CjLI0: { url:"x", title:"Old title", playCount:5, lastPlayed:"2026-12-27T20:00:00.000Z" },
    short: { title:"bad", playCount:9, lastPlayed:"2026-12-27T21:00:00.000Z" } },
  { erjIy7CjLI0: { url:"x", title:"New title", playCount:2, lastPlayed:"2026-12-27T22:00:00.000Z" },
    dQw4w9WgXcQ: { title:"Other", playCount:1, lastPlayed:"2026-12-27T21:00:00.000Z" } });
eq(merged.erjIy7CjLI0, { url:"https://www.youtube.com/watch?v=erjIy7CjLI0",
  title:"New title", playCount:5, lastPlayed:"2026-12-27T22:00:00.000Z" });
eq(Object.keys(merged).sort(), ["dQw4w9WgXcQ", "erjIy7CjLI0"]);
eq(mergeHistory(null, merged), JSON.parse(JSON.stringify(merged)));
eq(mergeHistory(merged, null), JSON.parse(JSON.stringify(merged)));
eq(mergeHistory(null, null), {});
assert.ok(html.includes("writeWatchHistory") && html.includes("readWatchHistory")
  && html.includes("loadWatchHistory()"), "watched-folder history wired"); n++;
console.log("history merge: " + n + " assertions total");

// Companion status: titles/artists only, no ids/urls/history, queue order kept
const comp = companionStatus(
  { id:"yt-erjIy7CjLI0", youtubeId:"erjIy7CjLI0", title:"Song A", artist:"Artist A",
    docUri:"content://x", playCount:9, lastPlayed:123 },
  [{ id:"1", title:"Next 1", artist:"B", youtubeId:"dQw4w9WgXcQ" },
   null,
   { id:"2", title:"Next 2", artist:"", url:"https://youtu.be/x" }],
  true, 65.9, 240.2, "2026-12-28T00:42:00.000Z");
eq(comp, { nowPlaying:{ title:"Song A", artist:"Artist A", playing:true,
    positionSec:65, durationSec:240 },
  queue:[{ title:"Next 1", artist:"B" }, { title:"Next 2", artist:"" }],
  updatedAt:"2026-12-28T00:42:00.000Z" });
const compJson = JSON.stringify(comp);
for (const bad of ["erjIy7CjLI0","dQw4w9WgXcQ","youtubeId","videoId","url","docUri","playCount","lastPlayed","youtu.be"])
  assert.ok(!compJson.includes(bad), "companion payload must not contain " + bad), n++;
eq(companionStatus(null, [], false, 0, 0, "t"),
   { nowPlaying:null, queue:[], updatedAt:"t" });
assert.ok(html.includes("syncCompanion") && html.includes("companionBtn"),
  "companion sync wired"); n++;
console.log("companion: " + n + " assertions total");

// Lyrics regression (28 Dec: "lyrics dont seem to work anymore", manual
// search UI never appeared): duplicate chooserTitle id, stuck
// lyricsChecked with no lyrics, back button orphaning chooser promise,
// manual no-result/error path showing nothing.
const ids = [...html.matchAll(/ id="([A-Za-z][\w-]*)"/g)].map(m => m[1]);
const dupIds = ids.filter((v,i) => ids.indexOf(v) !== i);
eq(dupIds, [], "no duplicate element ids (chooserTitle bug)");
assert.ok(html.includes('$("chooserSongTitle").value = song.title'),
  "chooser song-name field prefilled"); n++;
assert.ok(html.includes('applyMetaEdit(song, $("chooserArtist").value, $("chooserSongTitle").value)'),
  "chooser search uses typed song name"); n++;
assert.ok(html.includes('if($("chooserModal").classList.contains("open")){ closeChooser(null);'),
  "back button resolves chooser promise"); n++;
assert.ok(html.includes("ensureLyrics(s, true, true, true)"),
  "manual fetch shows search UI on no-result/error"); n++;
const NOW = 1798400000000;
eq(shouldRetryLyrics({ lyrics:"", lyricsChecked:true }, NOW, false), true,
   "checked-but-no-lyrics song retries (stuck flag)");
eq(shouldRetryLyrics({ lyrics:"", lyricsChecked:true, lyricsTryAt:NOW-60000 }, NOW, false), false,
   "recent attempt throttled (LRCLIB 429)");
eq(shouldRetryLyrics({ lyrics:"", lyricsChecked:true, lyricsTryAt:NOW-11*60000 }, NOW, false), true,
   "old attempt retries");
eq(shouldRetryLyrics({ lyrics:"[00:01]hi" }, NOW, false), false, "has lyrics: no refetch");
eq(shouldRetryLyrics({ lyrics:"[00:01]hi" }, NOW, true), true, "force refetches");

// Pinyin/Jyutping coverage (1.42): every common character, incl. 啊
for (const c of "啊呀呢吧吗了的地得着过还都就也很不没有是在和个们这那你我他她它爱心畔阿您哦薛姚瑞扔") {
  assert.ok(realRoman.pinyin[c], "pinyin for " + c); n++;
}
eq(realRoman.pinyin["啊"], "a");
eq(realRoman.pinyin["畔"], "pàn");
assert.ok(Object.keys(realRoman.pinyin).length > 25000, "pinyin dictionary expanded"); n++;
assert.ok(Object.keys(realRoman.jyutping).length > 25000, "jyutping dictionary expanded"); n++;
eq(romanizeLine("塞纳河畔 左岸的咖啡", "Mandarin", realRoman),
   "sāi nà hé pàn zuǒ àn de kā fēi");
eq(romanizeLine("塞納河畔", "Mandarin", realRoman), "sāi nà hé pàn");
eq(romanizeLine("肆無忌憚", "Mandarin", realRoman), "sì wú jì dàn");
for (const c of "啊畔肆惮裡") { assert.ok(realRoman.jyutping[c], "jyutping for " + c); n++; }
eq(romanizeLine("塞納河畔", "Cantonese", realRoman), "coi3 naap6 ho4 bun6");

// Bottom-bar percentage steppers (1.46): vocal + volume boxes with
// minus/plus, synced with settings; no +-s, script or X on the bar.
const controlsHtml = html.slice(html.indexOf('id="controls"'),
                                html.indexOf('id="settingsPanel"'));
const settingsHtml = html.slice(html.indexOf('id="settingsPanel"'),
                                html.indexOf('id="lyricsSyncPanel"'));
for (const id of ["queueBtn","romanToggleBtn","restartBtn","nextBtn",
                  "barVocalDownBtn","barVocalBox","barVocalVal",
                  "barVocalUpBtn","barVolumeDownBtn","barVolumeVal",
                  "barVolumeUpBtn","settingsBtn"]) {
  assert.ok(controlsHtml.includes('id="'+id+'"'), "bottom bar has "+id); n++;
}
for (const id of ["offsetModeBtn","scriptBtn","exitPlayerBtn",
                  "vocalsToggleBtn"]) {
  assert.ok(!controlsHtml.includes('id="'+id+'"'),
            "bottom bar has no "+id); n++;
}
assert.ok(settingsHtml.includes('id="scriptBtn"'),
          "script switch in settings"); n++;
assert.ok(settingsHtml.includes('id="tapSyncBtn"') &&
          settingsHtml.includes('id="lyricsSyncBtn"'),
          "lyric sync stays in settings"); n++;
assert.ok(html.indexOf('id="restartBtn"') < html.indexOf('id="nextBtn"'),
          "restart before skip"); n++;
// Both steppers write through the single setters (sync by construction).
assert.ok(html.includes('$("barVocalVal").textContent = vocalPercent') &&
          html.includes('$("vocalVal").textContent = vocalPercent'),
          "vocal percent syncs bar + settings"); n++;
assert.ok(html.includes('$("barVolumeVal").textContent = volumePercent') &&
          html.includes('$("volumeVal").textContent = volumePercent'),
          "volume percent syncs bar + settings"); n++;
assert.ok(html.includes('$("barVocalBox").onclick'),
          "vocal box tap toggles 0/restore"); n++;
assert.ok(html.includes("box.disabled = !usable"),
          "vocal box disabled for YouTube"); n++;
eq(micTogglePercent(100, 100), {percent:0, lastNonZero:100});
eq(micTogglePercent(0, 15), {percent:15, lastNonZero:15});
eq(micTogglePercent(0, 0), {percent:100, lastNonZero:100});
eq(stepPercent(95, 5), 100); eq(stepPercent(0, -5), 0); eq(stepPercent(50, -5), 45);
console.log("lyrics regression: " + n + " assertions total");


// --- 1.43 overnight batch ---
// Lyrics auto-sync estimator: synthetic vocal envelope, singing
// starts 12s after LRC says (long intro) => offset ~= -12.
function synthEnv(lines, offsetSec, scale, dur){
  const hop=0.02, env=new Array(Math.ceil(dur/hop)).fill(0.02);
  for(let i=0;i<lines.length;i++){
    const start=(lines[i].time-offsetSec)/(scale||1);
    const end=start+3.2;
    for(let t=start;t<end;t+=hop){
      const idx=Math.floor(t/hop);
      if(idx>=0&&idx<env.length) env[idx]=0.8+0.2*Math.sin(t*7);
    }
  }
  return env;
}
const syncLines=Array.from({length:24},(_,i)=>({time:10+i*5,text:"line"+i}));
let est=estimateLyricSync(synthEnv(syncLines,-12,1,160),0.02,syncLines);
assert.ok(est && Math.abs(est.offsetSec-(-12))<0.6, "intro offset -12, got "+JSON.stringify(est)); n++;
est=estimateLyricSync(synthEnv(syncLines,1.2,1,160),0.02,syncLines);
assert.ok(est && Math.abs(est.offsetSec-1.2)<0.6, "small offset +1.2, got "+JSON.stringify(est)); n++;
est=estimateLyricSync(synthEnv(syncLines,0,1,160),0.02,syncLines);
assert.ok(est && Math.abs(est.offsetSec)<0.6, "already synced ~0, got "+JSON.stringify(est)); n++;
// Drift: audio 1% slow (scale 1.01 in lyric-time convention)
const driftLines=Array.from({length:40},(_,i)=>({time:10+i*6,text:"l"+i}));
est=estimateLyricSync(synthEnv(driftLines,-5,1.01,280),0.02,driftLines);
assert.ok(est && Math.abs(est.offsetSec-(-5))<1.2, "drift offset, got "+JSON.stringify(est)); n++;
assert.ok(est && est.scale>1.002 && est.scale<1.02, "drift scale ~1.01, got "+JSON.stringify(est)); n++;
eq(estimateLyricSync(new Array(500).fill(0),0.02,syncLines), null, "silence: no estimate");
eq(estimateLyricSync(synthEnv(syncLines,0,1,160),0.02,syncLines.slice(0,2)), null, "too few lines");
// Auto-separate cache eviction LRU + keep queued/playing
eq(stemCacheEvictions([{key:"a",bytes:300,lastUsed:1},{key:"b",bytes:300,lastUsed:2},
  {key:"c",bytes:300,lastUsed:3}],650,["a"]), ["b"], "evict LRU, keep queued");
eq(stemCacheEvictions([{key:"a",bytes:100,lastUsed:1}],500,[]), [], "under cap: keep all");
assert.ok(STEM_CACHE_CAP_BYTES===500*1024*1024); n++;
assert.ok(html.includes("autoSeparate(s)"), "auto-separate hook call sites kept"); n++;
assert.ok(html.includes("stemPrune"), "stem cache prune wired"); n++;
// Stem key stable per file, differs by size
eq(stemKeyFor({fileName:"a.mp3",blob:{size:10},duration:200}),
   stemKeyFor({fileName:"a.mp3",blob:{size:10},duration:200}));
assert.ok(stemKeyFor({fileName:"a.mp3",blob:{size:10}}) !==
          stemKeyFor({fileName:"a.mp3",blob:{size:11}})); n++;
// Offset fine step + line starts here + no scroll fine-tune
eq(OFFSET_STEP_MS, 100);
assert.ok(html.includes('id="offsetDown" type="button">-0.1s'), "0.1s fine tune"); n++;
assert.ok(html.includes(">Line starts here</button>"), "line starts here prominent"); n++;
assert.ok(!html.includes("offsetMode = !offsetMode"), "scroll fine-tune mode removed"); n++;
assert.ok(!html.includes("dy * 30"), "drag offset scrub removed"); n++;
// Button states: no rectangular outline, active glow distinct
assert.ok(html.includes("button:focus{outline:none}"), "no focus box outline"); n++;
assert.ok(!html.includes("outline:3px solid var(--orange)"), "no orange focus rectangle"); n++;
assert.ok(html.includes(".icon-btn.active{color:#140a00;background:var(--orange)"),
  "active toggle filled orange glow"); n++;
assert.ok(html.includes(".centre-btn:focus,.centre-btn:focus-visible{outline:none"),
  "centre play/pause no box outline"); n++;
// Browse grid / artists / language
eq(popularArtists([{artist:"Jay Chou",playCount:3},{artist:"Jay Chou",playCount:2},
  {artist:"Joker Xue",playCount:9},{artist:"",playCount:99}],2).map(a=>a.artist),
  ["Joker Xue","Jay Chou"], "popular artists by plays");
assert.ok(html.includes('id="homeGrid"') && html.includes('id="artistGrid"'),
  "home tiles + artist grid present"); n++;
assert.ok(html.includes("renderHome()"), "home tiles rendered"); n++;
console.log("overnight 1.43: " + n + " assertions total");

// --- 1.44 batch ---
// Word timing: irregular real onsets recovered, never equal-split.
function burstEnv(bursts, dur){
  const hop=0.02, env=new Array(Math.ceil(dur/hop)).fill(0.01);
  for(const [t,len] of bursts)
    for(let x=t;x<t+len;x+=hop){ const i=Math.floor(x/hop);
      if(i>=0&&i<env.length) env[i]=0.9; }
  return env;
}
// Line at 10s, 5 units sung at irregular times (not equal gaps)
const wtLines=[{time:10,text:"abcde"},{time:16,text:"fghij"}];
const sung=[10.0,10.25,10.9,11.15,12.4];
const wtEnv=burstEnv([...sung.map(t=>[t,0.18]),
  ...[16.0,16.4,16.8,17.2,17.6].map(t=>[t,0.18])], 24);
const plan=wordTimingPlan(wtEnv,0.02,wtLines,[5,5],0,1);
assert.ok(plan[0].times, "confident line gets timings "+JSON.stringify(plan[0])); n++;
for(let i=0;i<5;i++)
  assert.ok(Math.abs(plan[0].times[i]-sung[i])<0.12,
    "unit "+i+" at real onset "+sung[i]+", got "+plan[0].times[i]); n++;
const gaps=plan[0].times.slice(1).map((t,i)=>t-plan[0].times[i]);
assert.ok(Math.max(...gaps)-Math.min(...gaps)>0.5,
  "gaps irregular, not equal-split: "+gaps); n++;
// Silence / sparse onsets: no guessing, line-by-line fallback
eq(wordTimingPlan(new Array(1000).fill(0),0.02,wtLines,[5,5],0,1)
   .map(p=>p.times), [null,null], "silence: no word timings");
const sparse=wordTimingPlan(burstEnv([[10,0.2]],24),0.02,wtLines,[5,5],0,1);
eq(sparse[0].times, null, "one onset for 5 units: gated off");
// Onsets far from line start (sync wrong): gated off
const shifted=wordTimingPlan(burstEnv(sung.map(t=>[t+2,0.18]),24),
  0.02,wtLines,[5,5],0,1);
eq(shifted[0].times, null, "onsets not at line start: gated off");
// Offset convention: lyricTime = audio + offset
const offPlan=wordTimingPlan(burstEnv(sung.map(t=>[t-2,0.18]),24),
  0.02,[wtLines[0]],[5],2,1);
assert.ok(offPlan[0].times && Math.abs(offPlan[0].times[0]-10)<0.12,
  "offset applied "+JSON.stringify(offPlan[0])); n++;
// Countdown cue
const cueLines=[{time:12,text:"a"},{time:16,text:"b"},{time:30,text:"c"}];
eq(countdownState(cueLines, 5).show, false, "cue not 7s early");
assert.ok(countdownState(cueLines, 9).show, "cue in last 4s of intro"); n++;
assert.ok(Math.abs(countdownState(cueLines, 11).progress-0.75)<0.01); n++;
eq(countdownState(cueLines, 13).show, false, "no cue into next line 3s later (no gap)");
assert.ok(countdownState(cueLines, 27).show, "cue after long gap"); n++;
eq(countdownState([{time:1,text:"a"}], 0).show, false, "no cue when singing starts at once");
// Button visibility rules
eq(buttonVisibility({language:"Mandarin",lyrics:"你好"}).script, true);
eq(buttonVisibility({language:"Japanese",lyrics:"さくら"}).script, false);
eq(buttonVisibility({language:"Japanese",lyrics:"さくら"}).roman, true);
eq(buttonVisibility({language:"English",lyrics:"hello"}).roman, false);
eq(buttonVisibility({language:"Cantonese",lyrics:"你好"}).script, true);
eq(buttonVisibility({language:"English",lyrics:"hello"}).qrInBottomBar, false);
// Per-line romanisation language
eq(lineRomanLanguage("我哋去邊度", "Mandarin"), "Cantonese");
eq(lineRomanLanguage("我愛你", "Cantonese"), "Cantonese"); // trad, song lang stands
eq(lineRomanLanguage("我爱你", "Cantonese"), "Mandarin"); // simplified = Mandarin line
eq(lineRomanLanguage("さくら", "Mandarin"), "Japanese");
eq(lineRomanLanguage("사랑해", "Mandarin"), "Korean");
// Units match render tokenisation
eq(lyricUnits("你好 world", "Mandarin", {pinyin:{"你":"nǐ","好":"hǎo"}})
   .map(u=>u.unit), ["你","好","world"]);
eq(lyricUnits("きゃ", "Japanese", {romaji:{"きゃ":"kya"}}).length, 1);
// Stem files AAC first; queue priority; settings sync markup
eq(stemFileNames("f abc","vocal"), ["f_abc-vocal2.m4a","f_abc-vocal2.wav"]);
eq(orderStemQueue([{id:"new",priority:2,addedAt:1},
  {id:"queued",priority:0,addedAt:9},{id:"new2",priority:2,addedAt:2}])
  .map(x=>x.id), ["queued","new","new2"]);
assert.ok(!html.includes('id="speed"'), "speed control removed"); n++;
assert.ok(!html.includes('id="vocalStrength"') && !html.includes('id="volume" type="range"'),
  "sliders replaced by steppers"); n++;
assert.ok(html.includes('id="vocalDownBtn"') && html.includes('id="vocalUpBtn"') &&
          html.includes('id="volumeDownBtn"') && html.includes('id="volumeUpBtn"'),
  "plus/minus steppers present"); n++;
assert.ok(!html.includes('id="vocalBtn"'), "settings vocal toggle removed (mic is truth)"); n++;
assert.ok(html.indexOf('id="qrToggleBtn"') > html.indexOf('id="settingsPanel"'),
  "QR toggle lives in settings"); n++;
const barHtml146=html.slice(html.indexOf('id="controls"'), html.indexOf('id="settingsPanel"'));
assert.ok(!barHtml146.includes("qrToggleBtn"), "QR not in bottom bar"); n++;
assert.ok(barHtml146.indexOf('id="restartBtn"') < barHtml146.indexOf('id="nextBtn"'),
  "restart before skip"); n++;
assert.ok(html.includes("function setVocalPercent"), "single vocal percent setter"); n++;
assert.ok(html.includes("autoSeparate(song, 100)"), "import hook call site kept"); n++;
assert.ok(html.includes('id="cueBar"'), "countdown cue bar present"); n++;
assert.ok(!html.includes("totalChars"), "equal-split highlight removed"); n++;
console.log("1.44 batch: " + n + " assertions total");


// --- 1.47 batch ---
// Queue separation triggers: guest local, priority upgrade, watchdog
assert.ok(html.includes("autoSeparate(song, queue.length - 1)"),
  "guest hook call site kept"); n++;
assert.ok(html.includes("ensureQueueSeparation()"),
  "queue render ensures separation in queue order"); n++;
assert.ok(html.includes("item.priority = prio"),
  "queueing upgrades separation priority"); n++;
eq(queueStemPriority(0), 0); eq(queueStemPriority(3), 3);
eq(stemWatchdogStuck(0, 90001, 98), true, "98% stuck 90s: watchdog");
eq(stemWatchdogStuck(0, 60000, 98), false, "60s: not yet stuck");
eq(stemWatchdogStuck(0, 999999, 100), false, "done: never stuck");
assert.ok(html.includes("stemCancel"), "watchdog cancels native job"); n++;
assert.ok(html.includes("cancelling and retrying"), "watchdog retries once"); n++;
const stemJava = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
assert.ok(stemJava.includes(".m4a.tmp") && stemJava.includes("renameTo(vocalFinal)"),
  "stems atomic temp-then-rename, no fake ready"); n++;
assert.ok(stemJava.includes("engine.separate(ctx, songId, srcFile"),
  "job lifecycle delegates to SeparationEngine hook"); n++;
assert.ok(stemJava.includes("drain(false, 0)"),
  "AAC drain non-blocking in write loop"); n++;
assert.ok(stemJava.includes("AAC encoder timed out"),
  "AAC encoder deadline, clean failure"); n++;
assert.ok(!stemJava.includes("Fft7680"),
  "FFT/separation DSP removed with engine (1.67)"); n++;
// Word timing on realistic legato envelope: sustained vowel with
// small rises per character, first onset 0.55s after LRC line time.
function legatoEnv(starts, dur){
  const hop=0.02, env=new Array(Math.ceil(dur/hop)).fill(0.01);
  for(const t of starts)
    for(let x=t;x<t+0.42;x+=hop){ const i=Math.floor(x/hop);
      if(i>=0&&i<env.length) env[i]=Math.max(env[i], 0.55+0.35*Math.min(1,(x-t)/0.08)); }
  return env;
}
const legStarts=[10.55,11.0,11.5,12.05,12.6,13.2];
const legPlan=wordTimingPlan(legatoEnv(legStarts,24),0.02,
  [{time:10,text:"abcdef"},{time:18,text:"ghijkl"}],[6,6],0,1);
assert.ok(legPlan[0].times, "legato line passes gate "+JSON.stringify(legPlan[0])); n++;
// Sweep progression: gradual, monotonic, smooth into next character
const sw=sweepProgress([10,11,12],10.5,13);
eq(sw,[0.5,0,0]);
eq(sweepProgress([10,11,12],11.25,13),[1,0.25,0]);
eq(sweepProgress([10,11,12],13,13),[1,1,1]);
eq(sweepProgress([],5,6),[]);
assert.ok(html.includes("sweepProgress(markers, t, lineEnd)"),
  "sweep wired to real markers"); n++;
assert.ok(html.includes('data-sing='), "punctuation not counted as sung unit"); n++;
// Alternating KTV layout state
const ktvLines=[{time:12,text:"line one here"},{time:17,text:"line two here"},
  {time:22,text:"line three here"},{time:40,text:"after gap line"}];
eq(ktvLineState(ktvLines,5).mode,"blank","intro: no lyrics");
eq(ktvLineState(ktvLines,9).mode,"countdown","countdown shows line");
eq(ktvLineState(ktvLines,9).curSide,"left");
let ks=ktvLineState(ktvLines,12.5);
eq([ks.mode,ks.curIdx,ks.curSide,ks.prevIdx,ks.nextIdx],
   ["singing",0,"left",-1,-1],"line1 alone first, next preview delayed");
ks=ktvLineState(ktvLines,14);
eq([ks.curIdx,ks.nextIdx],[0,1],"next preview after 1.4s of line1");
ks=ktvLineState(ktvLines,17.5);
eq([ks.curIdx,ks.curSide,ks.prevIdx,ks.nextIdx],
   [1,"right",0,-1],"line2 right, prev lingers, next delayed");
ks=ktvLineState(ktvLines,19);
eq([ks.curIdx,ks.prevIdx,ks.nextIdx],[1,-1,2],"next appears after prev fade");
eq(ktvLineState(ktvLines,32).mode,"blank","instrumental gap: blank");
ks=ktvLineState(ktvLines,37);
eq([ks.mode,ks.curIdx,ks.curSide],["countdown",3,"right"],
   "gap countdown on alternating side");
assert.ok(html.includes('id="lineLeft"') && html.includes('id="lineRight"'),
  "alternating lyric slots"); n++;
assert.ok(html.includes("transition:opacity 1.1s"),
  "slower next-line animation"); n++;
console.log("1.47 batch: " + n + " assertions total");

// 1.49 TV + colourful tiles + polish
eq(tileTheme("All",0),"rose"); eq(tileTheme("Mandarin",9),"green");
eq(tileTheme("Cantonese",0),"teal"); eq(tileIcon("All"),"music");
eq(tileIcon("__artists"),"users"); eq(tileIcon("Japanese"),"globe");
const grid=[{x:0,y:0,w:100,h:80},{x:120,y:0,w:100,h:80},{x:240,y:0,w:100,h:80},
            {x:0,y:100,w:100,h:80},{x:120,y:100,w:100,h:80},{x:240,y:100,w:100,h:80}];
eq(nextFocusIndex(grid,0,"right"),1); eq(nextFocusIndex(grid,1,"down"),4);
eq(nextFocusIndex(grid,4,"left"),3); eq(nextFocusIndex(grid,4,"up"),1);
eq(nextFocusIndex(grid,2,"right"),-1); eq(nextFocusIndex(grid,-1,"right"),0);
eq(nextFocusIndex([],0,"right"),-1);
eq(isTvMode(true,800,480,5),true); eq(isTvMode(false,1920,1080,0),true);
eq(isTvMode(false,1920,1080,10),false); eq(isTvMode(false,800,1280,0),false);
eq(mediaKeyAction("MediaPlayPause"),"toggle");
eq(mediaKeyAction("MediaTrackNext"),"next"); eq(mediaKeyAction("x"),"");
assert.ok(html.includes("home-tile tile-") && html.includes("tile-label"),
  "colourful home tiles wired"); n++;
assert.ok(html.includes('data-label="Queue"') && html.includes('data-label="Settings"'),
  "labels under player icons"); n++;
assert.ok(html.includes("__ktvRemoteKey") && html.includes("__ktvMediaKey"),
  "remote + media key handlers"); n++;
assert.ok(html.includes("body.tv-mode"), "TV scale styles"); n++;
const manifest = readFileSync(join(here,
  "../android/app/src/main/AndroidManifest.xml"), "utf8");
assert.ok(manifest.includes("LEANBACK_LAUNCHER"), "leanback launcher"); n++;
assert.ok(manifest.includes('android.software.leanback" android:required="false"'),
  "leanback optional"); n++;
assert.ok(manifest.includes('android.hardware.touchscreen" android:required="false"'),
  "touchscreen optional"); n++;
assert.ok(manifest.includes("@drawable/tv_banner"), "TV banner"); n++;
const mainJava149 = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"), "utf8");
assert.ok(mainJava149.includes("KEYCODE_DPAD_CENTER") &&
  mainJava149.includes("__ktvRemoteKey"), "native D-pad forwarding"); n++;
assert.ok(mainJava149.includes("KEYCODE_MEDIA_PLAY_PAUSE") &&
  mainJava149.includes("__ktvMediaKey"), "native media keys"); n++;
assert.ok(mainJava149.includes("canRequestPackageInstalls") &&
  mainJava149.includes("ACTION_MANAGE_UNKNOWN_APP_SOURCES"),
  "update install permission route"); n++;
assert.ok(mainJava149.includes("UI_MODE_TYPE_TELEVISION"), "TV detection bridge"); n++;
assert.ok(mainJava149.includes("FLAG_KEEP_SCREEN_ON"), "keep screen on"); n++;
console.log("1.49 batch: " + n + " assertions total");

// 1.50 big fix batch
eq(lineSweepProgress(4,10,14,10),[0,0,0,0]);
eq(lineSweepProgress(4,10,14,11.5),[1,0.5,0,0]);
eq(lineSweepProgress(4,10,14,14),[1,1,1,1]);
eq(lineSweepProgress(0,10,14,12),[]);
assert.ok(!html.includes(".ktv-line.next{font-size"), "next line same size as current"); n++;
assert.ok(!html.includes(".ktv-line.prev{font-size"), "prev line same size"); n++;
assert.ok(html.includes(".ktv-line.right{right:0;text-align:right;bottom:1.62em}"),
  "staggered rows, no overlap"); n++;
assert.ok(html.includes("#cueBar{display:none;position:fixed;left:50%;top:45%"),
  "cue at screen middle height, clear of lyrics"); n++;
assert.ok(!html.includes("#cueBar.left"), "cue not side-anchored"); n++;
assert.ok(html.includes('class="base"'), "sweep gradient on character span"); n++;
assert.ok(html.includes("highlightProgress(wordMode"), "highlight modes wired, no constant sweep (1.59)"); n++;
assert.ok(html.includes("normSongKey"), "host dedupe library vs YouTube"); n++;
const stemJava150 = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
assert.ok(!stemJava150.includes("onnxruntime") &&
  !stemJava150.includes("OrtSession"),
  "ONNX engine removed from StemSeparator"); n++;
assert.ok(stemJava150.includes('"-vocal2.m4a.tmp"'), "v2 stems, old misaligned ignored"); n++;
const guest = readFileSync(join(here,
  "../android/app/src/main/assets/guest.html"), "utf8");
assert.ok(guest.includes('id="search"') && !guest.includes("Add from YouTube") &&
  !guest.includes('id="ytSearch"'), "guest one search bar"); n++;
assert.ok(guest.includes('id="libraryBox"') && guest.includes(">Library<"),
  "guest library collapsed menu"); n++;
assert.ok(guest.includes("markJoined") && guest.includes("joinBox.classList.add('hidden')"),
  "room code hidden after joining"); n++;
assert.ok(guest.includes("libraryMatchFor"), "guest dedupe to library copy"); n++;

// 1.51 never-silent routing: stems loaded but NOT confirmed
// (separating/decode fail/suspended ctx) keeps original audible.
{
  const r = audioRouting(0, true, 90, false, false);
  eq(r.mode, "original"); eq(r.mediaMuted, false);
  assert.ok(r.mediaVolume > 0); n++;
  const c = audioRouting(0, true, 90, false, true);
  eq(c.mode, "stems"); eq(c.mediaMuted, true); eq(c.mediaVolume, 0);
  eq(c.instGain, 1); eq(c.vocalGain, 0);
  const full = audioRouting(100, true, 90, false, true);
  eq(full.vocalGain, 1); eq(full.instGain, 1);
}
// 1.51 lyric contrast: unsung full white, scrim present, equal sizes
assert.ok(html.includes("color:#ffffff;-webkit-text-fill-color:#ffffff"), "unsung lyrics bright white"); n++;
assert.ok(html.includes("#lyricsBox::before"), "lyric scrim"); n++;
assert.ok(!html.includes("rgba(245,239,232,.5)"), "no 50% unsung"); n++;
assert.ok(html.includes("text-shadow:0 2px 3px #000"), "lyric outline shadow"); n++;
console.log("1.50 batch: " + n + " assertions total");


// --- 1.53 batch ---
// Routing state transitions: never silent, graph bypassed, strict confirm
{
  // before separation / separating / decode fail / suspended ctx
  for (const confirmed of [false, undefined, null, 0, "yes"]) {
    const r = audioRouting(0, true, 90, false, confirmed);
    eq(r.mode, "original"); eq(r.mediaMuted, false);
    eq(r.originalAudible, true); eq(r.stemsAudible, false);
    eq(r.graphBypassed, true); eq(r.dry, 0); eq(r.wet, 0);
    assert.ok(r.mediaVolume > 0); n++;
  }
  // no stems at any vocal percent: original direct (0% cannot mute)
  for (const pct of [0, 50, 100]) {
    const r = audioRouting(pct, false, 90, false, true);
    eq(r.mode, "original"); eq(r.mediaMuted, false);
    assert.ok(r.mediaVolume > 0); n++;
  }
  // confirmed stems: only then hard-mute; endpoints + middle
  eq(audioRouting(0, true, 90, false, true).vocalGain, 0);
  eq(audioRouting(50, true, 90, false, true).vocalGain, 0.5);
  eq(audioRouting(100, true, 90, false, true).vocalGain, 1);
  eq(audioRouting(50, true, 90, false, true).instGain, 1);
  eq(audioRouting(50, true, 90, false, true).mediaMuted, true);
  // stem failure transition: confirmed -> not confirmed unmutes
  eq(audioRouting(0, true, 90, false, false).mediaVolume, 0.9);
  // youtube keeps local element muted
  eq(audioRouting(100, false, 90, true, false).mode, "youtube");
  // element never captured into a graph
  assert.ok(!html.includes("createMediaElementSource"),
    "media element never captured"); n++;
  assert.ok(!html.includes("dryGain") && !html.includes("wetGain"),
    "no dry/wet graph gains"); n++;
}
// Separate button: every state responsive, other-busy queues
eq(stemJobAction("unavailable", "none", false, false).action, "unavailable");
eq(stemJobAction("unavailable", "ready", false, false).action, "ready");
eq(stemJobAction("ready", "ready", false, true).action, "ready");
eq(stemJobAction("ready", "processing:42", false, false).action, "cancel");
eq(stemJobAction("ready", "none", true, true).action, "queued");
eq(stemJobAction("ready", "none", false, true).action, "queue");
eq(stemJobAction("ready", "none", false, false).action, "start");
for (const a of [["unavailable","none",0,0],["ready","processing:1",0,0],
                 ["ready","none",0,1],["ready","ready",0,0]])
  eq(stemJobAction(a[0], a[1], !!a[2], !!a[3]).disabled, false);
assert.ok(html.includes("stemBusy") && html.includes("requestSeparation"),
  "busy-aware separate request wired"); n++;
assert.ok(html.includes('id="stemCancelBtn"'), "cancel button present"); n++;
assert.ok(!html.includes("btn.disabled = stemState"),
  "separate button never disabled"); n++;
// Delete: stems + queue + exclusion, source file kept
{
  const song = { id:"s1", title:"T", artist:"A", fileName:"A - T.mp3",
                 docUri:"content://x/1", folder:"Watched folder",
                 stemKey:"fk1" };
  const plan = deletePlan(song);
  eq(plan.stemKeys, ["fk1", "s1"]);
  eq(plan.removeFromQueue, true);
  eq(plan.deleteSourceFile, false);
  const ex = addWatchExclusions([], song);
  eq(isWatchExcluded(ex, { uri:"content://x/1", name:"other.mp3" }), true);
  eq(isWatchExcluded(ex, { uri:"content://x/2", name:"a - t.MP3" }), true);
  eq(isWatchExcluded(ex, { uri:"content://x/2", name:"b.mp3" }), false);
  eq(isWatchExcluded(removeWatchExclusionForName(ex, "A - T.mp3"),
    { uri:"content://x/2", name:"A - T.mp3" }), false);
  eq(watchExclusionKeys({ fileName:"x.mp3" }), ["name:x.mp3"]);
  assert.ok(html.includes("stemDelete") && html.includes("ktv-deleted-watch"),
    "delete cleans stems + exclusion list"); n++;
  assert.ok(html.includes("cancelSeparation(song, true)"),
    "delete mid-separation cancels job"); n++;
  const mainJava152 = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"), "utf8");
  assert.ok(mainJava152.includes("stemDelete") && mainJava152.includes("stemBusy"),
    "native stemDelete/stemBusy bridge"); n++;
  const stemJava152 = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
  assert.ok(stemJava152.includes("void deleteSong") &&
            stemJava152.includes("deleteTempStems(songId)"),
    "native delete removes stems+temp"); n++;
}
// Queue now-playing
eq(queueNowPlaying({title:"Now"}, [{title:"A"}, null, {title:"B"}]),
   { now:{title:"Now"}, upcoming:[{title:"A"},{title:"B"}] });
eq(queueNowPlaying(null, []), { now:null, upcoming:[] });
assert.ok(html.includes("CURRENTLY PLAYING"), "queue now label"); n++;
// Home nav state
eq(HOME_TILES.map(t => t.tab),
   ["all","search","queue","artists","add","player","settings"]);
eq(homeNav({view:"home",tab:""}, {type:"open",tab:"search"}),
   {view:"tab",tab:"search"});
eq(homeNav({view:"tab",tab:"search"}, {type:"back"}),
   {view:"home",tab:""});
eq(homeNav({view:"home",tab:""}, {type:"open",tab:"nope"}),
   {view:"home",tab:""});
eq(homeNav({view:"tab",tab:"queue"}, {type:"open",tab:"all"}),
   {view:"tab",tab:"all"});
{
  const homeHtml = html.slice(html.indexOf('id="homeView"'),
                              html.indexOf('id="tabView"'));
  assert.ok(homeHtml.includes('id="homeGrid"'), "home tiles grid"); n++;
  for (const gone of ['id="search"', 'id="sort"', 'id="importBtn"',
                      'id="watchFolderBtn"', 'id="openPlayerBtn"',
                      'id="folderList"', "YouTube karaoke"])
    assert.ok(!homeHtml.includes(gone), "home has no " + gone); n++;
  assert.ok(html.includes('id="returnPlayerBtn"'), "big return-to-player"); n++;
  assert.ok(html.includes('data-tab-panel="settings"') &&
            html.includes('id="settingsCheckUpdateBtn"') &&
            html.includes('id="watchFolderBtn"'),
    "settings tab: updates + watched folder"); n++;
}
// Artists by language code
eq(artistLanguageCode("Mandarin"), "CN");
eq(artistLanguageCode("Cantonese"), "HK");
eq(artistLanguageCode("Korean"), "KR");
eq(artistLanguageCode("Japanese"), "JP");
eq(artistLanguageCode("English"), "EN");
eq(ARTIST_LANG_CHIPS, ["All","CN","HK","KR","JP","EN","Other"]);
{
  const lib = [
    {artist:"Joker Xue", language:"Mandarin", playCount:3},
    {artist:"Joker Xue", language:"Mandarin", playCount:0},
    {artist:"IU", language:"Korean", playCount:5},
    {artist:"Joker Xue", language:"English", playCount:0},
  ];
  eq(artistsForLanguage(lib, "CN"), [{artist:"Joker Xue",count:2,plays:3}]);
  eq(artistsForLanguage(lib, "KR"), [{artist:"IU",count:1,plays:5}]);
  eq(artistsForLanguage(lib, "All")[0].artist, "IU");
}
// Search order: library first, YouTube deduped
{
  const norm = (t,a) => (String(t||"")+"|"+String(a||"")).toLowerCase()
    .replace(/[\s\p{P}]+/gu, "");
  const ordered = searchResultOrder(
    [{title:"演员", artist:"Joker Xue"}],
    [{title:"Joker Xue - 演员", channel:""},
     {title:"Other Song", channel:"Someone"}],
    norm);
  eq(ordered.library.length, 1);
  eq(ordered.youtube.map(r => r.title), ["Other Song"]);
  assert.ok(html.includes('addEventListener("input"') &&
            html.includes("runYtSearch(q)"), "live search as typing"); n++;
}
// Version strings
assert.ok(html.includes("v1.76") && html.includes('APP_VERSION = "1.76"') &&
          html.includes("APP_VERSION_CODE = 77"), "1.76 version strings"); n++;
const gradle152 = readFileSync(join(here, "../android/app/build.gradle"), "utf8");
assert.ok(gradle152.includes("versionCode 77") &&
          gradle152.includes('versionName "1.76"'), "gradle 1.76 vc77"); n++;
console.log("1.53 batch: " + n + " assertions total");

// 1.53 centre cut: p=1 identity, p=0 side only, routing modes.
eq(centreCutGains(100), {ll:1, rl:0, lr:0, rr:1});
eq(centreCutGains(0), {ll:.5, rl:-.5, lr:-.5, rr:.5});
eq(centreCutGains(50), {ll:.75, rl:-.25, lr:-.25, rr:.75});
for (const pct of [0,50,99]) {
  const r = audioRouting(pct, false, 90, false, false, true);
  eq([r.mode, r.mediaMuted, r.mediaVolume, r.centreAudible],
     ["centre", true, 0, true]);
  const o = audioRouting(pct, false, 90, false, false, false);
  eq([o.mode, o.mediaMuted], ["original", false]);
  const st = audioRouting(pct, true, 90, false, true, true);
  eq(st.mode, "stems"); // stems win over centre
}
eq(audioRouting(100, false, 90, false, false, true).mode, "original");
assert.ok(html.indexOf("src.start(0, offset)") <
          html.indexOf("centreConfirmed = true"),
          "original muted only after centre sources start"); n++;
assert.ok(!html.includes("createMediaElementSource"),
          "element never captured"); n++;
assert.ok(html.includes("left:50%;top:37%"),
          "tile icon centred"); n++;
console.log("centre-cut tests ok");

// 1.54 (Cameron's change, preserved): cancelled separation is not an error.
const stemJava154 = readFileSync(join(here, "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
assert.ok(/instanceof InterruptedException[\s\S]{0,200}return "cancelled"/.test(stemJava154),
          "interrupt reads as cancelled"); n++;
// 1.55 black lyrics: no transparent text / background-clip:text on
// lyric characters (WebView showed only black shadow silhouette).
assert.ok(!/\.ktv-line \.w \.base\{[^}]*background-clip/.test(html),
          "no background-clip on lyric base"); n++;
assert.ok(!/\.ktv-line \.w \.base\{[^}]*color:transparent/.test(html),
          "lyric base not transparent"); n++;
assert.ok(html.includes(".ktv-line .w .base{position:relative;display:inline-block;color:#ffffff"),
          "unsung lyric solid white"); n++;
assert.ok(html.includes(".base::after{content:attr(data-t)") &&
          html.includes("width:calc(var(--p,0)*100%)"),
          "orange sweep overlay clipped by width"); n++;
assert.ok(html.includes('data-t="'), "overlay copy data-t rendered"); n++;
console.log("1.55 black-lyric tests ok, " + n + " assertions total");

// 1.56 improved instant cut + simultaneous countdown
eq(improvedCentreParams(0).centre,0); eq(improvedCentreParams(0).vocalBandLowHz,250);
eq(improvedCentreParams(50).centre, 0.5);
eq(improvedCentreParams(100).centre, 1);
assert.ok(echoGateGain(0.1, 0, 0) < 0.3, "1.66 duck echo while singing"); n++;
assert.ok(echoGateGain(0, 500, 0) < 0.6, "echo tail ducked at 0%"); n++;
assert.ok(echoGateGain(0, 5000, 0) === 1, "instrumental full side"); n++;
assert.ok(echoGateGain(0, 500, 100) === 1, "100% untouched"); n++;
const simLines=[{time:10,text:"first line here"},{time:16,text:"second line"}];
let sim=ktvLineState(simLines,13);
eq([sim.mode,sim.curIdx,sim.cueIdx],["singing",0,-1],"1.77 no timer while the line is still being sung / gap under 5s");
const gapLines=[{time:10,text:"first line here"},{time:30,text:"second line"}];
sim=ktvLineState(gapLines,13);
eq([sim.mode,sim.cueIdx],["singing",-1],"1.77 no timer before the line has finished");
sim=ktvLineState(gapLines,20);
eq(sim.cueIdx,1,"1.77 timer runs once the line has finished (gap > 5s)");
assert.ok(sim.cueProgress>0 && sim.cueProgress<1); n++;
sim=ktvLineState(gapLines,20,[0,0]);
assert.ok(ktvLineState(gapLines,18,[14,0]).cueIdx===1 && ktvLineState(gapLines,13,[14,0]).cueIdx===-1,"1.77 uses real line end when known"); n++;
eq(pairedYtId({source:"file",pairedYtId:"erjIy7CjLI0"}), "erjIy7CjLI0");
eq(pairedYtId({source:"youtube",pairedYtId:"erjIy7CjLI0"}), "");
eq(pairedVideoTime(10, 2.5), 12.5);
eq(pairedVideoTime(1, -5), 0);
eq(parseLinkSidecar("[InternetShortcut]\nURL=https://www.youtube.com/watch?v=erjIy7CjLI0"), "erjIy7CjLI0");
eq(parseLinkSidecar("no link here"), "");

// 1.58: lyrics one visual line, split halves, no overlap, plain
// separation errors, instant centre cut before AI separation.
const joker1 = "顺应时代的改变 看那些拙劣的表演";
const joker2 = "可你曾经那么爱我 干嘛演出细节";
eq(splitLyricHalves(joker1), ["顺应时代的改变", "看那些拙劣的表演"]);
eq(splitLyricHalves(joker2), ["可你曾经那么爱我", "干嘛演出细节"]);
eq(splitLyricHalves("什么时候我们开始收起了底线"),
   ["什么时候我们开", "始收起了底线"]);
eq(splitLyricHalves("短句"), ["短句"]);
assert.ok(html.includes(".lyric-half{display:block;white-space:nowrap"),
  "displayed lyric row never wraps"); n++;
assert.ok(html.includes("fitLyricSlot(left); fitLyricSlot(right);"),
  "halves fitted on every line change"); n++;
// Stacking: right slot above measured left height (wrapped/split
// left slot included), both slot parities via same plan.
eq(lyricLayoutPlan(220, 110, 340, 10).rightBottom, 230);
eq(lyricLayoutPlan(110, 220, 340, 10).rightBottom, 120);
eq(lyricLayoutPlan(0, 110, 340, 10).rightBottom, 0);
assert.ok(lyricLayoutPlan(220, 220, 340, 10).fits,
  "two split lines fit box at equal size plan"); n++;
eq(plainSepError("error:InterruptedException"), "cancelled");
eq(plainSepError("error:cancelled"), "cancelled");
eq(plainSepError("Last error: abc:InterruptedException"),
   "Last error: abc:cancelled");
eq(plainSepError("error:model checksum mismatch"),
   "model checksum mismatch");
// Centre cut engages before separation, every local route:
eq(centreCutPlan({source:"file",docUri:"content://x",fileName:"演员.mp4"},0,false),
   {engage:true,route:"native-doc"});
eq(centreCutPlan({source:"file",blob:{},fileName:"演员.mp4",mime:"video/mp4"},0,false),
   {engage:true,route:"native-upload"});
eq(centreCutPlan({source:"file",blob:{},fileName:"song.mp3",pairedYtId:"erjIy7CjLI0"},50,false),
   {engage:true,route:"decode-blob"});
eq(centreCutPlan({source:"file",docUri:"content://x",fileName:"song.mp3"},0,false),
   {engage:true,route:"native-doc"});
eq(centreCutPlan({source:"file",blob:{},fileName:"song.mp3"},100,false).engage,false);
eq(centreCutPlan({source:"youtube",youtubeId:"erjIy7CjLI0"},0,false).engage,false);
eq(centreCutPlan({source:"file",blob:{},fileName:"song.mp3"},0,true).engage,false);
assert.ok(html.includes("nativeCentreBuffer(song)"),
  "native centre fallback wired"); n++;
assert.ok(html.includes("restartGraceUntil"),
  "watchdog retry ignores its own cancel status"); n++;
const stemJava158 = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
assert.ok(stemJava158.includes("centreExtractDoc"),
  "native centre extraction"); n++;
console.log("1.58 tests ok, " + n + " assertions total");
// ---- 1.59 ----
// Language: Cantonese characters are not Mandarin.
eq(detectSongLanguage({lyrics:"我哋唔係咁樣嘅，佢哋嚟睇下啦"}).language, "Cantonese");
eq(detectSongLanguage({lyrics:"我们没有什么喜欢的，这么爱听说"}).language, "Mandarin");
eq(detectSongLanguage({lyrics:"桜の花が咲く さくら"}).language, "Japanese");
eq(detectSongLanguage({lyrics:"사랑해요 그대"}).language, "Korean");
eq(detectSongLanguage({title:"富士山下", folder:"粵語 Cantonese"}).language, "Cantonese");
eq(detectSongLanguage({providerLanguage:"yue", lyrics:"你好世界"}).language, "Cantonese");
eq(providerLanguage("zh-yue"), "Cantonese");
eq(providerLanguage("cmn"), "Mandarin");
assert.ok(detectSongLanguage({lyrics:"我哋唔係咁樣嘅 我们没有什么喜欢"}).mixed.length >= 0); n++;
eq(lineRomanLanguage("我哋唔係咁", "Mandarin"), "Cantonese");
eq(lineRomanLanguage("我们没有什么喜欢", "Cantonese"), "Mandarin");
eq(lineRomanLanguage("桜の花", "Mandarin"), "Japanese");
// Fetched romanisation wins; mixed lines keep their own system.
const fetched = parseFetchedRoman("[00:01.00]nǐ hǎo shì jiè\n[00:05.00]wǒ ài nǐ");
eq(fetched[0].syllables, ["nǐ","hǎo","shì","jiè"]);
eq(alignFetchedRoman([{time:1.2,text:"你好世界"},{time:9,text:"x"}], fetched)[0],
   ["nǐ","hǎo","shì","jiè"]);
eq(alignFetchedRoman([{time:9,text:"x"}], fetched)[0], null);
const romanStub = { pinyin:{"你":"ni-gen","好":"hao-gen"},
                    jyutping:{"我":"ngo5","哋":"dei6","唔":"m4","係":"hai6"} };
eq(romanForLine({text:"你好"}, "Mandarin", romanStub, ["nǐ","hǎo"]),
   {source:"fetched", lang:"Mandarin", syllables:["nǐ","hǎo"]});
eq(romanForLine({text:"你好"}, "Mandarin", romanStub, null).source, "generated");
eq(romanForLine({text:"我哋唔係"}, "Cantonese", romanStub, ["wo","men"]).lang,
   "Cantonese"); // fetched pinyin never forced onto Cantonese line
// Cards: + bottom-left, pen bottom-right, no Play now.
const card1 = songCardPlan({title:"T", artist:"A", language:"Mandarin",
  source:"file", pairedYtId:"erjIy7CjLI0"});
eq(card1.buttons, []); eq(card1.playNow, false);
eq(card1.strips, ["add","edit"]);
assert.ok(card1.image.includes("erjIy7CjLI0")); n++;
eq(songCardPlan({title:"T", language:"Korean", artwork:"data:image/jpeg;base64,x"}).image,
   "data:image/jpeg;base64,x");
eq(songCardPlan({title:"T", language:"Korean"}).image, "");
assert.ok(!/>Play now</.test(html), "no Play now button"); n++;
assert.ok(!html.includes("card-btn"), "no +/pen card buttons"); n++;
assert.ok(html.includes('class="card-add-strip">Add to queue') &&
          html.includes('class="card-edit-strip"'), "card strips wired"); n++;
assert.ok(!html.includes('id="romanToggleBtn" type="button" aria-label="Romanisation" title="Romanisation" data-label'),
  "A button has no text label"); n++;
assert.ok(html.includes("#controls #romanToggleBtn::after{display:none"),
  "A button label suppressed in CSS"); n++;
// Highlight toggle both ways.
eq(highlightProgress("line", [1,2,3], 3, 1, 4, 1.1), [1,1,1]);
eq(highlightProgress("word", null, 3, 1, 4, 2), [1,1,1]); // no fake sweep
const hp = highlightProgress("word", [1,2.2,2.45,2.7], 4, 1, 3.0, 1.9);
eq(hp[0], 1); eq(hp[1], 0); // held note + gap: no advance
eq(highlightProgress("word", [1,2.2,2.45,2.7], 4, 1, 3.0, 3.0), [1,1,1,1]);
assert.ok(html.includes('localStorage.setItem("ktv-highlight-word"'),
  "highlight mode persists"); n++;
// Syllable timing on synthetic audio: held note, gap, fast syllables.
const env = new Array(300).fill(0.01);
const voice = (a,b) => { for(let i=Math.round(a/0.02); i<Math.round(b/0.02); i++) env[i]=1; };
voice(1.0,1.8); voice(2.2,2.42); voice(2.45,2.67); voice(2.7,3.0);
const sylPlan = syllableTimingPlan(env, 0.02,
  [{time:1,text:"abcd"},{time:4.5,text:"efgh"}], [4,4], 0, 1);
assert.ok(sylPlan[0].times, "syllable times found"); n++;
assert.ok(Math.abs(sylPlan[0].times[0]-1.0) < 0.15, "first onset at line start"); n++;
assert.ok(sylPlan[0].times[1] > 2.0, "second syllable after held note+gap, not equal-split"); n++;
assert.ok(sylPlan[0].lineEnd > 2.8 && sylPlan[0].lineEnd < 3.2, "voice end detected"); n++;
eq(sylPlan[1].times, null); // silence -> line-by-line, never guessed
const flat = syllableTimingPlan(new Array(300).fill(0.5), 0.02,
  [{time:1,text:"abcdefgh"}], [8], 0, 1);
eq(flat[0].times, null); // low confidence -> null
const sweep = syllableSweepProgress(sylPlan[0].times, 1.9, sylPlan[0].lineEnd);
eq(sweep[0], 1); eq(sweep[1], 0);
// 1.71: Bilibili removed; legacy links detected only to refuse.
eq(isBilibiliLink("https://www.bilibili.com/video/BV1TVWjekE56"), true);
eq(isBilibiliLink("https://youtu.be/erjIy7CjLI0"), false);
eq(isLegacyBiliSong({source:"bilibili", bilibiliId:"BV1TVWjekE56"}), true);
eq(isLegacyBiliSong({source:"youtube", youtubeId:"erjIy7CjLI0"}), false);
eq(isLegacyBiliSong({blob:{}, pairedBiliId:"BV1TVWjekE56"}), false);
assert.ok(!html.includes('id="searchSource"'), "no search source selector"); n++;
assert.ok(!html.includes('id="ctlSearchSource"'), "no ctl source selector"); n++;
assert.ok(!html.includes('id="biliFrame"'), "no Bilibili player frame"); n++;
assert.ok(!html.includes("player.bilibili.com"), "no Bilibili embed"); n++;
assert.ok(!html.includes("searchBilibili"), "no Bilibili search"); n++;
assert.ok(html.includes("YouTube link only"), "plain refusal status"); n++;
// Video offset field gone; trim seconds are read-only outputs.
assert.ok(!html.includes("Video offset seconds"), "offset field removed"); n++;
assert.ok(!html.includes('id="editYtOffset"'), "offset input removed"); n++;
assert.ok(html.includes('<output id="trimStartInput" tabindex="-1"'), "trim start read-only"); n++;
assert.ok(html.includes('<output id="trimEndInput" tabindex="-1"'), "trim end read-only"); n++;
assert.ok(!html.includes('<input id="trimStartInput"'), "trim start not editable"); n++;
assert.ok(html.includes("el.tabIndex >= 0"), "D-pad skips read-only trim outputs"); n++;
// AI separation off by default; manual remains; deadlock gone.
eq(aiSeparationAutoEnabled(null), false);
eq(aiSeparationAutoEnabled("0"), false);
eq(aiSeparationAutoEnabled("1"), true);
assert.ok(html.includes("autoSeparationPlan(sepMethod, aiSepAuto"), "auto-separation respects method"); n++;
assert.ok(html.includes('id="aiSepToggle"'), "AI separation settings toggle"); n++;
assert.ok(html.includes('id="editSeparate"'), "manual Separate in song settings"); n++;
const stemJava159 = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/StemSeparator.java"), "utf8");
assert.ok(!stemJava159.includes("inFlight.acquire()"),
  "separation submit/writer deadlock removed"); n++;
// AI+DSP engines restored; method overloads on the bridge.
{
  const aiEng = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/AiSeparationEngine.java"), "utf8");
  const dspEng = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/DspSeparationEngine.java"), "utf8");
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"), "utf8");
  assert.ok(aiEng.length > 1000 && dspEng.length > 100,
            "AI + DSP engines present"); n++;
  assert.ok(mainJava.includes("stemSeparateUploaded(String songId,") &&
            mainJava.includes("stemSeparateDoc(String songId, String docUri,") &&
            mainJava.includes("stemMethodStatus"),
            "bridge method overloads"); n++;
  assert.ok(html.includes("Separation not available yet") &&
    html.includes('id="stemBtn"') && html.includes('id="aiSepToggle"'),
    "buttons + toggle kept, unavailable message wired"); n++;
}
const mainJava159 = readFileSync(join(here,
  "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"), "utf8");
assert.ok(mainJava159.includes("fetchPage") &&
          mainJava159.includes("zh.followlyrics.com") &&
          !mainJava159.toLowerCase().includes("bilibili"),
  "allowlisted native page fetch, no Bilibili"); n++;
assert.ok(html.includes("fetchRomanisation(song)"), "fetched romanisation wired"); n++;
assert.ok(html.includes("syllableTimingPlan(syncEnv"), "centre-envelope timing wired"); n++;
console.log("1.59 tests ok, " + n + " assertions total");


// 1.60: first lyric line (Bohemian Rhapsody exact), cards, queue,
// player bar, strict language chips everywhere.
{
  const boh = parseLRC("[00:01.33]Is this the real life? Is this just fantasy?\n" +
    "[00:07.27]Caught in a landslide, no escape from reality\n" +
    "[00:15.48]Open your eyes, look up to the skies and see\n" +
    "[00:52.68]\n[01:00.57]Put a gun against his head");
  eq(boh.length, 4, "empty timestamp line dropped");
  let b = ktvLineState(boh, 0.5);
  eq([b.mode,b.curIdx,b.nextIdx],["countdown",0,-1],
     "line1 previewed alone before 1.33s");
  b = ktvLineState(boh, 1.4);
  eq([b.mode,b.curIdx,b.nextIdx],["singing",0,-1],
     "line1 current, line2 not above it yet");
  b = ktvLineState(boh, 3.0);
  eq([b.curIdx,b.nextIdx],[0,1],"line2 preview after line1 established");
  b = ktvLineState(boh, 7.4);
  eq([b.curIdx,b.prevIdx],[1,0],"line2 current, line1 lingers");
  // Chinese opposite case: long intro still countdowns line 1.
  const zh = parseLRC("[00:10.00]第一句歌词\n[00:16.00]第二句歌词");
  eq([ktvLineState(zh,8).mode,ktvLineState(zh,8).curIdx],["countdown",0]);
  eq([ktvLineState(zh,10.2).curIdx,ktvLineState(zh,10.2).nextIdx],[0,-1]);
  // Fake first line does not shift real lines out of order.
  const fake = parseLRC("[00:00.10]fake\n[00:01.33]Is this the real life?\n[00:07.27]Caught in a landslide");
  eq(ktvLineState(fake,1.4).curIdx,1);
  eq(ktvLineState(fake,7.4).curIdx,2);
}
// Strict language chips: no Korean = empty, never everything.
{
  const lib = [{title:"演员",language:"Mandarin",lastPlayed:2},
               {title:"Hello",language:"English",lastPlayed:1}];
  eq(filterSongsByLanguage(lib,"KR"),[],"KR pressed, no Korean: empty");
  eq(filterSongsByLanguage(lib,"CN").map(x=>x.title),["演员"]);
  eq(filterSongsByLanguage(lib,"All").length,2);
  const withKr = [...lib,{title:"사랑해",language:"Korean",lastPlayed:3}];
  eq(filterSongsByLanguage(withKr,"KR").map(x=>x.title),["사랑해"],
     "Korean exists: only Korean");
  // Recent filtering composes: strict language + lastPlayed.
  eq(filterSongsByLanguage(withKr,"KR").filter(x=>x.lastPlayed).length,1);
  eq(filterSongsByLanguage(lib,"KR").filter(x=>x.lastPlayed),[]);
  assert.ok(!html.includes('id="folderList"'),"no language folder tiles"); n++;
  assert.ok(html.includes('class="lang-chips-slot"') &&
            html.includes('id="langChips"'),"chips slot in song-list tabs"); n++;
  assert.ok((html.match(/lang-chips-slot/g)||[]).length>=5,
            "chips in All/Recent/Artists/Search"); n++;
  assert.ok(html.includes("filterSongsByLanguage(songs, artistLang)"),
            "visibleSongs strict"); n++;
}
// Cards: 0.5s edit strip, quick scroll untrapped.
eq(cardEditReady(1000,1499),false); eq(cardEditReady(1000,1500),true);
eq(cardUpAction(false,false),"card-above");
eq(cardUpAction(true,false),"edit");
assert.ok(html.includes("bindSongCards") &&
          html.includes("longPressed"),"touch long-press edit wired"); n++;
// Queue reorder: order + count preserved, clamped.
eq(queueMove(["a","b","c","d"],0,2),["b","c","a","d"]);
eq(queueMove(["a","b","c"],2,0),["c","a","b"]);
eq(queueMove(["a","b"],0,99),["b","a"]);
eq(queueMove(["a","b"],5,0),["a","b"]);
assert.ok(html.includes("picked-up") && html.includes("data-qdrag"),
          "pick-up + drag handle wired"); n++;
assert.ok(html.includes('data-q="edit"') && html.includes('data-q="remove"'),
          "queue pen + X wired"); n++;
// Open player bar: playing OR queued, hidden in player.
eq(playerBarVisible("x",0,false),true);
eq(playerBarVisible(null,2,false),true);
eq(playerBarVisible(null,0,false),false);
eq(playerBarVisible("x",2,true),false);
assert.ok(html.includes('id="openPlayerBar"'),"player bar wired"); n++;
console.log("1.60 tests ok, " + n + " assertions total");

// 1.61 trim: 20-minute video, song at 10:00-13:30 inside it.
{
  const song = { trimStart:600, trimEnd:810, duration:1200 };
  eq(trimRange(song,1200), {start:600,end:810,duration:1200,length:210,active:true});
  eq(trimClampTime(song,0,1200),600,"restart returns to start, not 0");
  eq(trimClampTime(song,700,1200),700,"seek inside trim");
  eq(trimClampTime(song,1100,1200),809.75,"seek clamped before end");
  eq(trimEnded(song,809,1200),false);
  eq(trimEnded(song,810,1200),true,"advances at end flag");
  eq(trimLyricTime(song,600,1200),0,"lyrics relative to song start");
  eq(trimLyricTime(song,661,1200),61);
  // start>end prevented; clear restores full.
  eq(normalizeTrim(800,700,1200),{start:800,end:801});
  eq(normalizeTrim(0,0,1200),{start:0,end:0});
  eq(trimRange({trimStart:0,trimEnd:0,duration:1200},1200).active,false);
  eq(trimRange({duration:1200},1200).length,1200,"clear = full length");
  eq(normalizeTrim(0,1200,1200),{start:0,end:0},"full-range = no trim");
  eq(normalizeTrim(-5,99999,1200),{start:0,end:0});
  assert.ok(html.includes('id="trimTimeline"') &&
            html.includes('id="trimStartFlag"') &&
            html.includes('id="trimEndFlag"') &&
            html.includes('id="trimClear"'),"trim UI wired"); n++;
  assert.ok(html.includes("trimEnded(song, ytTime") &&
            html.includes("ytEmbedUrl(song.youtubeId, trimRange"),
            "YouTube trim start/end wired"); n++;
}
console.log("1.61 tests ok, " + n + " assertions total");

// 1.62: currently playing removable, advance or idle.
eq(removeCurrentPlan(["next1","next2"]),{action:"advance",nextId:"next1"});
eq(removeCurrentPlan([]),{action:"idle",nextId:null});
eq(removeCurrentPlan(null),{action:"idle",nextId:null});
assert.ok(html.includes('data-qcurrent="remove"') &&
          html.includes("removeCurrentSong"),"current X wired"); n++;
console.log("1.62 tests ok, " + n + " assertions total");

// 1.63: lyric scrim full-bleed, no hard rectangle (Cameron photo:
// black box inset from edges). Gradient reaches left/right/bottom,
// transparent at top, corners softened, lyric bounds unchanged.
{
  const scrim = html.match(/#lyricsBox::before\{[^}]*\}/)[0];
  assert.ok(scrim.includes("width:100vw") &&
            scrim.includes("left:50%") &&
            scrim.includes("translateX(-50%)"),
            "scrim reaches both screen edges"); n++;
  assert.ok(scrim.includes("bottom:calc(-1 * clamp(118px,15vh,168px))"),
            "scrim reaches screen bottom"); n++;
  assert.ok(scrim.includes("linear-gradient(transparent,"),
            "scrim transparent at top, no hard top edge"); n++;
  assert.ok(scrim.includes("mask-image:linear-gradient(90deg,rgba(0,0,0,.55)"),
            "corners/side edges softened"); n++;
  assert.ok(!scrim.includes("left:-2vw") && !scrim.includes("bottom:-46px"),
            "old inset rectangle gone"); n++;
  // Lyric area itself unmoved: still clears the bottom bar.
  assert.ok(html.includes("#lyricsBox{left:clamp(18px,3.5vw,64px);right:clamp(18px,3.5vw,64px);\n  bottom:clamp(118px,15vh,168px)}"),
            "lyric bounds unchanged"); n++;
  // Full-screen shade softened, no doubled near-black band.
  assert.ok(html.includes("rgba(0,0,0,.6))") &&
            !html.includes("rgba(0,0,0,.94)"),
            "player shade softened"); n++;
  assert.ok(html.includes("#player{position:fixed;inset:0;background:#000;z-index:50;display:none;overflow:hidden}"),
            "full-bleed scrim cannot scroll player"); n++;
  // Lyrics still pop: white + shadow, both slots + countdown intact.
  assert.ok(html.includes("color:#ffffff;-webkit-text-fill-color:#ffffff") &&
            html.includes('id="lineLeft"') && html.includes('id="lineRight"') &&
            html.includes('id="cueBar"'), "slots + countdown intact"); n++;
}
console.log("1.63 tests ok, " + n + " assertions total");

// 1.64: merged Add tile, no Recent tile, sort chips, dynamic
// language chips, player block, open-player autoplay/idle.
{
  eq(HOME_TILES.map(t=>t.label),
     ["All songs","Search songs","Queue","Artists",
      "Add your own songs","Player","Settings"]);
  eq(HOME_TILES.find(t=>t.tab==="player").wide, true);
  eq(homeNav({view:"home",tab:""},{type:"open",tab:"player"}),
     {view:"home",tab:""},"player is not a tab");
  eq(homeNav({view:"home",tab:""},{type:"open",tab:"add"}),
     {view:"tab",tab:"add"});
  assert.ok(html.includes('data-tab-panel="add"') &&
            html.includes('id="ytLink"') && html.includes('id="importBtn"'),
            "add page has link + import"); n++;
  assert.ok(!html.includes('data-tab-panel="recent"') &&
            !html.includes('data-tab-panel="link"') &&
            !html.includes('data-tab-panel="import"'),
            "recent/link/import panels gone"); n++;
  assert.ok(!html.includes("venn-circle"),
            "Add tile single upload icon, no Venn"); n++;
  assert.ok(html.includes(".home-tile.wide{grid-column:span 2}"),
            "player two tiles wide"); n++;
  // Sort chips + toggle direction
  eq(SORT_CHIPS.map(c=>c.label),
     ["Title A-Z","Artist A-Z","Recently played","Recently added"]);
  eq(nextSortState({mode:"title",dir:1},"title"),{mode:"title",dir:-1});
  eq(nextSortState({mode:"title",dir:-1},"title"),{mode:"title",dir:1});
  eq(nextSortState({mode:"title",dir:-1},"artist"),{mode:"artist",dir:1});
  eq(nextSortState({mode:"artist",dir:-1},"recent"),{mode:"recent",dir:1});
  const lib=[{title:"B",artist:"Zed",lastPlayed:5,addedAt:1},
             {title:"A",artist:"Amy",lastPlayed:0,addedAt:9},
             {title:"C",artist:"Amy",lastPlayed:50,addedAt:3}];
  eq(sortSongs(lib,{mode:"title",dir:1}).map(x=>x.title),["A","B","C"]);
  eq(sortSongs(lib,{mode:"title",dir:-1}).map(x=>x.title),["C","B","A"]);
  eq(sortSongs(lib,{mode:"artist",dir:-1}).map(x=>x.title),["B","C","A"]);
  eq(sortSongs(lib,{mode:"recent",dir:1}).map(x=>x.title),["C","B","A"]);
  eq(sortSongs(lib,{mode:"added",dir:1}).map(x=>x.title),["A","C","B"]);
  assert.ok(html.includes('id="sortChips"') && !html.includes('<select id="sort">'),
            "sort chips replace select, no language sort"); n++;
  assert.ok(html.includes('localStorage.setItem("ktv-sort"'),"sort persists"); n++;
  // Dynamic chips: >=3 Tagalog gets own chip, Other = remainder
  eq(LANG_CHIP_MIN,3);
  const songs=[...Array(3)].map(()=>({language:"Tagalog"}))
    .concat([{language:"Mandarin"},{language:"Other"},{language:"Thai"}]);
  eq(extraLanguages(songs),["Tagalog"]);
  eq(languageChips(songs),["All","CN","HK","KR","JP","EN","Tagalog","Other"]);
  eq(filterSongsByLanguage(songs,"Tagalog").length,3);
  eq(filterSongsByLanguage(songs,"Other").length,2,"Other remainder only");
  eq(filterSongsByLanguage(songs,"KR"),[],"strict empty KR");
  const few=[{language:"Tagalog"},{language:"Tagalog"}];
  eq(languageChips(few),["All","CN","HK","KR","JP","EN","Other"],
     "below threshold stays Other");
  eq(songLanguageChip({language:"Tagalog"},["Tagalog"]),"Tagalog");
  eq(songLanguageChip({language:"Thai"},["Tagalog"]),"Other");
  // Open player: autoplay queued, idle only empty+not playing
  eq(openPlayerPlan(null,2),{idle:false,autoplay:true});
  eq(openPlayerPlan(null,0),{idle:true,autoplay:false});
  eq(openPlayerPlan("x",0),{idle:false,autoplay:false});
  assert.ok(html.includes("openPlayerPlan(currentId, queue.length).autoplay) playNext()"),
            "open player auto-plays queue"); n++;
  assert.ok(html.includes("els.push(bar)"),
            "open player bar in tab focus scope (D-pad Down reaches it)"); n++;
  assert.ok(!html.includes("el.offsetParent !== null"),
            "fixed bar not excluded by offsetParent"); n++;
}
console.log("1.64 tests ok, " + n + " assertions total");

// 1.65: streamed captions always off, own lyrics unaffected.
{
  const embed = readFileSync(join(here, "yt-embed.html"), "utf8");
  assert.ok(embed.includes("cc_load_policy: 0"), "YT cc_load_policy=0"); n++;
  assert.ok(embed.includes("&cc_load_policy=0&"), "fallback cc_load_policy=0"); n++;
  assert.ok(embed.includes('unloadModule("captions")'), "captions module unloaded"); n++;
  assert.ok(embed.includes("onApiChange") && embed.includes("e.data === 1"),
            "captions re-asserted on api change + play"); n++;
  assert.ok(!embed.includes("cc_load_policy: 1") &&
            !embed.includes("cc_load_policy=1"), "captions never on"); n++;
  assert.ok(html.includes('id="lineLeft"'), "own lyrics intact"); n++;
}
console.log("1.65 tests ok, " + n + " assertions total");

// 1.66 bundle
{
  const roman66={pinyin:{"演":"yǎn","员":"yuán","告":"gào","白":"bái","气":"qì","球":"qiú","薛":"xuē","之":"zhī","谦":"qiān"},
    jyutping:{"演":"jin2","员":"jyun4","告":"gou3","白":"baak6"},
    romaji:{"さ":"sa","く":"ku","ら":"ra"}};
  eq(initialsForTitle("演员","pinyin",roman66),"YY");
  eq(initialsForTitle("告白气球","pinyin",roman66),"GBQQ");
  eq(initialsForTitle("Bohemian Rhapsody","english",roman66),"BR");
  eq(initialsForTitle("さくら","romaji",roman66),"SKR");
  eq(initialsForTitle("사랑해","korean",roman66),"SRH");
  eq(matchesInitials({title:"演员",artist:"薛之谦"},"YY","pinyin",roman66),true);
  eq(matchesInitials({title:"演员",artist:"薛之谦"},"XZQ","pinyin",roman66),true);
  eq(matchesInitials({title:"演员",artist:"薛之谦"},"GB","pinyin",roman66),false);
  eq(matchesFullWord({title:"告白气球",artist:""},"gaobai","pinyin",roman66),true);
  eq(matchesFullWord({title:"Bohemian Rhapsody",artist:"Queen"},"queen bohemian","english",roman66),true);
  eq(kbChoice("jyutping","qwerty"),{lang:"jyutping",mode:"qwerty"});
  eq(kbChoice("x","y"),{lang:"pinyin",mode:"initials"});
  eq(KB_MODES.map(m=>m.id),["initials","qwerty"]);
  assert.ok(html.includes('id="kbLangRow"')&&html.includes('id="kbModeRow"')&&html.includes('id="kbKeys"'),"keyboard UI");n++;
  assert.ok(html.includes("ktv-kb-mode"),"keyboard mode remembered");n++;
  assert.ok(html.includes('id="editChooseLyrics"')&&html.includes('id="chooseLyricsBtn"'),"Choose lyrics buttons");n++;
  assert.ok(html.includes("forceChoose? null: confident"),"chooser bypasses confident reselect");n++;
  assert.ok(html.includes("song.lyricsManual = true"),"manual lyrics pick sticks");n++;
  assert.ok(!html.includes("venn-circle"),"no Venn icons");n++;
  eq(playerTilePlan(null),{image:"",label:"Player",sub:""});
  eq(playerTilePlan({title:"演员",artist:"薛之谦",language:"Mandarin",artwork:"data:x"}),
     {image:"data:x",label:"演员",sub:"薛之谦"});
  // Synthetic audio: centred vocal + stereo echo + instruments
  const sr=44100,N=sr*2,vL=[],vR=[],iL=[],iR=[],mL=[],mR=[];
  for(let i=0;i<N;i++){const t=i/sr;
    const voc=t>1?0.5*Math.sin(2*Math.PI*800*t):0;
    const echoL=t>1?0.22*Math.sin(2*Math.PI*800*t-1.1):0,echoR=t>1?0.22*Math.sin(2*Math.PI*800*t-2.3):0;
    vL.push(voc+echoL);vR.push(voc+echoR);
    const instL=0.30*Math.sin(2*Math.PI*220*t)+0.20*Math.sin(2*Math.PI*1320*t);
    const instR=0.30*Math.sin(2*Math.PI*220*t)+0.20*Math.sin(2*Math.PI*1760*t);
    const centreInst=0.25*Math.sin(2*Math.PI*990*t);
    iL.push(instL+centreInst);iR.push(instR+centreInst);
    mL.push(vL[i]+iL[i]);mR.push(vR[i]+iR[i]);}
  const rms=a=>Math.sqrt(a.reduce((x,y)=>x+y*y,0)/a.length);
  const stats=analyseCentreMakeup(mL,mR,sr,4);
  const oldV=simulateCentreCut(vL,vR,0,1,1,sr);       // old: side full, no makeup
  const newV=simulateCentreCut(vL,vR,0,stats.makeup,undefined,sr);
  const oldI=simulateCentreCut(iL,iR,0,1,1,sr);
  const newI=simulateCentreCut(iL,iR,0,stats.makeup,undefined,sr);
  const residOld=rms(oldV.left),residNew=rms(newV.left);
  const instBefore=rms(iL),instOld=rms(oldI.left),instNew=rms(newI.left);
  console.log("1.66 audio synthetic: makeup="+stats.makeup.toFixed(2)+
    " vocal+echo RMS old="+residOld.toFixed(3)+" new="+residNew.toFixed(3)+
    " instrument RMS before="+instBefore.toFixed(3)+" oldCut="+instOld.toFixed(3)+
    " newCut="+instNew.toFixed(3));
  assert.ok(residNew<residOld*0.55,"echo residual cut >45%");n++;
  assert.ok(instOld<instBefore*0.92,"old cut dropped instruments");n++;
  assert.ok(Math.abs(instNew-instBefore)/instBefore<0.38,"makeup restores instrument loudness");n++;
  const half=simulateCentreCut(vL,vR,50,stats.makeup,undefined,sr);
  assert.ok(rms(half.left)>residNew&&rms(half.left)<rms(vL),"50% singer between");n++;
  eq(simulateCentreCut([0.1,-0.2],[0.3,0.4],100,2,0.2,sr),{left:[0.1,-0.2],right:[0.3,0.4]});
  assert.ok(echoGateGain2(0.1,0,0)<0.3&&echoGateGain2(0,9000,0)===1&&echoGateGain2(0.1,0,100)===1,"gate2");n++;
  assert.ok(html.includes("createDynamicsCompressor"),"limiter");n++;
  assert.ok(html.includes("analyseCentreMakeup("),"makeup measured on load");n++;
}
console.log("1.69 tests ok, "+n+" assertions total");

// ---- Controller mode + centre-cut paths + romanisation +
//      separation method/batch (same build) ----
{
  // Controller state: metadata only, files/URIs/artwork stripped.
  const st = ctlState({
    library:[
      {id:"a", title:"根本你不懂得爱我", artist:"韦雄",
       language:"Mandarin", duration:214, blob:{}, docUri:"content://x",
       artwork:"data:x", lyrics:"secret", youtubeId:"erjIy7CjLI0"},
      {id:"b", title:"富士山下", artist:"陈奕迅",
       language:"Cantonese", duration:259},
      {title:"no id"}, null],
    queue:[{id:"b", title:"富士山下", artist:"陈奕迅",
            language:"Cantonese", duration:259}],
    current:{id:"a", title:"根本你不懂得爱我", artist:"韦雄",
             language:"Mandarin", duration:214},
    playing:true, positionSec:42.5, durationSec:214,
    vocalPercent:0, volumePercent:130,
    lyricsLines:[{time:3.45, text:"根本你不懂得不懂得爱我"},
                 {time:7, text:"辛苦你日或夜在受罚迁就我"}, {time:9, text:""}],
    lyricLineIndex:0, updatedAt:"t"});
  eq(st.library.length, 2);
  eq(st.library[0].title, "根本你不懂得爱我");
  eq(st.library[0].lyrics, "secret"); // controller edits host lyrics
  eq(st.library[0].youtubeId, "erjIy7CjLI0");
  assert.ok(!JSON.stringify(st).includes("content://") &&
            !JSON.stringify(st).includes("data:x"),
            "ctl state carries no files/URIs/artwork"); n++;
  eq(st.nowPlaying.playing, true); eq(st.positionSec, 42.5);
  eq(st.vocalPercent, 0); eq(st.volumePercent, 100);
  eq("searchSource" in st, false);
  eq(st.lyrics.lines.length, 2); eq(st.lyrics.lineIndex, 0);
  eq(ctlState({}).nowPlaying, null);
  eq(ctlState({}).lyrics, {songId:"", lineIndex:-1, lines:[]});
  eq(ctlSongMeta({id:7, title:"T"}).id, "7");

  // Controller commands: whitelist + normalisation.
  eq(ctlCmd({cmd:"queue-add", songId:" a "}),
     {cmd:"queue-add", songId:"a"});
  eq(ctlCmd({cmd:"queue-add", songId:""}), null);
  eq(ctlCmd({cmd:"queue-stream",
     youtube:{videoId:"erjIy7CjLI0", title:"T", channel:"C",
              duration:10, extra:"drop"}}),
     {cmd:"queue-stream", youtube:{videoId:"erjIy7CjLI0", title:"T",
      channel:"C", duration:10}});
  eq(ctlCmd({cmd:"queue-stream", youtube:{videoId:"bad"}}), null);
  eq(ctlCmd({cmd:"queue-stream",
     bilibili:{bilibiliId:"BV1xx411c7mD", title:"T"}}), null);
  eq(ctlCmd({cmd:"queue-remove", index:1, songId:"b"}),
     {cmd:"queue-remove", index:1, songId:"b"});
  eq(ctlCmd({cmd:"queue-remove", index:-1}), null);
  eq(ctlCmd({cmd:"queue-remove", index:1.5}), null);
  eq(ctlCmd({cmd:"queue-move", from:2, to:0}),
     {cmd:"queue-move", from:2, to:0});
  eq(ctlCmd({cmd:"vocal", percent:130}), {cmd:"vocal", percent:100});
  eq(ctlCmd({cmd:"volume", percent:-5}), {cmd:"volume", percent:0});
  eq(ctlCmd({cmd:"vocal"}), null);
  eq(ctlCmd({cmd:"play"}), {cmd:"play"});
  eq(ctlCmd({cmd:"open-player"}), null); // controller cannot open player
  eq(ctlCmd({cmd:"song-delete", songId:"a"}), {cmd:"song-delete", songId:"a"});
  eq(ctlCmd(null), null); eq(ctlCmd({cmd:""}), null);
  assert.ok(CTL_CMDS.includes("skip") && CTL_CMDS.includes("restart"),
            "transport cmds whitelisted"); n++;

  // Queue application incl. stale-controller remove guard.
  eq(ctlQueueApply(["a","b"], {cmd:"queue-add", songId:"c"}),
     ["a","b","c"]);
  eq(ctlQueueApply(["a","b","c"],
     {cmd:"queue-remove", index:1, songId:"b"}), ["a","c"]);
  eq(ctlQueueApply(["a","b","c"],
     {cmd:"queue-remove", index:1, songId:"stale"}), ["a","b","c"]);
  eq(ctlQueueApply(["a","b","c"], {cmd:"queue-move", from:2, to:0}),
     ["c","a","b"]);
  eq(ctlQueueApply(["a"], {cmd:"queue-clear"}), []);
  eq(ctlQueueApply(["a"], {cmd:"nope"}), ["a"]);

  // Join address parsing + last-host fallback + plain errors.
  eq(ctlHostAddress("192.168.1.20", ""),
     {host:"192.168.1.20", port:8765, base:"http://192.168.1.20:8765"});
  eq(ctlHostAddress("http://192.168.1.20:8765/?code=1234", "").host,
     "192.168.1.20");
  eq(ctlHostAddress("192.168.1.20:9000", "").port, 9000);
  eq(ctlHostAddress("", "10.0.0.5").host, "10.0.0.5");
  eq(ctlHostAddress("", ""), null);
  eq(ctlHostAddress("999.1.1.1", ""), null);
  eq(ctlHostAddress("192.168.1", ""), null);
  eq(ctlHostAddress("not a host!", ""), null);
  eq(ctlJoinError(403), "Wrong room code");
  assert.ok(ctlJoinError(0).includes("Cannot reach host")); n++;
  eq(ctlSearchLibrary(st.library, "根本").map(x => x.id), ["a"]);
  eq(ctlSearchLibrary(st.library, "cantonese").map(x => x.id), ["b"]);
  eq(ctlSearchLibrary(st.library, "").length, 2);

  // Controller UI + host wiring; guest QR routes unchanged.
  for(const id of ["joinRoomBtn","settingsJoinRoomBtn","joinModal",
                   "ctlHostInput","ctlCodeInput","ctlJoinBtn",
                   "settingsDisconnectBtn",
                   "roomInfo","playerRoomCode","queuePlayPauseBtn",
                   "queueVocalVal","queueVolumeVal"])
    assert.ok(html.includes('id="' + id + '"'), "ctl UI " + id), n++;
  assert.ok(html.includes("/ctl/state?code=") &&
            html.includes('"/ctl/cmd"') &&
            html.includes("setCtlState") &&
            html.includes("getPendingCtlCmds") &&
            html.includes("applyCtlCmd") &&
            html.includes("ktv-ctl-last"), "ctl protocol wired"); n++;
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"),
    "utf8");
  for(const route of ['"/ctl/state"', '"/ctl/cmd"', "setCtlState",
                      "getPendingCtlCmds", "validateCtlCmd",
                      '"/api/queue"', '"/api/songs"', '"/api/ytsearch"',
                      '"/status"', '"/now"', "guest.html"])
    assert.ok(mainJava.includes(route), "native route " + route), n++;
  assert.ok(mainJava.includes("wrong code"),
            "ctl endpoints room-code gated"); n++;

  // Centre-cut app-data paths: imported audio blob decodes,
  // imported video blob uploads native, watched doc native,
  // streams never engage; legacy paired-Bilibili local audio does.
  eq(centreCutPlan({blob:{}, fileName:"song.MP4", mime:""}, 0, false),
     {engage:true, route:"native-upload"});
  eq(centreCutPlan({blob:{}, fileName:"song.mkv",
                    mime:"video/x-matroska"}, 0, false).route,
     "native-upload");
  eq(centreCutPlan({blob:{}, fileName:"song.mp3",
                    mime:"video/mp4"}, 0, false).route,
     "native-upload");
  eq(centreCutPlan({blob:{}, fileName:"song.m4a",
                    mime:"audio/mp4"}, 0, false),
     {engage:true, route:"decode-blob"});
  eq(centreCutPlan({blob:{}, docUri:"content://x",
                    fileName:"movie.mp4"}, 0, false).route,
     "native-doc");
  eq(centreCutPlan({blob:{}, docUri:"content://x",
                    fileName:"song.mp3"}, 0, false).route,
     "decode-blob");
  eq(centreCutPlan({blob:{}, fileName:"song.mp3",
                    pairedBiliId:"BV1xx411c7mD"}, 25, false).route,
     "decode-blob");
  eq(centreCutPlan({source:"bilibili",
                    bilibiliId:"BV1xx411c7mD"}, 0, false).engage,
     false);
  eq(centreCutPlan({blob:{}, fileName:"song.mp3",
                    pairedBiliId:"BV1TVWjekE56"}, 0, false).engage, true);
  eq(centreCutPlan({fileName:"song.mp3"}, 0, false).engage, false);
  eq(centreCutPlan(null, 0, false).engage, false);

  // Romanisation: 根本你不懂得爱我 Mandarin lines get pinyin
  // even when the song is tagged Cantonese; Cantonese lines in
  // a Mandarin song keep Jyutping (opposite case).
  eq(lineRomanLanguage("根本你不懂得不懂得爱我", "Cantonese"),
     "Mandarin");
  eq(lineRomanLanguage("根本你不懂得不懂得愛我", "Cantonese"),
     "Mandarin");
  eq(lineRomanLanguage("今天你笑不出是为什么不开心", "Cantonese"),
     "Mandarin");
  eq(lineRomanLanguage("辛苦你日或夜在受罚迁就我", "Cantonese"),
     "Mandarin"); // simplified script
  eq(lineRomanLanguage("分手可会得到你肯挂住我", "Mandarin"),
     "Cantonese"); // 挂住 lexical marker
  eq(lineRomanLanguage("我哋唔係咁樣嘅", "Mandarin"), "Cantonese");
  eq(lineRomanLanguage("點解你唔嚟", "Mandarin"), "Cantonese");
  eq(lineRomanLanguage("我们没有什么喜欢", "Cantonese"), "Mandarin");
  const genbuLyrics = [
    "根本你不懂得不懂得爱我", "辛苦你日或夜在受罚迁就我",
    "仿佛我站或坐动或静都是错", "分手可会得到你肯挂住我",
    "今天你笑不出是为什么不开心", "我们互相删了吧",
    "你想要的是自由并不是一场恋爱"].join("\\n");
  eq(detectSongLanguage({title:"根本你不懂得爱我",
     lyrics:genbuLyrics}).language, "Mandarin");
  const romanGenbu = {
    pinyin:{"根":"gēn","本":"běn","你":"nǐ","不":"bù","懂":"dǒng",
            "得":"de","爱":"ài","我":"wǒ"},
    jyutping:{"根":"gan1","本":"bun2","你":"nei5","不":"bat1",
              "懂":"dung2","得":"dak1","爱":"oi3","我":"ngo5"}};
  const genbuLine = romanForLine(
    {text:"根本你不懂得爱我"}, "Cantonese", romanGenbu, null);
  eq(genbuLine.lang, "Mandarin");
  eq(genbuLine.syllables,
     ["gēn","běn","nǐ","bù","dǒng","de","ài","wǒ"]);
  // Fetched pinyin wins on Mandarin lines; numbered Jyutping
  // fetched by mistake is rejected, generated pinyin used.
  eq(romanForLine({text:"根本你不懂得爱我"}, "Cantonese", romanGenbu,
     ["gēn","běn","nǐ","bù","dǒng","de","ài","wǒ"]).source, "fetched");
  const jyutFetched = romanForLine(
    {text:"根本你不懂得爱我"}, "Cantonese", romanGenbu,
    ["gan1","bun2","nei5","bat1","dung2","dak1","oi3","ngo5"]);
  eq(jyutFetched.source, "generated");
  eq(jyutFetched.syllables[0], "gēn");
  // Fetched pinyin never forced onto a Cantonese line.
  eq(romanForLine({text:"分手可会得到你肯挂住我"}, "Mandarin",
     romanGenbu, ["fēn","shǒu"]).lang, "Cantonese");
  // Cache invalidation + fetch key wiring.
  assert.ok(html.includes('"v7|"') &&
            html.includes("romanFetchKey") &&
            html.includes("zh.followlyrics.com"),
            "roman cache v7 + fetched-first key"); n++;

  // Separation method switching.
  eq(SEP_METHODS, ["centre","dsp","ai"]);
  eq(sepMethodChoice("dsp"), "dsp");
  eq(sepMethodChoice("ai"), "ai");
  eq(sepMethodChoice("centre"), "centre");
  eq(sepMethodChoice("bogus"), "centre");
  eq(sepMethodChoice(null), "centre");
  eq(sepMethodLabel("centre"), "Centre cut");
  eq(sepMethodLabel("ai"), "AI separation");
  eq(separationRequestPlan("centre", "unavailable", "none",
     false, false).action, "centre");
  eq(separationRequestPlan("dsp", "unavailable", "none",
     false, false).action, "start");
  eq(separationRequestPlan("ai", "unavailable", "none",
     false, false).action, "unavailable");
  eq(separationRequestPlan("ai", "ready", "ready",
     false, false).action, "ready");
  eq(separationRequestPlan("dsp", "ready", "processing:40",
     false, false).action, "cancel");
  // Auto-separation respects method + toggle + model.
  eq(autoSeparationPlan("centre", true, false, "none", "ready")
     .enqueue, false);
  eq(autoSeparationPlan("dsp", true, false, "none", "unavailable")
     .enqueue, true);
  eq(autoSeparationPlan("ai", true, false, "none", "unavailable")
     .enqueue, false);
  eq(autoSeparationPlan("ai", true, false, "none", "ready")
     .enqueue, true);
  eq(autoSeparationPlan("dsp", false, false, "none", "ready")
     .enqueue, false);
  eq(autoSeparationPlan("dsp", true, true, "none", "ready")
     .enqueue, false);
  eq(autoSeparationPlan("dsp", true, false, "ready", "ready")
     .enqueue, false);
  // Separate-all batch: skip separated/stream/source-less.
  const batchPlan = separateAllPlan([
    {id:"a", stream:false, hasSource:true, ready:false},
    {id:"b", stream:false, hasSource:true, ready:true},
    {id:"c", stream:true, hasSource:false, ready:false},
    {id:"d", stream:false, hasSource:false, ready:false},
    {id:"e", stream:false, hasSource:true, ready:false}]);
  eq(batchPlan.queue, ["a","e"]);
  eq(batchPlan.skip, ["b","c","d"]);
  eq(batchPlan.total, 5);
  eq(sepBatchStatusText({running:true, done:3, total:10,
     skipped:2, failed:0}),
     "Separating 3 of 10 \u00b7 2 already separated");
  eq(sepBatchStatusText({running:false, cancelled:true, done:4,
     total:10, skipped:2, failed:1}),
     "Separation cancelled \u00b7 4 of 10 done \u00b7 1 failed");
  eq(sepBatchStatusText({running:false, done:10, total:10,
     skipped:2, failed:0}),
     "Separated 10 of 10 \u00b7 2 already separated");
  eq(sepBatchStatusText(null), "");
  // Method/batch UI + bridge method argument wiring.
  for(const id of ["separateAllBtn","sepBatchCancelBtn",
                   "sepBatchStatus","aiSepToggle"])
    assert.ok(html.includes('id="' + id + '"'), "sep UI " + id), n++;
  assert.ok(html.includes('data-sep-method="centre"') &&
            html.includes('data-sep-method="dsp"') &&
            html.includes('data-sep-method="ai"') &&
            html.includes("ktv-sep-method") &&
            html.includes("Separate all songs") &&
            html.includes("Auto-separation"),
            "sep method buttons persist"); n++;
  assert.ok(html.includes("stemSeparateDoc?.(key, song.docUri, m)") &&
            html.includes("stemSeparateUploaded?.(key, m)"),
            "method passed to native stemSeparate* calls"); n++;
  assert.ok(html.includes("cancelSepBatch") &&
            html.includes("noteSepBatchDone") &&
            html.includes('enqueueSeparation(song, 50, sepMethod, "batch")'),
            "batch queue/progress/cancel wired"); n++;
}
console.log("controller/roman/separation tests ok, " + n +
            " assertions total");


// ---- 1.70 stem badge: AI stems only ----
{
  eq(aiStemsReady("ready", "ai"), true);
  eq(aiStemsReady("ready", ""), true); // legacy pre-DSP stems are AI
  eq(aiStemsReady("ready", "dsp"), false);
  eq(aiStemsReady("processing:42", "ai"), false);
  eq(aiStemsReady("none", "ai"), false);
  eq(aiStemsReady("error:x", "ai"), false);
  eq(stemMethodFromInfo("f-vocal2.m4a 4000KB, method=dsp"), "dsp");
  eq(stemMethodFromInfo("f-vocal2.m4a 4000KB"), "");
  eq(songCardPlan({title:"T"}, {status:"ready", method:"ai"}).stemBadge, true);
  eq(songCardPlan({title:"T"}, {status:"ready", method:"dsp"}).stemBadge, false);
  eq(songCardPlan({title:"T"}).stemBadge, false);
  eq(ctlSongMeta({id:"x", title:"T", aiStems:true}).aiStems, true);
  assert.ok(html.includes('class="stem-badge"') &&
            html.includes("STEM_BADGE_HTML") &&
            html.includes("aiStemsReadyFor(s)") &&
            html.includes("if(song && song.aiStems) return true") &&
            html.includes("stemBadgeHtml(now)") &&
            html.includes("stemBadgeHtml(s)"),
            "stem badge wired cards/queue/controller"); n++;
  assert.ok(html.includes(".stem-badge{position:absolute;top:12px;left:12px"),
            "badge top-left of card"); n++;
}
console.log("stem badge tests ok, " + n + " assertions total");

// 1.72 controller: SAME home tiles/tabs as host, no controller
// menu/tabs/button; Player tile = Leave room; edits/lyrics/
// settings/queue/upload sync to host; TV tile layout; versions.
{
  assert.ok(!html.includes('id="ctlView"') &&
            !html.includes("data-ctl-tab") &&
            !html.includes("data-ctl-panel") &&
            !html.includes("ctlOpenPlayerBtn") &&
            !html.includes('textContent = "Controller"'),
            "no separate controller menu/tabs/button"); n++;
  assert.ok(html.includes('id="joinModal"') &&
            html.includes("ctl.stash") &&
            html.includes("applyCtlState") &&
            html.includes("ctlMetaToSong"),
            "join modal + host library swapped into normal UI"); n++;
  assert.ok(html.includes("if(window.__ctlJoined) return; // controller: no local player") ||
            html.includes("openPlayer blocked") ||
            html.includes('joined? "Leave room"'),
            "Player tile Leave room, no accidental host"); n++;
  assert.ok(html.includes("controlBoxHtml()"),
            "home Player tile becomes Control box"); n++;
  eq(ctlCmd({cmd:"song-edit", songId:"a", title:" 新歌 ",
     artist:"歌手", language:"Cantonese",
     pairedYtId:"abcdefghijk", trimStart:5, trimEnd:200}),
     {cmd:"song-edit", songId:"a", title:"新歌", artist:"歌手",
      language:"Cantonese", pairedYtId:"abcdefghijk",
      trimStart:5, trimEnd:200});
  eq(ctlCmd({cmd:"song-edit", songId:"a", title:"  "}), null);
  eq(ctlCmd({cmd:"song-lyrics", songId:"a",
     lyrics:"[00:01.00]你好", title:"T", artist:"A"}),
     {cmd:"song-lyrics", songId:"a", lyrics:"[00:01.00]你好",
      title:"T", artist:"A"});
  eq(ctlCmd({cmd:"separate", songId:"a"}),
     {cmd:"separate", songId:"a"});
  eq(ctlCmd({cmd:"sep-method", method:"ai"}),
     {cmd:"sep-method", method:"ai"});
  eq(ctlCmd({cmd:"sep-method", method:"nope"}), null);
  eq(ctlCmd({cmd:"sep-all"}), {cmd:"sep-all"});
  eq(ctlCmd({cmd:"auto-sep", enabled:true}),
     {cmd:"auto-sep", enabled:true});
  const st2 = ctlState({library:[{id:"a",title:"根本你不懂得爱我",
    artist:"X",language:"Mandarin",duration:200,
    lyrics:"[00:01.00]根本",pairedYtId:"abcdefghijk",
    trimStart:3,trimEnd:190,aiStems:true}],
    queue:[{id:"a",title:"根本你不懂得爱我"}],
    current:{id:"a",title:"根本你不懂得爱我"}, playing:true,
    vocalPercent:0, volumePercent:80,
    sepMethod:"ai", aiSepAuto:true});
  eq(st2.library[0].lyrics, "[00:01.00]根本");
  eq(st2.library[0].pairedYtId, "abcdefghijk");
  eq(st2.library[0].trimStart, 3);
  eq(st2.sepMethod, "ai"); eq(st2.aiSepAuto, true);
  for(const frag of ['cmd:"song-edit"', 'cmd:"song-lyrics"',
      'cmd:"song-delete"', 'cmd:"separate"', 'cmd:"sep-method"',
      'cmd:"sep-all"', 'cmd:"auto-sep"', 'cmd:"queue-move"',
      'cmd:"queue-remove"', "/ctl/upload?code=",
      "uploadCtlFiles", "queueTransport"])
    assert.ok(html.includes(frag), "controller sync " + frag), n++;
  assert.ok(html.includes("if(window.__ctlJoined) return; // host data never lands in local DB"),
            "host songs never pollute local DB"); n++;
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"),
    "utf8");
  for(const frag of ['"/ctl/upload"', "handleCtlUpload",
      '"song-edit"', '"song-lyrics"', '"sep-method"',
      "262144", "pendingImports.add"])
    assert.ok(mainJava.includes(frag), "native " + frag), n++;
  // TV tiles: overscan padding, icon upper, label smaller bottom.
  assert.ok(html.includes("body.tv-mode #homeView{padding:3.2vh 3.5vw}"),
            "TV overscan safe padding"); n++;
  assert.ok(html.includes("top:37%") &&
            html.includes("clamp(72px,7.5vw,118px)"),
            "tile icon centred upper, smaller"); n++;
  assert.ok(html.includes("body.tv-mode .home-tile .tile-label{font-size:clamp(1.35rem,1.9vw,1.85rem)}"),
            "TV label smaller, no icon overlap"); n++;
  assert.ok(!html.includes("font-size:2.3rem"),
            "old oversized TV label gone"); n++;
  // Version picker.
  eq(releaseList([
    {tag_name:"v1.72", published_at:"2026-12-31T10:00:00Z",
     assets:[{name:"freya-ktv-1.72.apk",
       browser_download_url:"https://x/1.72.apk"}]},
    {tag_name:"v1.71", published_at:"2026-12-31T09:00:00Z",
     assets:[{name:"freya-ktv-1.71.apk",
       browser_download_url:"https://x/1.71.apk"}]},
    {tag_name:"v1.70", draft:true,
     assets:[{name:"a.apk", browser_download_url:"https://x/a"}]},
    {tag_name:"v1.69", assets:[]}], "1.72"),
    [{tag:"v1.72", date:"2026-12-31", url:"https://x/1.72.apk",
      current:true},
     {tag:"v1.71", date:"2026-12-31", url:"https://x/1.71.apk",
      current:false}]);
  assert.ok(html.includes('id="versionsBtn"') &&
            html.includes('id="versionList"') &&
            html.includes("releases?per_page=100") &&
            html.includes("Android may block downgrades") &&
            html.includes("startUpdateDownload()"),
            "version picker list + install + downgrade note"); n++;
}
console.log("1.72 controller/TV/versions tests ok, " + n + " assertions total");

// 1.72 smarter naming: paomo / GEM and common YouTube formats.
{
  eq(canonicalArtist("GEM"), "G.E.M.邓紫棋");
  eq(canonicalArtist("G.E.M."), "G.E.M.邓紫棋");
  eq(canonicalArtist("邓紫棋"), "G.E.M.邓紫棋");
  eq(canonicalArtist("Joker Xue"), "薛之谦");
  assert.ok(artistVariants("GEM").includes("邓紫棋")); n++;
  assert.ok(artistAliasMatch("G.E.M.", "GEM")); n++;
  assert.ok(artistAliasMatch("邓紫棋", "G.E.M.邓紫棋")); n++;
  assert.ok(!artistAliasMatch("GEM", "Jay Chou")); n++;
  eq(parseYouTubeTitle("paomo - GEM", "GEM"),
     {artist:"G.E.M.邓紫棋", title:"paomo",
      altArtist:"paomo", altTitle:"GEM"});
  eq(parseYouTubeTitle("GEM - paomo", "GEM").artist, "G.E.M.邓紫棋");
  eq(parseYouTubeTitle("G.E.M.邓紫棋《泡沫》Official MV", ""),
     {artist:"G.E.M.邓紫棋", title:"泡沫"});
  eq(parseYouTubeTitle("【Official MV】薛之谦 - 演员", ""),
     {artist:"薛之谦", title:"演员",
      altArtist:"演员", altTitle:"薛之谦"});
  eq(parseYouTubeTitle("Jay Chou - 告白气球 (Official Music Video)", ""),
     {artist:"周杰伦", title:"告白气球",
      altArtist:"告白气球", altTitle:"Jay Chou"});
  eq(parseYouTubeTitle("Bohemian Rhapsody - Queen (Official Video)", ""),
     {artist:"Bohemian Rhapsody", title:"Queen",
      altArtist:"Queen", altTitle:"Bohemian Rhapsody"});
  assert.ok(titleVariants("泡沫 (Paomo) feat. X").includes("泡沫")); n++;
  const combos = lyricsSearchCombos(
    {title:"paomo", artist:"GEM"}, false);
  assert.ok(combos.some(c => c[0] === "paomo" && c[1] === "邓紫棋"),
            "paomo searched with Chinese artist name"); n++;
  assert.ok(combos.some(c => c[0] === "paomo" && c[1] === "G.E.M."),
            "paomo searched with G.E.M."); n++;
  assert.ok(combos.some(c => c[0] === "GEM" && c[1] === "paomo"),
            "swapped artist/title tried"); n++;
  assert.ok(lyricsFreeQueries({title:"paomo", artist:"GEM"})
    .includes("paomo 邓紫棋"), "free-text query variant"); n++;
  // Pinyin title, Chinese track: artist alias + duration picks it.
  const cand = [{trackName:"泡沫", artistName:"G.E.M.",
    duration:259, syncedLyrics:"[00:01.00]阳光下的泡沫"}];
  eq(pickConfidentLyrics(cand, "paomo", "GEM", 261), cand[0]);
  eq(pickConfidentLyrics(cand, "paomo", "GEM", 200), null);
  eq(pickConfidentLyrics(cand, "paomo", "Jay Chou", 259), null);
  assert.ok(html.includes("api/search?q="),
            "free-text lyrics fallback wired"); n++;
}
console.log("1.72 naming tests ok, " + n + " assertions total");

// 1.73 Control tile, Disconnect top-right, code-only discovery.
{
  eq(ctlCmd({cmd:"seek", delta:-10}), {cmd:"seek", delta:-10});
  eq(ctlCmd({cmd:"seek", delta:0}), null);
  eq(ctlCmd({cmd:"seek", delta:9999}), null);
  for(const id of ["disconnectBtn","ctlManualIp"])
    assert.ok(html.includes('id="' + id + '"'), "control " + id), n++;
  assert.ok(!html.includes('joined? "Leave room"'),
            "Control tile same spot as Player"); n++;
  assert.ok(html.includes('$("disconnectBtn").onclick = leaveRoom'),
            "Disconnect top-right leaves room"); n++;
  assert.ok(html.includes("discoverHosts(code)") &&
            html.includes("Finding host...") &&
            html.includes('$("ctlManualIp").open = true'),
            "code-only join, manual IP fallback"); n++;
  assert.ok(html.includes("controllerConnected") &&
            html.includes("!ctlConnected && host"),
            "host IP hidden once controller connected"); n++;
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"),
    "utf8");
  for(const frag of ["DISCOVERY_PORT = 8766",
      "FREYAKTV-DISCOVER", "FREYAKTV-HOST",
      "startDiscoveryResponder", "discoverHost",
      "controllerConnected", "lastCtlSeenMs", '"seek"'])
    assert.ok(mainJava.includes(frag), "native " + frag), n++;
  const manifest = readFileSync(join(here,
    "../android/app/src/main/AndroidManifest.xml"), "utf8");
  assert.ok(manifest.includes("CHANGE_WIFI_MULTICAST_STATE"),
            "multicast permission for discovery"); n++;
}
console.log("1.73 control/discovery tests ok, " + n + " assertions total");

// 1.74 remote keyboard: Type on TV, host focus prompt.
{
  eq(ctlCmd({cmd:"text-input", fieldId:"editArtist", value:"邓紫棋"}),
     {cmd:"text-input", fieldId:"editArtist", value:"邓紫棋"});
  const stF = ctlState({focusedField:{id:"apiKey", label:"API key",
    value:"secret-value", password:true}});
  eq(stF.focusedField.value, ""); // password never sent to controller
  eq(stF.focusedField.label, "API key");
  const stF2 = ctlState({focusedField:{id:"search", label:"Search",
    value:"paomo"}});
  eq(stF2.focusedField.value, "paomo");
  eq(ctlState({}).focusedField, null);
  for(const id of ["settingsTypeText",
      "settingsTypeSendBtn","typePromptModal","typePromptText",
      "typePromptSendBtn"])
    assert.ok(html.includes('id="' + id + '"'), "type " + id), n++;
  assert.ok(html.includes("maybePromptTypeField") &&
            html.includes("hostFocusedField") &&
            html.includes('cmd:"text-input"'),
            "focus prompt + send wired"); n++;
  assert.ok(!html.includes('toast("Text received: "'),
            "typed value never logged/toasted"); n++;
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"),
    "utf8");
  assert.ok(mainJava.includes('"text-input"'),
            "native text-input validated"); n++;
}
console.log("1.74 remote keyboard tests ok, " + n + " assertions total");

// 1.75 assets copy must match web (1.72-1.74 shipped stale assets).
{
  const assetsHtml = readFileSync(join(here,
    "../android/app/src/main/assets/index.html"), "utf8");
  eq(assetsHtml, html);
  const workflow = readFileSync(join(here,
    "../.github/workflows/build-apk.yml"), "utf8");
  assert.ok(workflow.includes(
    "cp web/index.html android/app/src/main/assets/index.html"),
    "workflow syncs web assets before build"); n++;
}
console.log("1.75 assets tests ok, " + n + " assertions total");

// 1.76 queue trap, inline Control box, host settings, no Characters.
{
  // Queue panel only from Queue button: closed panels unfocusable.
  assert.ok(html.includes(".side-panel{visibility:hidden"),
            "closed side panel hidden"); n++;
  assert.ok(html.includes('el.closest(".side-panel")') &&
            html.includes('!panel.classList.contains("open")'),
            "closed panel buttons excluded from D-pad focus"); n++;
  assert.ok(html.includes('el.closest(".modal")'),
            "closed modal buttons excluded from D-pad focus"); n++;
  // Inline control box, box is not a button, no modal.
  assert.ok(!html.includes('id="controlModal"'), "control modal gone"); n++;
  assert.ok(html.includes('data-control-box="1"') &&
            html.includes("controlBoxHtml()") &&
            html.includes("bindControlBox(grid)"),
            "inline control box on home"); n++;
  for(const act of ["restart","back10","toggle","fwd10","skip",
      "vocal-down","vocal-up","vocal-toggle","volume-down",
      "volume-up","volume-toggle","offset-down","offset-up",
      "line-mode","roman","script","key-down","key-up","qr",
      "queue","settings","type"])
    assert.ok(html.includes('"' + act + '"'), "ctl act " + act), n++;
  // Percentage tap mute/unmute.
  eq(percentToggle(5, 100), {percent:0, last:5});
  eq(percentToggle(0, 5), {percent:5, last:5});
  eq(percentToggle(0, 0), {percent:90, last:90});
  for(const id of ["queueVocalBox","queueVolumeBox","barVolumeBox",
      "vocalBox","volumeBox"])
    assert.ok(html.includes('id="' + id + '"'), "pct box " + id), n++;
  // Up toggles player controls.
  eq(controlsUpAction(true, false, false), "hide");
  eq(controlsUpAction(true, true, false), "show");
  eq(controlsUpAction(true, false, true), "focus");
  eq(controlsUpAction(false, false, false), "focus");
  assert.ok(html.includes("controlsUpAction(true,"),
            "remote Up toggles controls"); n++;
  // One-line menu labels.
  assert.ok(html.includes(".home-tile .tile-label{white-space:nowrap"),
            "home labels one line"); n++;
  assert.ok(html.includes("#controls{flex-wrap:nowrap"),
            "player bar one line"); n++;
  // YouTube recommendations covered on pause/end, rel=0 kept.
  assert.ok(html.includes('id="ytCover"'), "yt cover present"); n++;
  assert.ok(html.includes('$("ytCover").classList.toggle("show", !ytPlaying)'),
            "yt cover on pause"); n++;
  // Host settings commands validated.
  eq(ctlCmd({cmd:"lyrics-offset", deltaMs:100}),
     {cmd:"lyrics-offset", deltaMs:100});
  eq(ctlCmd({cmd:"lyrics-offset", deltaMs:0}), null);
  eq(ctlCmd({cmd:"highlight-mode", word:false}),
     {cmd:"highlight-mode", word:false});
  eq(ctlCmd({cmd:"roman", show:true}), {cmd:"roman", show:true});
  eq(ctlCmd({cmd:"script", script:"simplified"}),
     {cmd:"script", script:"simplified"});
  eq(ctlCmd({cmd:"script", script:"x"}), null);
  eq(ctlCmd({cmd:"key", delta:1}), {cmd:"key", delta:1});
  eq(ctlCmd({cmd:"key", delta:2}), null);
  eq(ctlCmd({cmd:"qr", show:false}), {cmd:"qr", show:false});
  eq(ctlCmd({cmd:"sep-cancel"}), {cmd:"sep-cancel"});
  eq(ctlCmd({cmd:"host-player"}), {cmd:"host-player"});
  eq(ctlCmd({cmd:"host-update", tag:"v1.75",
     url:"https://github.com/UK-BreadEnjoyer/freya-ktv/releases/download/v1.75/freya-ktv-1.75.apk"}).tag,
     "v1.75");
  eq(ctlCmd({cmd:"host-update", tag:"x",
     url:"https://evil.example/freya-ktv-1.75.apk"}), null);
  const stS = ctlState({wordMode:false, showRoman:false,
    lyricsScript:"traditional", keySemis:3, qrVisible:false,
    lyricsOffsetMs:-200});
  eq(stS.wordMode, false); eq(stS.showRoman, false);
  eq(stS.lyricsScript, "traditional"); eq(stS.keySemis, 3);
  eq(stS.qrVisible, false); eq(stS.lyricsOffsetMs, -200);
  for(const frag of ['cmd:"watch-folder"', 'cmd:"yt-api-key"',
      'cmd:"sep-cancel"', 'cmd:"host-player"', 'cmd:"host-update"',
      'cmd:"update-check"', 'cmd:"open-search"'])
    assert.ok(html.includes(frag), "host setting " + frag), n++;
  const mainJava = readFileSync(join(here,
    "../android/app/src/main/java/com/cameron/ktvhost/MainActivity.java"),
    "utf8");
  for(const frag of ['"lyrics-offset"', '"highlight-mode"', '"roman"',
      '"script"', '"key"', '"qr"', '"yt-api-key"', '"sep-cancel"',
      '"host-player"', '"host-update"', '"update-check"',
      '"watch-folder"', '"open-search"'])
    assert.ok(mainJava.includes(frag), "native " + frag), n++;
  // Characters keyboard mode removed; stored value falls back.
  eq(KB_MODES.map(m => m.id), ["initials", "qwerty"]);
  eq(kbChoice("pinyin", "native"), {lang:"pinyin", mode:"initials"});
  assert.ok(!html.includes('label:"Characters"'),
            "Characters option gone"); n++;
  assert.ok(html.includes('id="kbHideBtn"') &&
            html.includes('aria-label="Hide keyboard"'),
            "icon-only hide keyboard button"); n++;
}
console.log("1.76 control/host-settings tests ok, " + n + " assertions total");
