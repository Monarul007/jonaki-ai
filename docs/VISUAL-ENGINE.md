# Visual learning engine (Library explainer)

How "Explain" (বুঝিয়ে দাও) turns any topic into a lesson the student can see and do things with.
It works for every book, every topic, and questions that are in no book.

## Two layers

| Layer | Who decides what is shown | Covers | Where |
|---|---|---|---|
| **Interactive blocks** | The AI model, for any topic, on demand | Every subject, every topic, out-of-book questions | `lesson/Interactives.kt`, `lesson/Formula.kt`, `InteractiveParts.kt`, `visual/simulation/ParticleBox.kt` |
| **Verified scenes** | Hand-made JSON, checked by people | A few topics that need real physics (exact numbers) | `assets/visual/scenes/*.json`, `visual/` (DSL, compiler, simulations) |

The first layer is the main one. The second is a bonus: when a topic's section number matches a scene's
`anchors`, that scene is added to the lesson as well. No topic depends on it.

## Interactive blocks

The model never writes code. It writes one tagged line per block. The app reads the line, checks it,
and draws the interaction. A line that does not add up is refused. What still makes sense is kept
(a formula as text, steps as a flow); the rest is left out. Nothing wrong is ever shown.

| Tag | The student… | Line the model writes |
|---|---|---|
| `TRY` | moves sliders and sees the answer and a graph change | `TRY: a = F / m \| F = 10 (0 to 50) N \| m = 2 (1 to 10) kg \| m/s^2` |
| `PARTICLES` | switches states and changes particle speed | `PARTICLES: A = packed slow \| B = loose medium \| C = free fast` |
| `ORDER` | taps steps in the right order (shown shuffled) | `ORDER: first -> second -> third -> fourth` |
| `MATCH` | matches each left item to its pair | `MATCH: thing = its pair \| thing = its pair \| thing = its pair` |
| `SORT` | puts each item into its group | `SORT: group: item, item \| group: item, item` |
| `BARS` | compares real numbers as growing bars | `BARS: label = 2200 km \| label = 205 km` |
| `PICK`, `RINGS` | (older) taps examples / sees dots on rings | see `LessonPrompts.FORMAT` |

Plain blocks (`SAY`, `POINT`, `TABLE`, `STEP`, `FLOW`, `REMEMBER`, `QUIZ`) are still there.

### Checks (in `Interactives`)

- **TRY.** The formula is parsed by the app's own arithmetic reader (`Formula`): numbers, names,
  `+ − × ÷ ^`, brackets, and `sqrt sin cos tan log ln exp abs`. Angles are in degrees. Nothing in it can
  run code. Every name the formula uses must have its own slider, and there are at most 3 sliders.
  Each slider needs a real range (`min < max`). The answer must be a real number at the start and at
  80% or more of a 5×5×5 grid over the ranges. Bengali digits and words (`থেকে`) are accepted.
- **PARTICLES.** Each state needs an arrangement word (`packed`, `loose`, `free`, `mix`, or a few
  Bengali equivalents). Speed is `still`, `slow`, `medium` or `fast`. There are 1 to 4 states.
- **ORDER.** 3 to 7 different steps. **MATCH.** 2 to 6 pairs, with no repeated left or right item.
- **SORT.** 2 to 4 groups and 3 to 12 items, and no item is in two groups.
- **BARS.** 2 to 8 numbers, each ≥ 0, and not all zero.
- Shuffles are seeded by the items, so they are the same every time and never in the right order.

### How blocks are chosen

- **Whole book topic.** The app splits the topic into parts (one scene each). One short model call
  (`LessonPrompts.topicLooks`, at most 90 tokens) picks the best block for each part, and prefers
  blocks the student does things with. `applyLooks` keeps only known tags. When the model is busy or
  wrong, the app's own guess (`lookOf`) stays.
- **A question or one passage.** The planning call picks a block per scene from the same menu, with
  "at least one scene the student can DO".
- **Each scene call** shows the model only its own block's line format, plus `SAY` and `REMEMBER`.
  A small model given the whole menu tends to use every type.

### Progress

Every block reports what the student did (`SceneEvent.AnswerSubmitted`, `PropertyChanged`, `Reset`)
to `LearningProgress` through `LocalLessonEvents`.

### Adding a block

1. Add a `Part` type in `lesson/Lesson.kt`.
2. Add its reader and checks in `Interactives`. Add the tag to `LessonText.TAGS` and `LOOKS`, and to
   `GATHERED` if its items may come one per line.
3. Add its hint (`LOOK_HINT`) and line format (`FORMAT`) in `LessonPrompts`, with a neutral example.
4. Draw it in `InteractiveParts.kt` and add it to `PartView`.
5. Test it in `InteractivesTest` with lines from at least three subjects, in Bengali and English.
6. Keep app code free of subject words. The rules must work for every book.

## Verified scenes (JSON)

A versioned scene format (`SceneSpec`, schema `1.0`) is read by `SceneParser`, checked by `SceneValidator`,
and compiled for the phone's profile by `SceneCompiler`. Components come from
`VisualComponentRegistry`; simulations (`diffusion`, `electron_shells`) come from `SimulationRegistry`
with verified presets. Rules:

- **Versions.** The same major version is required. A newer minor version turns unknown properties into
  warnings, not errors.
- **Limits.** At most 16 components and 4 simulations. Every reference, range and preset is checked.
- **Device profiles** (`ProfilePolicy`): LITE has 30 particles at 30 fps with 1 simulation running;
  STANDARD has 100 at 60 fps with 2; ENHANCED has 250 at 60 fps with 4. `ResourceCoordinator` pauses
  work in the background, under memory pressure or heat, and on LITE phones while the model writes.
- **A running scene is kept in the lesson** (`LessonRun.sessions`), so scrolling away and back never
  resets it.
- **Diffusion** uses a random walk with D ∝ T/η(T) (Stokes–Einstein, water viscosity from the Vogel
  equation). It is sped up: at room temperature it mixes in about 40 s. The "mixed %" is corrected for
  chance unevenness and smoothed, so it reads steadily with 30 dots as well as 250.

## Tests

`InteractivesTest` (blocks, formulas, particle box, look choice) and `VisualEngineTest` (DSL, compiler,
simulations, planner) run with `./gradlew :explainer:testDebugUnitTest`.

## Not done yet

- Developer capability lab screen, and instrumentation (on-phone UI) tests.
- Checking on a phone that a full model-written lesson uses the new blocks well. The format and checks
  are unit-tested, but how often a small model picks and fills them well still needs measuring.
