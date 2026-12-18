# xledit

Android app (Kotlin + Jetpack Compose, Material 3 Expressive-inspired) to open `.xlsx`, `.csv`, and Google Sheets, inspect them in a read-only Table view with Excel-style filtering and sorting, edit rows in a mobile-friendly Form view with per-column formatting, and save or export to XLSX, CSV, PDF, or Google Sheets.

## Architecture

Single-module Android Clean Architecture (`presentation → domain ← data`) with Koin dependency injection:

- `core/`: `AppResult`, `AppError`, dispatchers, crash guard/log, column/range/colour utilities.
- `domain/`: pure Kotlin models, repository interfaces, `StructuralEditor`, filter/sort engine, and use cases (zero Android dependencies).
- `data/`: custom streaming `XmlPullParser` XLSX reader & `XmlSerializer` XLSX writer, encoding/delimiter-sniffing CSV reader/writer, A4 auto-fit PDF exporter (`PdfDocument` + `StaticLayout`), Google Sheets link/Drive REST client + Play Services auth, atomic JSON/gzip storage, SAF access, and repository implementations.
- `presentation/`: Material 3 theme, type-safe Navigation Compose, Home, Workbook Host, virtualized Table grid, Form list & detail editor, Format sheet, Delete tools, Export sheet, Settings, and Crash log viewer.

> Note: Automated installation of the `android-clean-architecture` skill did not complete during setup; standard Android Clean Architecture (`presentation → domain ← data`) was applied directly alongside `mobile-android-design` and `material-3-expressive`.

## Build & CI Setup (GitHub Actions)

Release APKs are built via `.github/workflows/release.yml` whenever a commit message contains `[vX.Y]` or `[vX.Y.Z]` (e.g. `feat: release [v1.0]`).

### Required Repository Secrets

Configure these in **GitHub → Settings → Secrets and variables → Actions**:

| Secret | Description |
|---|---|
| `KEYSTORE_BASE64` | Base64-encoded release keystore (`base64 -w0 release.jks` on Linux, `base64 -i release.jks` on macOS) |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Key password |

Create a release keystore once:

```bash
keytool -genkeypair -v -keystore release.jks -alias xledit -keyalg RSA -keysize 2048 -validity 10000
```

### Google Sign-In (Private Sheets & Upload)

Public / link-shared Google Sheets (`Anyone with the link`) work without sign-in. For private sheets and Drive upload:

1. Register an Android OAuth 2.0 client in Google Cloud Console for package `com.xledit.app` using the **release SHA-1** from `keytool -list -v -keystore release.jks`.
2. Enable the **Google Drive API** on that project.
3. Keep the OAuth consent screen in *Testing* mode and add your Google account as a test user.

## Known Limitations

- **XLSX fidelity:** Charts, images, conditional formatting, data validation, pivot tables, and macros are not preserved when saving or exporting `.xlsx` files.
- **Formulas:** Formulas are preserved until a structural edit (row or column deletion), after which sheet formulas are converted to their cached values.
- **Google private-sheet access:** Requires your own Google Cloud Android OAuth client (Testing mode, personal use); link-shared sheets work without sign-in.
- **Table view:** Intentionally read-only; cell editing happens in Form view.
