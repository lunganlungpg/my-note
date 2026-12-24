# Testing

## Unit tests

```bash
./gradlew :app:testDebugUnitTest
```

They run on every push and need no phone. The maths tests check properties rather than examples where they can:

| Area | What must hold |
|---|---|
| Calculus | derivatives agree with the slope of the function; differentiating an antiderivative gives the function back; known integrals, also with infinite limits |
| Algebra | roots of random polynomials really are roots; matrix rules such as $AA^{-1}=I$ and $\det(AB)=\det A\det B$ hold for random matrices |
| Statistics | tests and tail areas match SciPy; tail areas stay between 0 and 1 and never increase |
| Units | every conversion can be undone |
| Handwriting | look-alikes of an equals sign are left alone; neighbouring lines stay apart; the eraser cuts exactly under its path |
| Storage | notes of older versions open, a full disk loses nothing, a page never overwrites another, backups come back complete |
| AI | each service gets the request it expects; busy, removed and refused models are handled; nothing that costs money is used unasked |
| Explanations | they stand on the lines of the paper, inside the page, and never over anything that is already written |
| Screens | every tool is inside the window and big enough to tap on seven window sizes |
| Whole app | opens and goes everywhere on five window sizes, in the dark and with large text |

The last one, `WholeAppTest`, also draws every place it visits into `app/build/looks`, with notes from [`qa/samples.py`](../qa/samples.py). That is the quickest way to see a change in the design.

## On real Android systems

[`qa/walkthrough.py`](../qa/walkthrough.py) uses the app through `adb` like a person: it writes sums with its finger, rubs them out, types, turns the phone, saves files, kills the app in the middle of things, and taps at random thousands of times. Every step is checked and photographed. A small [stand-in server](../qa/fake_ai.py) plays the AI service, so no key is needed.

The [Emulator QA](../.github/workflows/emulator-qa.yml) workflow runs it on Android 7, 10, 14 and 16. Start it by hand, or put `[emulator]` in a commit message. To run it on your own emulator:

```bash
pip install -r qa/requirements.txt
./gradlew :app:assembleQa && adb install app/build/outputs/apk/qa/app-qa.apk
cd qa && python walkthrough.py            # or only some parts: python walkthrough.py solving looks
```

| Part | What it does |
|---|---|
| `first_use` | a new user, a wrong key, a good key |
| `solving` | answers, corrections, a theorem with its proof, a busy model, undo, rubbing out |
| `tools` | pens, typed text, selecting, pages |
| `maths` | every offline tool and the graph |
| `other_screens` | library, search, trash, calendar, assistant |
| `drawing` | highlighter, calligraphy pen, zoom, paper, drawing a font |
| `files` | PDF and backup through Android's own dialogs, and restoring |
| `looks`, `sizes` | dark, sideways, large text; small phone, tablet, foldable, split screen |
| `motion` | short films of everything that moves |
| `pictures` | the screenshots in the README, framed by [`docs/images/pictures.py`](images/pictures.py) |
| `safety` | killing the app, a page with 1,500 strokes, time per frame |
| `monkey` | 10,500 random actions |

The `qa` build is the release build, shrunk in the same way, with a switch for the stand-in server. The release itself has no such switch.
