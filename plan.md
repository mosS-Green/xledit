# xledit — Implementation Plan (for a coding-agent LLM)

> Android app (Kotlin + Jetpack Compose, Material 3 Expressive) to open XLSX / CSV / Google Sheets, browse them as a read-only table or as an editable card/form view, and export or save back.
> **There is no local Gradle and no local build.** The only build is GitHub Actions. Write code that compiles the first time (see §0).

---

## 0. Agent operating rules (read first)

### 0.1 Install and apply the skills (do this before writing any code)

```bash
npx skills add https://github.com/wshobson/agents --skill mobile-android-design
npx skills add https://github.com/affaan-m/ecc --skill android-clean-architecture
```

1. Read both installed `SKILL.md` files fully.
2. Apply `android-clean-architecture` to module/package layering, dependency direction, use cases, repository interfaces, and mapping between layers.
3. Apply `mobile-android-design` to layout, touch targets, navigation, typography, motion, accessibility.
4. If a skill's suggestion conflicts with this plan (e.g. it prescribes Hilt/Room), **this plan wins**. Reasons are given in §2.
5. If a skill install fails, continue with standard Android clean architecture and note it in the README.

### 0.2 Hard constraints

- **No automated tests of any kind.** No `src/test`, no `src/androidTest`, no test dependencies, no test tasks in CI.
- **No local compile available.** Every CI failure costs a commit cycle. Therefore:
  - Prefer boring, stable APIs. Avoid annotation processors (no KSP/KAPT at all — see §2).
  - Every `@ExperimentalMaterial3ExpressiveApi` / `@OptIn` usage must carry the correct opt-in.
  - After writing each phase, do a deliberate "compile in your head" review pass: imports, nullability, exhaustive `when`, suspend-context calls, Compose `@Composable` context, missing `remember`, named-argument typos.
  - Verify library coordinates and the latest *stable* versions by web lookup if browsing is available; otherwise use the pinned fallbacks in §2.
- **Release builds only.** No debug variant is built in CI. The workflow triggers only on commits whose message contains `[vX.Y]` (or `[vX.Y.Z]`).
- **Signing** uses GitHub Secrets (see §13). Never commit a keystore or passwords.
- **Nothing may crash** (see §11). Every I/O path, parser, and user-input path returns a typed result and shows a friendly message.
- Keep `applicationId = com.xledit.app`, `minSdk = 26`, `compileSdk = targetSdk = 36` (lower both to 35 if the chosen AGP does not support 36).

### 0.3 Interpretation decisions (the brief was ambiguous; implement exactly these)

| Brief wording | Implementation |
|---|---|
| "Head row letter" | **Head row = a row number** (1-based, as in Excel). Input field accepts digits only. |
| "Title column number" | Accept a **number or a column letter** (`3` or `C`), normalise to a 0-based index. |
| "Choose cells as table headers" (Table view) | User selects a **range of cells within a single row**; that row becomes the header row and the selected columns get filter/sort controls. Default range = the whole row. |
| Form view head/title setup | Pre-filled from the Table view header selection if one exists. Both views share one header config per sheet. |
| "Save" | Writes to the originally opened local file via the persisted SAF URI. If no writable URI exists (e.g. Google Sheet source), Save becomes "Save as…". |
| Sort | A **view-level, non-destructive** ordering; underlying row order is unchanged. Export has a toggle "Apply current filter & sort" (default off). |
| Format "applies to the complete column (except head row and above)" | Stored once per column in `ColumnFormat`, applied to every row **below the head row** of that sheet. |

---

## 1. Product summary

**Inputs:** local `.xlsx`, local `.csv`, or a Google Sheets link (public "anyone with link", or private via Google sign-in).
**Home:** list of previously opened files as **Projects**.
**Two views per project/sheet:**
1. **Table view** — Excel-like grid, read-only, with header selection and Excel-style filters/sort.
2. **Form view** — each data row as a card (title from a chosen column), header chips for sort/filter, 3-dot menu with delete tools, tap a card → mobile-friendly editable form with per-column formatting.

**Outputs:** XLSX, CSV, PDF (A4, auto-fit columns, portrait/landscape), upload to Google Sheets, or Save to the opened local file.

---

## 2. Tech stack (chosen to minimise build risk)

| Concern | Choice | Why |
|---|---|---|
| Language | Kotlin (2.x), coroutines + Flow | standard |
| UI | Jetpack Compose + **Material 3 (Expressive APIs)** | brief |
| DI | **Koin** (`koin-android`, `koin-androidx-compose`) | no annotation processing → fewer CI failures than Hilt+KSP |
| Persistence of projects/settings | **JSON files via kotlinx.serialization** (+ Preferences DataStore for small settings) | no Room/KSP; project list is small |
| Navigation | Navigation Compose with type-safe `@Serializable` routes | stable |
| XLSX/CSV | **Custom parser/writer** over `java.util.zip` + `XmlPullParser`/`XmlSerializer` | Apache POI/StAX libs are heavy and break on Android (missing `javax.xml.stream`), R8 pain |
| HTTP | OkHttp | robust redirect/header handling |
| PDF | `android.graphics.pdf.PdfDocument` + `StaticLayout` | no dependency |
| Google auth | `com.google.android.gms:play-services-auth` → `Identity.getAuthorizationClient` | token for Drive REST; no heavy Google client libs |
| Dates | `java.time` (minSdk 26, no desugaring needed) | |
| Splash | `androidx.core:core-splashscreen` | |

**Gradle without wrapper:** CI uses `gradle/actions/setup-gradle` with a pinned `gradle-version`, so the wrapper jar is not required. Pin Gradle to the version AGP requires.

**Fallback known-good set** (use latest stable if you can verify compatibility; otherwise this):
AGP 8.13.0 · Gradle 8.13 · Kotlin 2.2.20 (with `org.jetbrains.kotlin.plugin.compose` and `plugin.serialization`) · Compose BOM 2025.10.00 or newer · Material3 ≥ 1.4.0 (expressive APIs; add explicit `androidx.compose.material3:material3:<latest>` if the BOM lags) · Navigation Compose 2.9.x · Koin 4.x · OkHttp 5.x (or 4.12.x) · play-services-auth 21.x · JDK 17.

Use a `gradle/libs.versions.toml` version catalog. Enable `android.useAndroidX=true`, `android.nonTransitiveRClass=true`, `org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8`, `org.gradle.caching=true`.

---

## 3. Architecture (clean, single Gradle module `:app`, strict package layering)

Single module keeps the CI simple; enforce layering by package and by *no imports upward*.

```
com.xledit.app
├─ XleditApp.kt                      // Application: Koin start, crash handler install
├─ MainActivity.kt                   // single activity, intent routing (VIEW/SEND)
├─ core/
│  ├─ result/ AppResult.kt, AppError.kt          // sealed results & errors
│  ├─ dispatchers/ AppDispatchers.kt
│  ├─ crash/ CrashGuard.kt, CrashLog.kt
│  └─ util/ ColumnRef.kt, RangeSpec.kt, Colors.kt
├─ domain/
│  ├─ model/    Workbook, Sheet, Row, Cell, CellValue, ColumnFormat, FormatType,
│  │            HeaderConfig, FilterSpec, SortSpec, Project, SourceRef, ExportOptions
│  ├─ repository/ ProjectRepository, WorkbookRepository, GoogleSheetsRepository, ExportRepository (interfaces)
│  └─ usecase/  OpenWorkbookUseCase, ImportFromUriUseCase, ImportFromGoogleLinkUseCase,
│               ObserveProjectsUseCase, ApplyFilterSortUseCase, EditCellUseCase,
│               SetColumnFormatUseCase, DeleteRowsUseCase, DeleteColumnsUseCase,
│               DeleteHiddenRowsUseCase, DeleteVisibleRowsUseCase, SaveToSourceUseCase,
│               ExportXlsx/Csv/PdfUseCase, UploadToGoogleSheetsUseCase, UndoRedoUseCase
├─ data/
│  ├─ xlsx/  XlsxReader, XlsxWriter, XlsxStyles, SharedStrings, DateDetector
│  ├─ csv/   CsvReader (encoding+delimiter sniffing), CsvWriter
│  ├─ pdf/   PdfExporter, PdfLayoutEngine
│  ├─ google/ SheetsLinkParser, GoogleAuthClient, DriveApi (OkHttp)
│  ├─ storage/ ProjectStore (JSON), WorkingCopyStore (gzip JSON, atomic write), SafAccess
│  └─ repository/ *RepositoryImpl
├─ presentation/
│  ├─ theme/  XleditTheme (M3 Expressive), Color, Type, Shapes, Motion
│  ├─ navigation/ Routes, AppNavHost
│  ├─ home/     HomeScreen, HomeViewModel
│  ├─ workbook/ WorkbookHost (shared scaffold, view switch, sheet tabs), WorkbookViewModel
│  ├─ table/    TableScreen, TableGrid, HeaderSelectionBar, FilterSheet
│  ├─ form/     FormListScreen, FormSetupDialog, HeaderChipsRow, CardRow, FormDetailScreen,
│  │            FieldEditor, FieldFormatSheet, DeleteToolsDialogs
│  ├─ export/   ExportSheet, PdfOptionsDialog
│  └─ components/ ConfirmDialog, ErrorBanner, LoadingOverlay, ColorPickerRow, EmptyState
└─ di/ AppModule.kt (Koin modules)
```

Rules: `presentation → domain ← data`. Domain has **zero Android imports** (except where unavoidable, none). ViewModels talk only to use cases. Mappers live in `data`.

---

## 4. Domain model

```kotlin
sealed interface CellValue {
  data object Empty : CellValue
  data class Text(val s: String) : CellValue
  data class Num(val d: Double) : CellValue            // also holds Excel date serials
  data class Bool(val b: Boolean) : CellValue
  data class Err(val code: String) : CellValue         // #N/A etc., preserved
}
data class Cell(val value: CellValue = CellValue.Empty, val formula: String? = null)
data class Row(val id: Long, val cells: List<Cell>)    // id is stable & unique per sheet, never reused
data class Sheet(
  val name: String,
  val rows: List<Row>,
  val colCount: Int,
  val colWidths: List<Float?>,                         // from xlsx <cols>, optional
  val merges: List<CellRange>,
  val header: HeaderConfig?,                           // headRowIndex (0-based), headStartCol, headEndCol, titleCol
  val columnFormats: Map<Int, ColumnFormat>,           // key = column index
  val filters: Map<Int, FilterSpec>,
  val sort: SortSpec?
)
data class ColumnFormat(
  val type: FormatType = FormatType.AUTO,              // AUTO, TEXT, INTEGER, DATE, CUSTOM
  val datePattern: String = "dd-MMM-yy",               // default for DATE
  val customPattern: String? = null,                   // DecimalFormat or DateTimeFormatter pattern; see §8.3
  val textColorArgb: Int? = null,
  val highlightArgb: Int? = null
)
```

- Use immutable data classes; edits create new `Row`/`Sheet` instances (structural sharing for untouched rows).
- `Workbook(sheets, activeSheetIndex)`. **Multi-sheet is supported**: a chip/tab row switches sheets; every sheet has its own header, title column, formats, filters, sort.
- `Project(id, name, source: SourceRef, workingFileName, lastOpenedAt, rowCount, colCount, pinned, uiState)`; `SourceRef` = `LocalUri(uriString, mime, canWrite)` | `GoogleSheet(fileId, url, gid?)` | `None`.
- Derived (never stored): `visibleRowIds` for the current filter+sort — computed on `Dispatchers.Default` in a `combine(...)` flow and exposed as `StateFlow<List<Long>>`; an `idToIndex` map is kept for O(1) row lookup.

---

## 5. Data layer specifics

### 5.1 Import safety (nothing here may throw to the UI)

All import entry points return `AppResult<Workbook>`; wrap in `runCatching`, rethrow `CancellationException`, catch `OutOfMemoryError` separately.
Limits: max file 100 MB; max zip-entry uncompressed size 400 MB with entry-count ≤ 5,000 (zip-bomb guard); cap at 1,048,576 rows × 16,384 cols (Excel's own limits) and a soft memory cap of ~3M non-empty cells (beyond that: friendly error "File too large for this device"). Copy the input stream to a temp file first when the size is unknown, then parse from the temp file; delete temp in `finally`.

### 5.2 XLSX reader (`XmlPullParser`, streaming)

- Parse `[Content_Types].xml` lightly; `xl/workbook.xml` (sheet names, rIds, `date1904` flag), `xl/_rels/workbook.xml.rels`, `xl/sharedStrings.xml` (handle rich-text `<r><t>` runs by concatenating `<t>`; skip `<rPh>`), `xl/styles.xml` (`numFmts` + `cellXfs` → per-style "isDate" / "isInteger-like"), then each worksheet: `<cols>` widths, `<mergeCells>`, `<sheetData>` rows/cells.
- Cell types: `t="s"` shared string, `inlineStr`, `str` (formula string), `b`, `e`, `n`/default numeric, `d` ISO date → convert to serial.
- Keep formulas (`<f>`): store text in `Cell.formula` with the cached `<v>` as value. (Shared formulas: keep the cached value only and set `formula = null` for dependents.)
- Sparse rows/cells: honour `r="B7"` attributes and fill gaps with `Empty` up to `colCount`.
- Date detection: built-in numFmtIds 14–22, 27–36, 45–47, 50–58 and custom formats whose tokens (outside quotes/brackets) contain `d`, `m`, `y`, `h`, `s`. Date cells initially imported as `Num(serial)` and the column's `ColumnFormat` auto-set to `DATE` **only if ≥ 80 % of non-empty data cells in that column are date-styled** (else `AUTO`).
- Sheets of type chartsheet/dialogsheet are skipped silently. Hidden sheets are imported but listed last with an "eye-off" icon.

### 5.3 XLSX writer

Write a valid minimal package with `ZipOutputStream` + `XmlSerializer`: `[Content_Types].xml`, `_rels/.rels`, `xl/workbook.xml`, `xl/_rels/workbook.xml.rels`, `xl/styles.xml`, `xl/sharedStrings.xml`, `xl/worksheets/sheetN.xml` (with `<cols>`, `<mergeCells>`, optional `<autoFilter>` over the header row range).

- Build a **style table dynamically**: unique combinations of (numFmt, font color, fill color, bold for header row) → `cellXfs` indices. Date format → custom `numFmt` from `datePattern` converted to Excel tokens (`dd-MMM-yy` → `dd\-mmm\-yy`). Integer → `0`. Custom number pattern → passed through if valid Excel format, else stored as text.
- Dates are written as numeric serials (respecting the date1904 flag stored in `Workbook`), never as text.
- Formulas: write `<f>` + cached `<v>` for cells that still have a formula.
- Escape XML and strip illegal control characters (`\u0000-\u0008\u000B\u000C\u000E-\u001F`).
- Write to a temp file first, then copy/rename (atomic from the user's perspective).
- **Fidelity disclosure:** charts, images, conditional formatting, data validation and pivot tables are not preserved. Show a one-time per-project dialog before the first Save/Export-over-original: *"xledit keeps values, formulas, formats, colours and merges. Charts, images and conditional formatting in the original file will be lost."* with "Save a copy instead" as the default button.

### 5.4 CSV

- Reader: detect BOM (UTF-8/UTF-16LE/BE); else try strict UTF-8, fallback to windows-1252. Sniff delimiter among `, ; \t |` by consistency over the first 50 lines. RFC-4180 state machine (quotes, escaped quotes, embedded newlines, `\r\n`/`\n`/`\r`). Values are imported as `Text`/`Num`: numeric-looking cells without leading zeros become `Num`; everything else `Text` (preserve IDs like `00123`).
- Writer: UTF-8 with BOM (Excel-friendly) as default, setting to turn BOM off; quote when containing delimiter/quote/newline. Values written **as displayed** (applying column formats, e.g. dates as `dd-MMM-yy`) — option "Raw values" in export sheet.

### 5.5 Google Sheets

- Parse link with regex `/spreadsheets/d/([a-zA-Z0-9_-]+)` (also accept bare IDs and `docs.google.com/.../edit?gid=…`). Reject other hosts with a friendly message.
- **Public/link-shared fetch:** `GET https://docs.google.com/spreadsheets/d/{id}/export?format=xlsx` (follow redirects). Validate the response: first bytes must be `PK`. If HTML/401/403/redirect to `accounts.google.com`, treat as "private" → prompt sign-in.
- **Private fetch (signed in):** `GET https://www.googleapis.com/drive/v3/files/{id}/export?mimeType=application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` with `Authorization: Bearer <token>`.
- **Auth:** `Identity.getAuthorizationClient(context).authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive"))).build())`; if `hasResolution()` launch the `PendingIntent` via `ActivityResultContracts.StartIntentSenderForResult`. Token held in memory only; re-authorize silently each time needed. Personal-use app: OAuth consent screen stays in *Testing* with the owner as test user.
  - If Play services are missing or the OAuth client isn't configured, catch `ApiException` and show: "Google sign-in isn't set up. You can still open link-shared sheets, or export the file and share it to Google Sheets."
- **Upload / update:**
  1. If project source is `GoogleSheet` and signed in: `PATCH https://www.googleapis.com/upload/drive/v3/files/{id}?uploadType=media` with xlsx bytes (`Content-Type` = xlsx mime) to replace the original sheet's content.
  2. On non-2xx, or for non-Google sources: multipart `POST https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart` with metadata `{"name": "<project name>", "mimeType": "application/vnd.google-apps.spreadsheet"}` + xlsx body → creates a new native Google Sheet; show "Open in Sheets" action using the returned `webViewLink`/ID.
  3. Fallback always available: **Share** the exported xlsx via `ACTION_SEND` (user picks Drive/Sheets).
- "Refresh from source" action for Google projects: asks "Replace local edits?" (Replace / Keep local / Cancel).

### 5.6 Storage

- `filesDir/projects/index.json` — list of `Project` (atomic write: temp → fsync → rename; keep `.bak`; on parse failure load `.bak`, then empty list — never crash).
- `filesDir/projects/<id>/working.json.gz` — the **working copy** (full `Workbook` + view state) in gzip JSON. All edits autosave here (debounced 800 ms, mutex-serialised, atomic).
- Original local file is only written on explicit **Save** (SAF `contentResolver.openOutputStream(uri, "wt")`). On `SecurityException`/null stream → fall back to "Save as…" with an explanation.
- On open of a local file: `takePersistableUriPermission(READ|WRITE)` inside try/catch (write may be denied → mark `canWrite=false`).
- Reopening a project loads the working copy (not the original), so unsaved edits survive. Show a "Modified since last save" dot in the top bar when `workingRevision != savedRevision`.
- Home list shows missing/revoked sources gracefully (badge "Source unavailable", project still opens from the working copy).

---

## 6. Navigation & screens

Routes: `Home`, `Workbook(projectId)` (hosts Table/Form via a segmented control — **not** separate back-stack entries), `FormDetail(projectId, sheetIndex, rowId)`, `Settings`, `About/CrashLog`.
Handle predictive back (`android:enableOnBackInvokedCallback="true"`), edge-to-edge (`enableEdgeToEdge()`, `WindowInsets` honoured everywhere, `imePadding()` on forms).

Intents (MainActivity, `singleTop`):
- `ACTION_VIEW` / `ACTION_SEND` with mimes `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, `text/csv`, `text/comma-separated-values`, `application/csv`, `application/octet-stream` (+ `.xlsx/.csv` path patterns).
- `ACTION_VIEW`/`ACTION_SEND text/plain` containing a `docs.google.com/spreadsheets` link → open the "From Google link" flow prefilled.
- Process these through the same `ImportFromUriUseCase` as the in-app picker.

### 6.1 Home (Projects)
- Large top app bar "xledit" (expressive large-flexible app bar if available), search, sort (recent/name/pinned).
- Project card: source icon (local xlsx / csv / Google), name, "rows × cols", last opened (relative), modified dot, pinned star. Swipe or overflow: Rename, Pin, Remove (does **not** delete original file), Duplicate.
- Expressive FAB menu (`FloatingActionButtonMenu` if available, else `ExtendedFAB` + bottom sheet): **Open file** (SAF `OpenDocument`, mimes xlsx/csv), **Google Sheets link** (dialog with paste + "Paste from clipboard" button).
- Empty state: line-art illustration (vector) + two action buttons.
- Import shows `LoadingIndicator` (expressive) with cancel; errors in a dismissible banner with "Details".

### 6.2 Workbook host
- Top app bar: back, project name (tap = rename), unsaved dot; actions: view toggle (`ButtonGroup`/connected segmented buttons: **Table | Form**), Export/Save icon, overflow (Refresh from source, Upload to Sheets, Project info, Settings).
- Sheet tabs: horizontally scrolling `SecondaryScrollableTabRow` (only shown if > 1 sheet).
- Status line under bars: "Showing 120 of 540 rows" + "Clear filters" text button when filters are active.
- Undo/Redo icons (visible when stack non-empty).

---

## 7. Table view (read-only grid)

**Rendering** (custom, performant; no per-cell composables outside the viewport):
- `LazyColumn` for rows with a shared `ScrollState` for horizontal scroll applied to a `Row` per item; sticky left "row number gutter" (A, B, C… column header strip on top; 1, 2, 3 on the left) — implement with a `Box` where the gutter and header strip are overlays that don't scroll in their respective axis.
- Column widths: from file `colWidths` if present, else auto = clamp(measure max of first 200 non-empty cell strings with `TextMeasurer`, 72dp, 280dp). Header drag-handle to resize (persist in `Sheet.colWidths`).
- Cell text single-line, ellipsised; **tap a cell** → bottom sheet shows full value (selectable, "Copy" button). Merged cells drawn spanning (if too complex for virtualised rendering, draw merged region content in top-left cell and blank others).
- Applies `ColumnFormat` for display, text colour, and highlight background. Header row styled with `surfaceContainerHighest` + bold.
- Rows above the header row are shown normally (read-only); rows hidden by filters are not rendered. Row gutter always shows the **original sheet row number**.
- Empty-state if sheet has no cells.

**Choosing header cells (the "table headers" feature):**
1. Toolbar button "Set headers" (icon `table_rows` / `view_header`), or long-press a row-number in the gutter → "Use as header row".
2. Enters `HeaderSelectionMode`: a persistent `HeaderSelectionBar` appears ("Tap first header cell, then last"). Tap a cell → sets start; tap another in the *same row* → sets end; row/column mismatches show a small snackbar. Selected range highlighted with a primary-container overlay. Buttons: **Apply**, **Whole row**, **Cancel**.
3. On Apply: `HeaderConfig(headRowIndex, startCol, endCol)` saved; filter/sort dropdown arrows appear on those header cells; header row becomes sticky under the column-letter strip.

**Filters & sort (Excel-like), shared with Form view:**
- Tap header-cell arrow → `FilterSheet` (modal bottom sheet or anchored menu on tablets):
  - Sort A→Z / Z→A (numbers/dates sort by value; text by locale `Collator`, blanks last) / Clear sort.
  - **Search box** + checklist of unique values with counts (virtualised list; "(Blanks)" entry; "Select all / Clear"). Limit to 5,000 distinct values listed with "refine search" hint.
  - Type-aware filter menu: Text → contains / does not contain / equals / begins with / ends with; Number → =, ≠, >, ≥, <, ≤, between, top-N; Date → before/after/between, today, this week/month/year (use column's date parsing).
  - Apply / Reset buttons. Multiple columns AND together.
- Filter state lives in the `WorkbookViewModel`, is persisted in the working copy, and is **identical in both views**.

Table is read-only: no inline editing; show a gentle hint on first long-press "Edit rows in Form view".

---

## 8. Form view

### 8.1 Setup
First time a sheet is opened in Form view (or via toolbar "Form settings"): `FormSetupDialog` with
- **Head row** (number field, default = Table view header row or 1)
- **Title column** (number or letter, default 1 / `A`)
- Live validation: head row within 1..rowCount; title column within 1..colCount; show helper text previewing the head names ("Headers: Name, Date, City…") and a sample title. Confirm disabled while invalid.
Stored in `Sheet.header` (shared with Table view; if Form-view head row differs from Table-view range, Form head row wins and Table range resets to the whole row).

### 8.2 List screen
- **Cards** (`ElevatedCard`/`OutlinedCard`, expressive shapes) for every row **below the head row** that passes filters, ordered by sort. Card content: **Title** (value of the Title column for that row, formatted; `maxLines = 2`; shows "(empty)" in `onSurfaceVariant` italic if blank) and a small trailing row-number chip. Use `LazyColumn` with `key = row.id`, `contentType`.
- **Header chips line** pinned under the app bar: `LazyRow` of `FilterChip`s, one per head cell (label = head text, or "Column C" if blank). Chip states: default / sorted (↑ or ↓ icon) / filtered (dot + tonal fill). Tap → the same `FilterSheet` as Table view. Leading "Clear" chip when anything is active.
- **3-dot menu** (top bar overflow) with exactly:
  1. **Delete hidden rows** — rows excluded by active filters (disabled when no filter active)
  2. **Delete visible rows** — rows currently listed
  3. **Delete column…** — input number/letter or range
  4. **Delete row…** — input number or range
  5. (separator) Form settings, Export…, Save
- **Delete dialogs** use `RangeSpec` parsing (see §8.5), show a live summary ("This will delete rows 12–18 (7 rows)"), require explicit confirm button coloured `error`, and on success show a snackbar with **Undo**.
- Empty list state: "No rows match your filters" + Clear filters button.
- Optional FAB "Add row" (appends a blank row below the last row, opens its detail form). Include — it's cheap and prevents a dead-end for editing.

### 8.3 Detail form (tap a card)
- Screen title = the row's title; subtitle "Row N". Previous/Next icon buttons walk through the **currently visible, sorted** rows (also supports horizontal swipe via `HorizontalPager` only if stable; otherwise buttons).
- One field per column (`startCol..endCol` of the head range, skipping none), in sheet order, in a `LazyColumn` with `imePadding()`; each field has the head name as label.
- **Field behaviour (`FieldEditor`):**
  - Resting state: a read-only styled container showing the formatted text (wrapping, full height — **no max-lines**, so height adjusts to content), with text colour and highlight background from `ColumnFormat`. Tap → switches to editing; **long-press → `FieldFormatSheet`**. (Using a resting display box instead of a raw `TextField` avoids Compose's text-selection long-press stealing the gesture.)
  - Editing state: `BasicTextField`/`OutlinedTextField` multi-line (`minLines = 1`, no `maxLines`) with `imeAction` Next for single-line types and Default for text; auto-focus + cursor at end; keyboard type by format (INTEGER → number; DATE → opens `DatePickerDialog` instead of the keyboard, with a "type manually" text action; TEXT/AUTO → text).
  - Also give each field label a small trailing "tune" icon that opens the same format sheet (discoverability, and a fallback if long-press is unreliable).
- **Saving rules:**
  - `onValueChange` updates local draft only.
  - Commit to the ViewModel (which updates the Workbook, pushes undo entry, triggers debounced autosave) on: focus loss, IME "Done/Next", date-picker confirm, leaving the screen, `Lifecycle.ON_PAUSE`, and a 600 ms typing debounce.
  - **Validation on commit** by format: INTEGER → must parse (`^[+-]?\d+$` after trimming, thousands separators stripped); invalid → keep the field in error state with message "Enter a whole number", do **not** commit, and if the user leaves the screen, revert to the last valid value with a snackbar "Reverted invalid value in <Column>". DATE → parse with a list of accepted patterns (`dd-MMM-yy`, `dd-MMM-yyyy`, `d/M/yyyy`, `dd/MM/yy`, `yyyy-MM-dd`, `dd.MM.yyyy`, `MMM d, yyyy`, plus the column's own pattern and custom); store as `Num(serial)`; blank allowed. TEXT/AUTO → store as `Text`, except AUTO values that parse cleanly as numbers are stored as `Num` only if the previous value in that cell was `Num`.
  - Editing a cell that has a formula: confirm once ("This replaces the formula with a value").
- After commit, `visibleRowIds` is recomputed (a filtered-in row that no longer matches the filter remains in the detail screen until the user navigates away).

### 8.4 Field format sheet (long-press)
Bottom sheet titled "Format column: <Head name>" with a note "Applies to the whole column (rows below the header)".
- **Type** (single-select connected button group): `Text`, `Integer`, `Date`, `Custom`.
  - Date: pattern dropdown with presets (`dd-MMM-yy` **default**, `dd-MMM-yyyy`, `dd/MM/yyyy`, `MM/dd/yyyy`, `yyyy-MM-dd`, `d MMMM yyyy`) + live preview using the current cell's value.
  - Integer: option "Thousands separator"; rounds on display and on commit.
  - Custom: free text pattern with live preview and error text. Interpret as **date pattern** if it contains any of `y M d H h m s` letters outside quotes, else as a `DecimalFormat` pattern (`0.00`, `#,##0.0`, `0.0%`). Validate with try/catch (`IllegalArgumentException`); invalid patterns can't be applied.
- **Text colour** and **Highlight colour**: `ColorPickerRow` with 12 curated swatches (tone-matched for light/dark), "None", and a custom hex entry with validation. Preview chip shows both.
- Buttons: **Apply to column**, **Reset format**. Applying calls `SetColumnFormatUseCase` (one undo entry) and updates Table view, Form view, and exports.
- Converting to INTEGER/DATE does **not** alter stored data silently; values that can't be parsed are shown raw (as text) with a small warning icon in the form field.

### 8.5 Row/column range grammar (`RangeSpec`)
Accepts: `5`, `3-9`, `3:9`, `2,4,6-8`; for columns also letters `C`, `B:D`, mixed lists. Whitespace tolerant; reversed ranges normalised; out-of-bounds clamped with an inline warning; empty/invalid → error text, confirm disabled. Row numbers are **sheet row numbers** (as shown in the Table gutter). Deleting a range that includes the head row (or deleting the title column) triggers a stronger confirmation and, if confirmed, clears/relocates the header config (Form view re-prompts setup).

### 8.6 Structural edits
- Deleting rows/columns shifts `header`, `columnFormats`, `filters`, `sort`, `merges`, and column widths consistently (implement one `StructuralEditor` that remaps everything; no ad-hoc code in use cases).
- Because formulas would reference moved cells, on the first structural edit in a sheet convert all its formulas to cached values and show one dialog: "Formulas in this sheet will be turned into their current values." (Confirm / Cancel.)
- Every destructive action pushes onto a bounded (50) undo stack, storing a lightweight inverse (removed rows + positions, or removed columns + data).

---

## 9. Export, Save, Upload

`ExportSheet` (modal bottom sheet) from the workbook top bar:
- **Format**: XLSX · CSV · PDF
- **Scope**: All sheets / Current sheet (CSV and PDF default to current sheet; XLSX defaults to all)
- **Apply current filter & sort** toggle (default off)
- Destination buttons: **Save to device** (SAF `CreateDocument` with suggested name `<project>.<ext>`), **Share** (FileProvider + `ACTION_SEND`), and for XLSX: **Upload to Google Sheets**.
- Separate top-bar action **Save** (floppy icon): writes xlsx/csv back to the opened local file; disabled with explanatory tooltip when there is no writable source.
- Exports run in `Dispatchers.IO` with a progress indicator; failures surface as dismissible errors with the cause ("Storage full", "Permission lost").

### 9.1 PDF specifics (A4, auto-fit columns, portrait/landscape)
- Dialog options: **Orientation** (Portrait / Landscape segmented button), **Include row numbers** (off), **Repeat header row on every page** (on), **Font size** (Auto default), **Highlight colours** (on).
- Page size: A4 = 595 × 842 pt (landscape swaps). Margins 24 pt. Footer: "page n of N" and project name at 7 pt.
- **Auto-fit algorithm** (`PdfLayoutEngine`):
  1. `available = pageWidth - margins`. Base font 9 pt (min 5 pt).
  2. For each column compute `natural` = clamp(max measured text width over header + up to 500 sampled cells, 24pt, 400pt) + horizontal padding 6pt.
  3. If `sum(natural) ≤ available` → scale **up** proportionally only to fill the page width (cap factor 1.6) so the table spans the page.
  4. Else shrink: assign each column `min = max(28pt, width of longest word capped to 90pt)`. If `sum(min) ≤ available`, distribute the remaining space proportionally to `(natural − min)`. If still impossible, reduce font by 0.5 pt steps down to 5 pt and recompute; if even then it does not fit, scale all column widths uniformly to `available` (wrapping aggressively).
  5. Text wraps inside cells using `StaticLayout` (word-wrap, break long tokens); row height = tallest cell; no clipping.
  6. Paginate vertically by cumulative row height; never split a row across pages; header row repeated if enabled.
- Draw cell backgrounds from `highlightArgb`, text from `textColorArgb`; light grid lines 0.4 pt; header row bold with light grey fill.
- Format values per column format (dates `dd-MMM-yy` etc.). Hidden/filtered rows excluded only if "Apply current filter & sort" is on.
- Large sheets: process in a streaming loop (page by page), close each `PdfDocument.Page` immediately, check `isActive` for cancellation, and cap at 5,000 pages with a friendly message.

---

## 10. Design system (Material 3 Expressive) & iconography

- Theme: `MaterialExpressiveTheme` with `MotionScheme.expressive()`, expressive `Shapes` (use the larger corner scale: cards 20–28 dp; buttons fully rounded), dynamic colour on Android 12+ with fallback seeded schemes (light/dark; seed = deep green `#1E6B4F`, secondary warm amber for highlights). Follow system dark mode; Settings: Theme (System/Light/Dark), Dynamic colour toggle.
- Typography: M3 type scale with **emphasized** variants for titles/labels; use `headlineLargeEmphasized`-style roles if present in the chosen version, otherwise `FontWeight.SemiBold` on the base roles.
- Components (use Expressive variants when they exist in the resolved Material3 version; otherwise standard M3 with the same layout): `LoadingIndicator`, `ButtonGroup`/connected button group for Table|Form and format type selection, `FloatingActionButtonMenu`, large flexible top app bar, `ModalBottomSheet`, tonal/filled buttons with shape morph on press (`ButtonDefaults.shapes()` when available).
- Motion: shared-axis/fade-through transitions between screens; container transform feel for card → detail (animated `Modifier.animateContentSize`, `AnimatedContent`); spring-based press feedback; honour system "remove animations".
- Iconography: `androidx.compose.material:material-icons-extended` (rounded/outlined set, consistent 24 dp, 2 dp stroke feel). Suggested map: Home add `Add`, Open file `FileOpen`, Google link `Link`, Table `TableChart`/`GridOn`, Form `ViewAgenda`/`Article`, Filter `FilterList`/`FilterAlt`, Sort `ArrowUpward`/`ArrowDownward`, Delete `Delete`, Format `Tune`/`FormatColorFill`/`FormatColorText`, Date `CalendarMonth`, Save `Save`, Export `IosShare`, PDF `PictureAsPdf`, Undo/Redo, Cloud `CloudUpload`, Warning `ErrorOutline`.
- Accessibility: min 48 dp touch targets; content descriptions on all icons; colour is never the only state indicator; contrast check on user-chosen highlight/text colour pairs (if contrast < 3:1, show a small warning in the format sheet); font scaling up to 200 % must not clip (use `wrapContentHeight`, no fixed heights on text containers).
- Adaptive layout: use `currentWindowAdaptiveInfo()`; on Expanded width the Form view becomes a two-pane (list left, detail right) using simple `Row` weights (avoid depending on `material3-adaptive` unless trivially stable).

### 10.1 App icon — minimal adaptive line-art
Files: `res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` with `<background>`, `<foreground>`, `<monochrome>` (themed icon support, Android 13+). Background = flat colour `@color/ic_launcher_background` (`#E8F5EE` light tone). Foreground & monochrome share one **stroke-only** vector (round caps/joins, 3.2 dp stroke, nothing outside the 66 dp safe zone):

```xml
<!-- res/drawable/ic_launcher_foreground.xml -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
  <!-- table frame -->
  <path android:strokeColor="#1E6B4F" android:strokeWidth="3.2" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="#00000000"
      android:pathData="M38,34 H70 A6,6 0 0 1 76,40 V56 M32,56 V40 A6,6 0 0 1 38,34 M32,56 V68 A6,6 0 0 0 38,74 H52"/>
  <!-- header line + column divider -->
  <path android:strokeColor="#1E6B4F" android:strokeWidth="3.2" android:strokeLineCap="round" android:fillColor="#00000000"
      android:pathData="M32,46 H76 M50,46 V74"/>
  <!-- pencil (line-art) -->
  <path android:strokeColor="#1E6B4F" android:strokeWidth="3.2" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="#00000000"
      android:pathData="M62,72 L74,60 L80,66 L68,78 Z M62,72 L58,80 L68,78"/>
</vector>
```
The monochrome drawable is the same file referenced by `<monochrome>` (system tints it). The agent may refine coordinates, but must keep: line-art only, no fills, grid + pencil motif, inside the safe zone. Also provide `ic_notification`-less (no notifications needed) and a splash icon using the same foreground on `windowSplashScreenBackground`.

---

## 11. "Nothing crashes" — defensive engineering checklist

1. **Global handlers** (installed in `Application.onCreate`):
   - `Thread.setDefaultUncaughtExceptionHandler`: write stack trace + app version + device info to `filesDir/crash/last.txt`, flush working-copy autosave synchronously if possible, then delegate to the previous handler. On next launch, if `last.txt` exists, show a non-blocking "xledit recovered from a problem" card on Home with **View details / Copy / Dismiss** (reachable later from Settings → Crash log).
   - Every `viewModelScope`/app scope launch uses a `CoroutineExceptionHandler` that converts the throwable to `AppError.Unexpected` UI state — **never** let exceptions escape a coroutine. Always rethrow `CancellationException`.
2. **No `!!`, no unchecked `as`, no `lateinit` on anything that can be unset, no `.first()/.get(i)` on possibly-empty collections** — use `getOrNull`, `firstOrNull`, safe index helpers (`List<T>.safeGet`).
3. **All I/O** in `withContext(IO)` returning `AppResult`. Catch `IOException`, `SecurityException`, `XmlPullParserException`, `ZipException`, `OutOfMemoryError`, `IllegalArgumentException`, `NumberFormatException`, `DateTimeException`, `ActivityNotFoundException`.
4. **Parsers are total functions**: malformed row/cell/style → skip or default, count "skipped items", and surface a non-blocking notice ("3 cells could not be read").
5. **Compose safety**: stable keys in lazy lists; never read a `List` index without bounds-check (data can change between frames); state hoisted into ViewModels; `rememberSaveable` for dialog inputs; collect with `collectAsStateWithLifecycle`; no heavy work in composition; `derivedStateOf` for computed UI flags.
6. **Process death / config change**: ViewModels use `SavedStateHandle` for project id/route args; working copy is the source of truth on restart; selected view, active sheet, scroll position (first visible row id), filters and sort are persisted per project.
7. **Concurrency**: all workbook mutations go through one `Mutex`-guarded single writer (`WorkbookSession`) so edits, deletes, undo and autosave never interleave. UI observes immutable snapshots.
8. **Autosave integrity**: temp-file + atomic rename, keep one `.bak`; never truncate the live file.
9. **Permissions/URIs**: handle revoked URIs, deleted files, provider crashes (`FileNotFoundException`, `IllegalStateException` from `ContentResolver`).
10. **Memory**: `largeHeap` **not** relied upon; stream parse/write; for PDF/CSV export iterate rows without materialising full strings; cap undo-stack memory (drop oldest beyond 50 entries or ~50 MB estimated).
11. **Network**: timeouts (connect 15 s, read 60 s), user-readable errors for no connection/HTTP 4xx/5xx, never parse HTML as XLSX, response-size cap 100 MB.
12. **R8 safety** (release builds are minified): keep rules for kotlinx.serialization (`-keepattributes *Annotation*, InnerClasses`; `-keep,includedescriptorclasses class com.xledit.app.**$$serializer { *; }`; keep `Companion` serializers of `@Serializable` classes), Koin (no reflection use → fine), OkHttp/Okio (`-dontwarn okhttp3.internal.platform.**`, `org.conscrypt.**`, `org.bouncycastle.**`, `org.openjsse.**`), play-services-auth (consumer rules ship with it). Add `-dontwarn` lines for any missing-class R8 warnings you can foresee. If unsure about a library's reflection use, keep its package.
13. **Strictness off in UI paths**: do not enable `StrictMode` penalties that crash (`penaltyDeath`) in release.
14. Add a top-level **Compose error boundary pattern**: each screen's content is wrapped in a `runCatching`-style `SafeContent { }` using state-based fallback (`ErrorState` with "Go back" / "Retry") for ViewModel-reported failures. (Compose cannot catch composition exceptions with try/catch; therefore prevent them through the rules above.)

---

## 12. Gradle configuration highlights

`app/build.gradle.kts` (excerpt):

```kotlin
android {
  namespace = "com.xledit.app"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.xledit.app"
    minSdk = 26
    targetSdk = 36
    versionCode = (providers.gradleProperty("appVersionCode").orNull ?: "1").toInt()
    versionName = providers.gradleProperty("appVersionName").orNull ?: "0.0"
  }
  signingConfigs {
    create("release") {
      val ks = System.getenv("KEYSTORE_PATH")
      if (!ks.isNullOrBlank()) {
        storeFile = file(ks)
        storePassword = System.getenv("KEYSTORE_PASSWORD")
        keyAlias = System.getenv("KEY_ALIAS")
        keyPassword = System.getenv("KEY_PASSWORD")
      }
    }
  }
  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = signingConfigs.getByName("release")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  buildFeatures { compose = true }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }          // or kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } } per Kotlin version
  lint { checkReleaseBuilds = false; abortOnError = false }   // lint must not block CI
  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}
```

- Only the `release` build type needs to exist/be built; do **not** add test source sets or test dependencies.
- `AndroidManifest`: `INTERNET`; `FileProvider` (`${applicationId}.fileprovider`, `res/xml/file_paths.xml` with `cache-path` for share files); `<queries>` for `ACTION_SEND`/`ACTION_VIEW`; `android:allowBackup="false"`; `android:localeConfig` not needed; `supportsRtl="true"`; `configChanges` not overridden (Compose handles it).
- Share/export temp files live in `cacheDir/exports/` and are purged on app start (older than 1 day).

---

## 13. CI/CD — GitHub Actions release workflow

### 13.1 Repository secrets (Settings → Secrets and variables → Actions)
| Secret | Content |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` output (on Termux/Linux; on macOS `base64 -i release.jks`) |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias |
| `KEY_PASSWORD` | key password |

Create the keystore once: `keytool -genkeypair -v -keystore release.jks -alias xledit -keyalg RSA -keysize 2048 -validity 10000`. Register the **release SHA-1** (`keytool -list -v -keystore release.jks`) in the Google Cloud Android OAuth client for package `com.xledit.app` (needed only for Google sign-in).

### 13.2 `.github/workflows/release.yml`

```yaml
name: Release APK

on:
  push:
    branches: ['**']

concurrency:
  group: release-${{ github.ref }}
  cancel-in-progress: false

permissions:
  contents: write

jobs:
  release:
    # Runs only for commits whose message contains [vX.Y] or [vX.Y.Z]
    if: contains(github.event.head_commit.message, '[v')
    runs-on: ubuntu-latest
    timeout-minutes: 40
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Parse version from commit message
        id: ver
        env:
          MSG: ${{ github.event.head_commit.message }}
        run: |
          re='\[v([0-9]+)\.([0-9]+)(\.([0-9]+))?\]'
          if [[ "$MSG" =~ $re ]]; then
            MAJOR="${BASH_REMATCH[1]}"; MINOR="${BASH_REMATCH[2]}"; PATCH="${BASH_REMATCH[4]:-0}"
            NAME="${MAJOR}.${MINOR}"
            if [ -n "${BASH_REMATCH[4]}" ]; then NAME="${NAME}.${PATCH}"; fi
            CODE=$(( MAJOR*10000 + MINOR*100 + PATCH ))
            {
              echo "valid=true"
              echo "name=$NAME"
              echo "code=$CODE"
            } >> "$GITHUB_OUTPUT"
            echo "Building version $NAME (code $CODE)"
          else
            echo "valid=false" >> "$GITHUB_OUTPUT"
            echo "No valid [vX.Y] tag in commit message; skipping."
          fi

      - name: Set up JDK 17
        if: steps.ver.outputs.valid == 'true'
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Android SDK
        if: steps.ver.outputs.valid == 'true'
        uses: android-actions/setup-android@v3

      - name: Install SDK packages
        if: steps.ver.outputs.valid == 'true'
        run: |
          yes | sdkmanager --licenses > /dev/null || true
          sdkmanager "platforms;android-36" "build-tools;36.0.0"

      - name: Set up Gradle (no wrapper needed)
        if: steps.ver.outputs.valid == 'true'
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.13'   # must match the AGP version's requirement

      - name: Decode keystore
        if: steps.ver.outputs.valid == 'true'
        env:
          KEYSTORE_BASE64: ${{ secrets.KEYSTORE_BASE64 }}
        run: |
          echo "$KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/release.jks"
          echo "KEYSTORE_PATH=$RUNNER_TEMP/release.jks" >> "$GITHUB_ENV"

      - name: Build signed release APK
        if: steps.ver.outputs.valid == 'true'
        env:
          KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
        run: |
          gradle :app:assembleRelease \
            -PappVersionName="${{ steps.ver.outputs.name }}" \
            -PappVersionCode="${{ steps.ver.outputs.code }}" \
            --no-daemon --stacktrace

      - name: Locate and rename APK
        if: steps.ver.outputs.valid == 'true'
        id: apk
        run: |
          SRC=$(ls app/build/outputs/apk/release/*.apk | head -n 1)
          DST="xledit-v${{ steps.ver.outputs.name }}.apk"
          cp "$SRC" "$DST"
          echo "path=$DST" >> "$GITHUB_OUTPUT"

      - name: Verify signature
        if: steps.ver.outputs.valid == 'true'
        run: |
          APKSIGNER=$(ls $ANDROID_HOME/build-tools/*/apksigner | sort | tail -n 1)
          "$APKSIGNER" verify --print-certs "${{ steps.apk.outputs.path }}"

      - name: Upload APK artifact
        if: steps.ver.outputs.valid == 'true'
        uses: actions/upload-artifact@v4
        with:
          name: xledit-v${{ steps.ver.outputs.name }}
          path: ${{ steps.apk.outputs.path }}

      - name: Publish GitHub Release
        if: steps.ver.outputs.valid == 'true'
        uses: softprops/action-gh-release@v2
        with:
          tag_name: v${{ steps.ver.outputs.name }}
          name: xledit v${{ steps.ver.outputs.name }}
          files: ${{ steps.apk.outputs.path }}
          generate_release_notes: true

      - name: Upload build reports on failure
        if: failure() && steps.ver.outputs.valid == 'true'
        uses: actions/upload-artifact@v4
        with:
          name: build-reports
          path: |
            app/build/reports/**
            app/build/outputs/mapping/**

      - name: Remove keystore
        if: always()
        run: rm -f "$RUNNER_TEMP/release.jks"
```

Notes for the agent:
- The workflow contains **no test step and no debug build**.
- Always use `[vX.Y]` in the commit that should ship (e.g. `feat: form view [v1.0]`). Commits without it do nothing.
- `versionCode = major*10000 + minor*100 + patch` (patch ≤ 99, minor ≤ 99) → monotonic for sensible releases.
- If the AGP/Gradle versions are bumped, update `gradle-version` and the `platforms;android-NN` line together.
- Add `.gitignore` (build outputs, `local.properties`, `*.jks`, `.gradle/`, `.idea/`) and commit **no** `local.properties`.

---

## 14. Phased delivery (each phase ends in a compilable, CI-buildable tree)

Because the only feedback loop is CI, ship in this order and include `[vX.Y]` on the commit of each phase's completion (e.g. `[v0.1]`, `[v0.2]`…) so a signed APK is produced for manual verification.

| Phase | Scope | Done when (manual check) |
|---|---|---|
| **P0 Skeleton + CI** | Gradle files, version catalog, manifest, theme (Expressive), empty Home, icon, crash handler, workflow, ProGuard rules, README with secrets setup | `[v0.1]` commit produces a signed, installable APK that opens to Home |
| **P1 Core model + storage** | Domain model, `WorkingCopyStore`, `ProjectStore`, Koin wiring, AppResult/AppError | App creates, lists, renames, removes a dummy project and survives restart |
| **P2 Import** | CSV reader, XLSX reader, SAF open, intent filters, error handling, Home list | Open real `.csv` and `.xlsx` (dates, shared strings, multiple sheets) → project appears |
| **P3 Table view** | Grid, sticky headers, gutter, formats display, cell detail sheet, header-selection mode | Smooth scroll on 50k-row file; header range set and persisted |
| **P4 Filter/sort engine** | `ApplyFilterSortUseCase`, FilterSheet, status line, persistence | Filters/sort work in Table; counts correct |
| **P5 Form view** | Setup dialog, card list, header chips, detail screen, field editor, autosave/commit rules, back-to-table reflects edits | Edit a value, back to Table → updated; kill app → edit persists |
| **P6 Formats** | Long-press format sheet, date/int/custom/colours, column-wide application | Formatting applied across the column in both views |
| **P7 Delete tools + undo** | 3-dot actions, `RangeSpec`, `StructuralEditor`, undo/redo | All four delete tools + undo behave; header/format indices remap correctly |
| **P8 Export/Save** | XLSX writer, CSV writer, PDF engine, Save-to-source, share, lossy-save dialog | Exported xlsx opens in Excel/Sheets with formats; PDF A4 portrait/landscape fits width |
| **P9 Google Sheets** | Link parse, public fetch, auth, private fetch, upload/update, refresh | Public link opens; signed-in private sheet opens; upload creates/updates a sheet |
| **P10 Polish** | Motion, tablet two-pane, accessibility pass, empty states, Settings, crash-log screen, perf pass | Review against `mobile-android-design` checklist |

---

## 15. Manual QA checklist (human-run on device; **not** automated)

- Open: xlsx with dates/booleans/errors/merged cells/multiple sheets; csv with commas/semicolons/tabs, quotes, newlines in cells, BOM/UTF-16, windows-1252; empty file; corrupt file; 0-byte file; huge file (200k rows) — each shows content or a friendly error, never a crash.
- Google link: public, private (signed in / not signed in), malformed link, deleted sheet, no network.
- Table: header selection across partial range; filter by value list, text, number, date; sort asc/desc; tap cell → full text; rotation retains scroll and filters.
- Form: invalid head row/title col inputs; title blank rows; header chips sort/filter; detail with very long wrapped text; integer invalid → error & revert; date picker; long-press format; colours; focus-loss save; kill app mid-edit → value kept; back to Table shows new data.
- Delete tools: hidden, visible, column range `B:D`, row range `3-9`, list `2,4,6-8`, head row deletion, undo/redo.
- Export: xlsx round-trip (open exported file in Excel/Sheets), csv, PDF portrait & landscape with 3 / 15 / 40 columns, filtered export on/off; Save to original; SAF permission revoked; storage full.
- Process death (developer option "Don't keep activities"), dark mode, 200 % font scale, TalkBack basic traversal.

---

## 16. Known limitations to document in README (do not hide them)

- Charts, images, conditional formatting, data validation, pivot tables and macros are not preserved when saving/exporting xlsx.
- Formulas are retained until a structural edit (row/column deletion), after which they become values.
- Google private-sheet access requires the owner's own Google Cloud OAuth client (Testing mode, personal use); link-shared sheets work without sign-in.
- Table view is intentionally read-only; edits happen in Form view.

---

### Definition of done
A tagged commit (`[vX.Y]`) produces a **signed release APK** attached to a GitHub Release; every feature in §1 works per §6–§9; no code path throws to the UI per §11; no test code exists in the repository.
