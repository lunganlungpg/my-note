<p align="center"><img src="docs/images/banner.svg" alt="LiveMaths Note: 7 × 8 = is answered with 56, Pythagoras theorem = with its statement and proof" width="100%"></p>

<p align="center">
  <a href="https://github.com/lunganlungpg/my-note/releases/latest"><img src="https://img.shields.io/github/v/release/lunganlungpg/my-note?label=APK&color=2356D8" alt="Latest release"></a>
  <a href="https://github.com/lunganlungpg/my-note/actions/workflows/ci.yml"><img src="https://github.com/lunganlungpg/my-note/actions/workflows/ci.yml/badge.svg" alt="Tests"></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0 or later">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
</p>

**LiveMaths Note is an Android notebook that answers your handwriting.** Write with your finger or a pen and end the line with `=`:

| You write | The app writes |
|---|---|
| `7 × 8 =`, `x² − 5x + 6 = 0`, a matrix, an integral | the result beside it, checked by the phone where that is possible |
| `Pythagoras theorem =`, `Newton's second law =` | the statement and the proof below it, on the lines of the paper |
| `photosynthesis =`, `capital of France =`, any other question | an explanation, or a short answer |

**[Download the APK](https://github.com/lunganlungpg/my-note/releases/latest)** · [What's new](CHANGELOG.md) · [How the maths works](docs/mathematics.md)

<p align="center">
  <img src="docs/images/page.png" width="24%" alt="A page of handwritten sums with their answers in blue">
  <img src="docs/images/theorem.png" width="24%" alt="Pythagoras theorem = with its statement and proof written below">
  <img src="docs/images/notes.png" width="24%" alt="All notes as sheets of paper; a pinned one is held by a paper clip">
  <img src="docs/images/maths.png" width="24%" alt="The calculator below the page, with an exact fraction as the result">
</p>
<p align="center"><img src="docs/images/tablet.png" width="97%" alt="On a tablet the pens lie at the top and the maths tools open beside the page"></p>

## What it does

| | |
|---|---|
| **Answers in place** | The app finds your equals sign, reads the line and writes the answer in blue. Whatever the phone can work out itself is checked there, and a wrong result is corrected. |
| **Any subject** | Theorems with proofs, laws, definitions, facts. Tap an explanation to make it shorter or longer, change it or remove it. |
| **Like paper** | Squared, dotted, lined or plain sheets, pens you pick up, and almost no colours but your own. The page fills the screen, and the tools step aside when the pen comes near. |
| **Fits every screen** | Phones upright or sideways, tablets, foldables, split screen, large text, light and dark. |
| **Maths without internet** | Exact calculator, equations with their working, graphs, derivatives and integrals, matrices, statistics, unit conversion. |
| **Notes you can't lose** | Saved while you write, undo for everything, 30 days in *Recently deleted*, backups to one file, PDF export. |
| **An assistant, if you want one** | Ask about the page you have open or anything else, get diagrams, or a short report with its sources. |

## Install

1. On your phone, open the [latest release](https://github.com/lunganlungpg/my-note/releases/latest) and tap **LiveMathsNote-….apk**.
2. Android asks whether your browser may install apps. Allow it, then tap **Install**. Google may offer to scan the app first, because it doesn't come from the Play Store.
3. Open the app, tap **Add a free key** and follow the three steps. Reading handwriting needs a key from an AI service; Google's is free.

> [!NOTE]
> An AI can be wrong. The phone recomputes sums, equations and matrices it understands, but it can't check a proof or a fact. Treat those as a good first draft.

> [!IMPORTANT]
> **Coming from version 7 or older?** Version 8 installs beside the old app. It can't open the old notes, so save the ones you want as PDF in the old app before you uninstall it. From version 8 on, updates install over each other and keep your notes.

| Needs internet and a key | Works anywhere |
|---|---|
| Reading handwriting, the assistant | Writing, notes, calendar, all maths tools, PDF, backups |

**Privacy.** Notes stay on your phone. When you ask for an answer, a picture of that line and the writing around it goes to the AI service you chose, and nowhere else. Keys are encrypted with the phone's own key store. There are no ads and no tracking.

## How an answer appears

```mermaid
flowchart LR
    pen([Pen or finger]) --> ink[Strokes]
    ink --> eq{Is this an<br/>equals sign?}
    eq -- no --> page[(Page)]
    eq -- yes --> group[Collect the ink<br/>that belongs to it]
    group --> picture[Small picture]
    picture --> ai[[AI model reads it]]
    ai -- words --> explain[[A stronger model writes<br/>statement, proof, explanation]]
    explain --> place[Find free space<br/>below the line]
    place --> page
    ai -- maths --> check{Can the phone<br/>recompute it?}
    check -- yes --> fix[Tick it or correct it]
    check -- no --> show[Show it as a suggestion]
    fix --> page
    show --> page
```

Finding the equals sign is plain geometry and happens on the phone. With $u$ the size of a density-independent pixel at the current zoom, two nearly straight strokes with lengths $L_1, L_2$, directions $\theta_1, \theta_2$, distance $g$ across and shift $s$ along them count as an equals sign when

$$
|\theta_1-\theta_2|\le 26^\circ,\qquad \frac{\min(L_1,L_2)}{\max(L_1,L_2)}\ge 0.3,\qquad 2.4\,u\le g\le\max(1.25\,L_{\max},\,20\,u),\qquad s\le\max(0.76\,L_{\max},\,10\,u)
$$

and nothing crosses or joins them, which rules out `+`, `≠`, `F`, `E`, table lines and double underlines. The [maths notes](docs/mathematics.md) cover this, the exact arithmetic, numerical integration, root finding and the statistics.

## For developers

```bash
git clone https://github.com/lunganlungpg/my-note.git && cd my-note
keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

You need JDK 21 and the Android SDK (platform 36); [Android Studio](https://developer.android.com/studio) brings both. All library versions are pinned in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

| Read | About |
|---|---|
| [docs/architecture.md](docs/architecture.md) | How the code is organised |
| [docs/mathematics.md](docs/mathematics.md) | Methods, assumptions and limits |
| [docs/testing.md](docs/testing.md) | Unit tests, and the app used on real Android systems |
| [signing/README.md](signing/README.md) | Publishing a new version |

## Licence

This repository has no licence file yet, so all rights are reserved. The bundled fonts are under the [SIL Open Font License](docs/font-licences.md) and the icons under the MIT License.
