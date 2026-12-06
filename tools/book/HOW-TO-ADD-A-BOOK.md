# How to add a textbook to the Library

This is the recipe used for **Chemistry 9-10** and **Physics 9-10** (both done: 12 and 13 chapters).
Follow it step by step for the next book. Tools live in this folder (`tools/book/`).

The short version: turn each PDF page into a picture, let OCR (Tesseract, a program that reads
text from pictures) make a rough draft, then **look at every page picture and fix the draft by hand**,
then build the app files with `finalize.py`. The proofreading is the real work: about 30 pages per chapter.

---

## 0. Setup (once per machine)

- Python 3 with `pymupdf` (imported as `fitz`) and `Pillow`.
- Tesseract at `C:\Program Files\Tesseract-OCR\tesseract.exe`, with `ben.traineddata` and
  `eng.traineddata` in `~/tessdata`.
- Always run Python as `python -I -X utf8 ...` (Bengali text breaks without `-X utf8`).
- Git Bash: `export MSYS_NO_PATHCONV=1` before any `adb ... /sdcard/...` command.
- Set `BOOK_OUT` to a scratch folder; `grid.py` and `preview.py` write their pictures there.

## 1. Make a work folder (OUTSIDE the repo)

Use `D:\practice\litert-lm\books-work\<short-name>` (e.g. `bio-9-10`). Page pictures are large and must
never be committed. Pick the book id now too, e.g. `nctb-biology-9-10`.

Find the **offset**: open the PDF, find printed page 1. `offset = PDF page number - printed page number`.
For the NCTB 2026 books it was 5 (printed page 1 = PDF page 6).

## 2. Write `chapters.json` in the work folder

From the book's table of contents:

```json
[
{"n": 1, "title": "কোষ ও এর গঠন", "titleEn": "Cell and Its Structure", "pages": [1, 24], "ready": false},
{"n": 2, "title": "...", "titleEn": "...", "pages": [25, 50], "ready": false}
]
```

`pages` are printed page numbers, first and last of the chapter. `ready` turns `true` only after
the chapter is fully proofread.

## 3. Draft every page

```bash
python -I tools/book/draft_pages.py BOOK.pdf WORK --pages 1-360 --offset 5
python -I -X utf8 tools/book/autodraft.py WORK --pages 1-31 --chapter 1      # repeat per chapter
```

This makes `img/pNNN.png` (300 dpi page), `view/pNNN.png` (small page to read), `text/`, `figs/`,
and `src/pNNN.json` drafts marked `"draft": true`.

## 4. Proofread page by page (the main job)

For each page N:

1. `python -I -X utf8 tools/book/fixpage.py WORK show N` — the draft's blocks, numbered.
2. Look at the page picture `WORK/view/pNNN.png` (open the image; read it yourself).
3. Fix the page. Two ways:
   - small edits: `fixpage.py WORK fix N < ops` (edit list is in `fixpage.py`'s header);
   - rewrite the page: `setpage.py WORK N < blocks.json`. `{"keep": K}` reuses draft block K
     (handy for figures, so their area is kept).

   Both remove the `"draft"` mark. **Never write a src file in the same command that reads it.**

### Page format (blocks)

| type | fields | use |
|---|---|---|
| `h1` | text | chapter title: `"title (English)"` |
| `h2` / `h3` | text | section `"৪.১ ..."` / sub-section `"৪.১.১ ..."` (these become the topic list) |
| `p` | text | paragraph; `**bold**` allowed |
| `eq` | text | a formula on its own line |
| `list` / `ol` | items | bullet / numbered list |
| `table` | rows, header | `header: true` when the first row is a header; caption goes in a `p` before it |
| `box` | kind, title, blocks | kind: `outcomes`, `activity`, `experiment`, `info`, `note`, `example`, `exercise` |
| `fig` | area or crop, caption, w | picture; `w` = width share (0.4–1.0) |

Writing rules:

- Formulas: `H_{2}O`, `x^{2}`, `m s^{−2}`, fractions as `(a/b)`, vectors `x⃗`, unit vector `r̂`.
- Copy the book's words exactly. Fix only OCR mistakes. No rewording.
- Recurring OCR letter mistakes go into `OCR_SLIPS` with `source addslip.sh; add OLD NEW`, then
  `autodraft.py WORK --retidy` cleans the remaining drafts.
- Chapter-end questions: build the exercise box with `mcq.py "বহুনির্বাচনি প্রশ্ন" < lines`
  (`question | a | b | c | d` per line). "অনুসন্ধান" sections are `activity` boxes.

### Figures — always check crops

- A `fig` with `area` = loose box around the picture (no body text inside); finalize tightens it.
- A `fig` with `crop` = exact pixels. Use this when the picture has a frame or touches text.
- Coordinates are in `img/pNNN.png` pixels (300 dpi). **Do not guess from `view/` images** — the scale
  is not exactly 3x. Use `grid.py WORK N x0 y0 x1 y1` and read the grid lines.
- After a chapter, `preview.py WORK N N N ...` makes one sheet of all its crops. Look at it: no cut
  labels, no stray body text. Fix with `setfigs.py WORK N "x0 y0 x1 y1" ...` (`-` keeps one).

## 5. After each chapter

1. Set `"ready": true` for it in `chapters.json`.
2. `python -I -X utf8 tools/book/finalize.py WORK BOOK_ID --partial` (second argument is the **id**,
   not a path). It stops and names the page if something is wrong.
3. Add a line to `books-work/PROGRESS.md` (e.g. `ch3 done (ready).`) so work can resume after a break.
4. Commit: `Biology 9-10: chapter 3 (title) proofread`. Push.

## 6. First time only: put the book on the shelf

- Add an entry to `explainer/src/main/assets/books/library.json` (copy the physics one; change id,
  titles, subject).
- Cover: render PDF page 1, resize to 480 x 624, save as
  `explainer/src/main/assets/books/<BOOK_ID>/cover.webp`. finalize keeps it.

## 7. When every chapter is ready

```bash
python -I -X utf8 tools/book/finalize.py WORK BOOK_ID          # no --partial: every page must exist
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

Install the debug app on the phone (see AGENTS.md), open drawer → **Library** → the book, and check a few
chapters: text clean, formulas readable, pictures whole with captions.

Then test **Explain** on two or three sections (one with a formula, one with a table): tap a paragraph →
**বুঝিয়ে দাও**. Check that the lesson's title is the right section, it has a hands-on card (Try, Match,
Order, Sort or Bars), and the cards work when tapped. The first lesson takes a while (the AI writes it on
the phone); later opens come from the saved copy.

## 8. How Explain reads your pages

Explain turns a whole section into a lesson. It reads the page blocks you wrote, so clean structure
gives better lessons. You never write lessons or visuals by hand; the AI makes them for any book.

- **One `h2` = one lesson.** Everything from an `h2` up to the next `h2` is one topic.
- **Each `h3` = one scene** of that lesson. A short lead-in (under about 120 letters) joins the first
  `h3`. A very long part is cut into two or three scenes. Wrong heading levels give wrong lessons.
- **Formulas in `eq` with letters** (`I = V/R`, `R = R_{1} + R_{2}`) let the app offer a **Try** card:
  sliders for each letter, the answer and a small graph. Write the formula the way the book prints it;
  the app only uses it when it can work it out safely.
- **Tables** (`table` with `header: true`) can become a table scene. Keep one fact per cell.
- **A chain with arrows** in the book's text (`A → B → C`) suggests an **Order** card.
- **The first figure** in a part is shown with that scene, so keep captions right.
- The app reads only the structure. Never reword the book or add words to trigger a card: copy the
  book exactly, as in step 4.

The rules for the interactive cards and hand-made scenes are in `mobile/docs/VISUAL-ENGINE.md`.
Questions that match no book still get a lesson; the Library search skips weak matches on purpose.

## Rules that always apply

- Branch: `library-explainer`.
- Commit messages: no agent attribution lines (see AGENTS.md; the commit hook rejects them).
- No subject-specific words or regex in app code. Book fixes go in the book files, not the app.
- Never commit the work folder, page pictures or the PDF.
