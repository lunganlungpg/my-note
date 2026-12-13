<h1 align="center">✍️ LiveMaths Note</h1>

<p align="center"><b>Write maths by hand. Draw an equals sign. Watch the answer appear in your own notebook.</b></p>

<p align="center">
  <a href="https://github.com/lunganlungpg/my-note/releases/latest"><img src="https://img.shields.io/github/v/release/lunganlungpg/my-note?label=APK&color=2E7D32" alt="Latest APK release" /></a>
  <a href="https://github.com/lunganlungpg/my-note/actions/workflows/ci.yml"><img src="https://github.com/lunganlungpg/my-note/actions/workflows/ci.yml/badge.svg" alt="CI status" /></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose" />
</p>

LiveMaths Note is an Android notebook for handwritten mathematics, with on-page math solving and an optional AI Studio for chat, image tools, and research.

```text
   2 + 3 =  5          d/dx x² + 2 =  2x          | A | =  -2
   ‾‾‾‾‾‾‾‾‾‾          ‾‾‾‾‾‾‾‾‾‾‾‾‾‾‾‾‾          ‾‾‾‾‾‾‾‾‾‾
   your ink   the app's ink, right next to it, in your notebook
```

## At a glance

- **Write and organize:** draw with a finger or stylus, keep notes in searchable multi-page notebooks, and use pen, highlighter, eraser, lasso, undo, and redo tools. Palm rejection lets you rest your hand on the screen while writing with a stylus.
- **Daily notes and calendar:** open today's note in one tap, browse notes by date on a month calendar, and keep a writing streak.
- **Work through math:** automatically detect handwritten equations and place solutions on the page. Supports vertical equals signs and column-style working.
- **Graph and convert:** plot equations (including ones taken from your handwriting) in the graphing calculator, and convert units and currencies with live exchange rates that keep working offline from a cache.
- **Make it yours:** choose paper styles and add calligraphy using built-in or custom handwriting fonts.
- **Use AI when you need it:** open Chat, Image Studio, or Deep Research. Connect a provider API key in Settings; supported providers include Gemini, Groq, OpenRouter, OpenAI, Claude, and Grok.
- **Take your work with you:** export the current page or a whole notebook as a PDF, preserving handwriting and page layout.
- **Keep notes on-device:** notebooks are stored locally. Internet access and a provider API key are needed for online AI features; provider usage charges may apply.

## Try these in your first five minutes

0. **Paste an AI provider key in Settings.** On-page solving sends the handwriting near an equals sign to your chosen model to read and solve it. The notebook, calendar, graphing and converter all work without one.
1. **Write `12 × 7 =`** with your finger and pause. The answer lands next to the equals sign.
2. **Draw a 2 × 2 matrix in brackets** and call it `A`, then write `|A| =` underneath to get the determinant.
3. **Open the graphing calculator and type `y = x^(1/3)`.** Cube roots of negative numbers are real, so you get the full S-shaped curve, not half of one. Then try `x^2 + y^2 = 9` for a circle, or `y = a·sin(kx)` and drag the `a` and `k` sliders.
4. **Convert `350 °F` to °C** before your oven ruins dinner, or check today's currency rates (they keep working offline from the last download).
5. **Tap today's date** on the calendar to start a daily note and begin a writing streak. Don't break it.
6. **Export the page as a PDF** and hand in homework that still looks handwritten, because it is.

## Under the hood

| Piece | What it does |
|---|---|
| `math/EqualsSignDetector.kt`, `StrokeClusterer.kt` | Finds the equals signs in your strokes (horizontal or vertical) and groups the ink that belongs to each equation |
| `graphing/MathExpressionEvaluator.kt` | A hand-written recursive-descent parser: implicit multiplication (`2x`, `(x+1)(x-1)`), `|x|`, `√`, `π`, LaTeX fractions, implicit curves and live parameters |
| `converter/` | Unit conversion engine plus a cached currency-rate repository |
| `ai/` | Multi-provider REST clients with automatic failover between your configured models |
| `export/NotePdfExporter.kt` | Renders pages, ink and layout into a PDF |
| `data/local/` | Room database: notebooks stay on your device |

Unit and Robolectric tests live in [`app/src/test`](app/src/test/java/com/example) and run on every push in [CI](.github/workflows/ci.yml), which also builds a debug APK. Pushing a `v*` tag builds the release APK and attaches it to a GitHub release.

## Download

Get the **LiveMaths Note 7.0.1 APK** from the [v7.0.1 release](https://github.com/lunganlungpg/my-note/releases/tag/v7.0.1). Download `app-release.apk` for normal installation. Android may ask you to allow installation from your browser or file manager.

**Requirements:** Android 7.0 (API 24) or newer. AI features require an internet connection and your own API key.

## Build from source

Open this project in [Android Studio](https://developer.android.com/studio), allow Gradle sync to finish, then build and run the `app` configuration on an Android device or emulator. Keep API keys out of source control; use the repository's `.env.example` as a reference for local configuration.
