# Changelog

Versions follow [Semantic Versioning](https://semver.org).

## 8.0.0 – 24 December 2026

A rebuild of the whole app around two ideas: the page gets the screen, and no note is ever lost.

> [!IMPORTANT]
> Version 8 installs **beside** version 7 and can't open its notes. Older versions were each signed with a different key that no longer exists, so none of them can be updated. Save old notes as PDF in the old app before you uninstall it. From now on there is one permanent key, and updates keep your notes.

### New

- **The page fills the screen**, also around the camera. Toolbars float, step aside when the pen comes near, and hide completely with one tap.
- **Fits every screen:** phones upright and sideways, tablets, foldables, split screen, very large text, light and dark.
- **Answers are checked on the phone.** Sums and equations are recomputed; right ones get a tick, wrong ones are corrected.
- **Maths tools without internet:** exact fractions and roots, equations with their working, derivatives and integrals, matrices with eigenvalues, statistics with tests, units.
- **Recently deleted** keeps notes for 30 days, and pages can be brought back too.
- **Backups:** all notes in one file, to keep or to move to another phone.
- **Search** looks inside typed text and answers, not only titles.
- **Typed text** can be placed, moved, resized and changed. Written shapes straighten when you hold still.
- **Step-by-step help** for getting a free AI key. If a model is busy, the next free one takes over; nothing that costs money is used unasked.
- Keyboard shortcuts for tablets and Chromebooks, screen reader support, and a new icon.

### Fixed

- A page with about 1,000 strokes opened empty, and the library crashed with it.
- The last strokes before leaving the app could be lost, and a page that couldn't be read was saved over as an empty one.
- Digits such as `11`, letters such as `F`, tables and underlines were taken for equals signs, each costing an AI request.
- Quick strokes and taps were ignored on some screens, as if they were the palm of a hand.
- A fast swipe with the eraser skipped strokes.
- An answer that arrived after its note was deleted crashed the app. Others stayed on "solving" for ever.
- Answers moved to the wrong place after turning the phone.
- Several built-in AI models no longer existed, web research always came back empty, and the "free" setting could switch to a model that costs money.
- Exchange rates of any age were shown as live.
- Status icons were invisible in dark mode, graphs were drawn over their own title, tools were cut off on small phones, and barely any page was left with the phone held sideways.
- The app kept redrawing while nothing happened, which used battery.

### Changed

- The app has its own ID, `io.github.lunganlungpg.livemaths`.
- One APK per release, about a sixth of its former size.
- Releases are tested on Android 7, 10, 14 and 16 before they are published.

## 7.0.2 and older

See the [release page](https://github.com/lunganlungpg/my-note/releases).
