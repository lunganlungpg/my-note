# How the code is organised

One Android module, Kotlin and Jetpack Compose. The page itself is a classic `View`, because ink has to appear while the finger is still moving.

```mermaid
flowchart TB
    subgraph Screens["ui"]
        canvas[canvas<br/>page, toolbars, panels]
        maths[maths<br/>calculator, equations, …]
        library[library, calendar, settings, aistudio]
    end
    vm[viewmodel<br/>what is on the page, undo, solving]
    subgraph Pure["No Android needed"]
        geometry[math<br/>equals signs, grouping, eraser, shapes]
        engine[maths<br/>algebra, calculus, statistics]
        graph[graphing<br/>parser, curves]
    end
    ai[ai<br/>providers, fallback, checking]
    data[data<br/>database, save queue, backup]
    render[render<br/>ink, answers, paper]
    canvas --> vm
    library --> vm
    maths --> engine
    vm --> geometry
    vm --> ai
    vm --> data
    ai --> engine
    canvas --> render
    data --> db[(Room<br/>SQLite)]
    ai --> net((AI service))
```

| Package | What to find there |
|---|---|
| `math` | From strokes to equations: `EqualsSignDetector`, `StrokeClusterer`, `StrokeEraser`, `ShapeSnapper` |
| `maths` | The offline maths engine. `AnswerCheck` compares AI answers with it |
| `graphing` | `MathExpressionEvaluator` parses every formula in the app; the rest draws curves |
| `ai` | `AiCatalogue` knows the models, `AiRouter` picks the next one when a model is busy, `AiClient` talks to the services |
| `data` | `AppDatabase` and its migrations, `InkCodec` (binary ink), `PageSaveQueue`, `NoteBackup` |
| `render` | `InkTileCache` keeps drawn ink as tiles, so a page with 1,500 strokes scrolls like an empty one |
| `ui/canvas` | `InkCanvasView` handles touch; `CanvasScreen` arranges toolbars and panels for the window size |

## Rules that keep notes safe

1. **Every change goes through `PageSaveQueue`.** It stores pages in the background, in order, in a scope that outlives the screen.
2. **A page never takes another page's place.** New pages go to the end; `applyPageOrder` moves them.
3. **Unreadable data is kept.** A damaged page is copied to a recovery folder before anything is written over it.
4. **Notes are never replaced by older ones.** Restoring a backup adds what is missing and updates only what is older.
