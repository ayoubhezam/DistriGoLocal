# DistriGo on Kotlin Multiplatform: Android now, Windows desktop next, iOS later — report and plan

Status: **report only, written 2026-11-23 from a review of the whole project. No code written or moved. The
decisions in §11 (K1–K9) are my recommendations and wait for the owner; nothing starts before his word.**

The review covered all 628 Kotlin files under `app/src/main/java/com/distrigo/app` (111 748 lines), the 210 test
files, the Gradle files, the resources, `docs/sync_plan.md`, `docs/license_architecture.md` and
`docs/print_architecture.md`. Library facts were checked online on 2026-11-23 (§12).

---

## 0. In one screen

- **The data side is closer to multiplatform than it looks.** Models are plain Kotlin. Of about 400 DAO methods,
  only three block; the rest are `suspend` or `Flow`. The ledger, change-tracking, tombstone and license-gate
  triggers are plain SQL strings. Text already travels as `UiText`, without a `Context`. What ties the data layer to
  Android is Room's Android-only APIs (`SupportSQLiteDatabase`, `SimpleSQLiteQuery`, `withTransaction`, `Cursor`:
  about 370 references), `Context`/`Uri` for files, WorkManager, the Keystore and the Bluetooth and Canvas printing
  code.
- **The UI side is where business logic leaks.** The save flows of Achats, Dépôt vente, Tournée vente and Chargements
  validate, total and build their payloads inside composables (`PurchaseFormNavGraph.kt`, `VenteFormNavGraph.kt`,
  `TourneeVenteFormNavGraph.kt`, `ChargementNavHost.kt`). Repositories take and return untyped
  `Map<String, Any?>` (78 places). `ProductRepository` is one 2 262-line class with about 168 functions covering
  eight areas. `MainActivity` holds the app shell's state.
- **Recommendation: share the UI too, with Compose Multiplatform.** The app is already 100% Jetpack Compose with
  Material 3, which is the API Compose Multiplatform exposes. Writing a second UI would double the most expensive
  part of the app: 67 000 lines of screens, 2 619 strings in French and Arabic, and RTL checks.
- **Path:** clean inside the current Android app first (phases A1–A7, no module, no schema change), then move into
  KMP modules with Android as the only target that ships (B1–B6), then build the desktop app (C1–C6). Each phase
  keeps the Android app and DistriGo Solo working, tested and with the same data.
- **First visible milestone:** a Windows window that opens a `.distrigo` backup made on the phone and shows every
  screen in French and Arabic (end of C1), after roughly 70–110 focused working days. A desktop app worth handing
  to a user (account, license, printing, backups, installer) comes after about 90–140 days (§10).
- **The one product point to settle early:** until sync exists, the desktop and a phone are **two separate
  databases**. A desktop before sync is "DistriGo Solo on a PC", or a phone backup opened on a PC (§6.3, K7).

---

## 1. Current state

### 1.1 Size and shape

One Gradle module `:app` (plus `:baselineprofile`), Kotlin 2.0.21, AGP 8.12.3, Compose BOM 2024.09, Room 2.7.2 with
KSP, Hilt 2.56, Navigation Compose 2.8.4, WorkManager 2.10. `DATABASE_VERSION = 70`.

| Area | Lines | What it holds |
|---|---|---|
| `ui/` | 73 300 | 39 packages, 60 Hilt ViewModels, 24 navigation files, design system |
| `data/` (all) | 35 500 | Room (45 tables, 34 DAOs, 1 421 lines of migrations), repositories, backup, cloud backup, license, auth, print, import/export, images |
| `MainActivity` + `DistriGoApplication` | 1 290 | the app shell, startup |
| `core/`, `di/`, `diagnostics/` | 1 600 | formats, locale, `UiText`, Hilt modules, crash/ANR reports |
| Resources | 2 619 strings + 108 plurals, in `values` and `values-ar` | 32 `strings_<section>.xml` files, 3 fonts, 27 vector drawables, 5 webp, `wilayas.json` |
| Tests | 914 JVM tests (139 files, none imports `android.*`), 416 instrumented tests (71 files) | DB, migrations, backup, license, reports |

### 1.2 What is already ready to share

| Piece | Where | Why it helps |
|---|---|---|
| Models | `data/model/*` (48 files) | Pure Kotlin. Only `Amount`, `Quantity` and `PaymentState` use `BigDecimal`; 6 files use `java.time`; one uses Gson. |
| DAOs | `data/local/dao/*` | About 400 methods; only `AppMetaDao.get`, `putAll` and `hasBusinessData` block. Room KMP requires suspend or Flow outside Android. |
| Entities | `data/local/entity/*` | Dates are stored as `String` / `Long`, with no Java types and only one TypeConverter (`IncentiveConverters`). |
| Triggers | `StockLedger.kt`, `ChangeTracking.kt`, `DeviceTracking.kt`, `LicenseWriteGate.kt`, `DocumentNumbers.kt` | SQL text. No collation `LOCALIZED`/`UNICODE`, no FTS: they run on any SQLite. |
| Text without `Context` | `core/text/UiText.kt`, `UserFacingException`, `refuse()` | A repository already refuses with a resource id, not a sentence. Only the resolver is Android. |
| Navigation by intent | `ui/navigation/DrillDown.kt` | `DrillTarget` says *what* to open, never a route. Platform-neutral. |
| Two-layer rules | `StockPolicy` + `DepotStockGuard`, `LicensePolicy` + `LicenseWriteGate` | Policies are pure; the rules sit in the database. |
| Seams | `PrinterTransport`, `CloudBackupProvider`, `AutoBackupAlerts`, `BackupJobNotifier`, the billing gateway (`FakeBillingGateway`) | Interfaces with an Android implementation: the pattern the plan generalises. |
| DI | `di/AppModule.kt`, `AccountModule.kt`, `CloudBackupModule.kt` | Repositories are built in `@Provides` functions and carry no Hilt annotation. Swapping the DI tool does not touch them. |
| HTTP | `AuthApi`, `FunctionCalls`, `LicenseClient`, `CodesAdminClient`, `DriveClient` | OkHttp + Gson, with no Android import. They run on the desktop JVM as they are. |
| Print engine | `data/print/lang/ThermalLayout.kt`, `ThermalRaster.kt`, `EscPosRenderer.kt`, `PageRenderers.kt`, `PrinterCodePage.kt`, `transport/TcpTransport.kt` | Pure Kotlin/JVM. Only drawing (`CanvasReceiptRenderer`, `ReceiptRasterizer`) and Bluetooth are Android. |

### 1.3 Business logic inside UI classes

| File | What lives there | Where it belongs |
|---|---|---|
| `ui/navigation/PurchaseFormNavGraph.kt` (1 242 lines) | The bon's save: refuses missing products and fractional pièces, parses « Montant payé », asks about an advance, builds each line as a `mapOf("product_id" to …)`, takes `LocalDate.now()` as the bon's date (≈ l. 1118–1198); quick-create of a supplier from a raw map (≈ l. 378–400) | A `SavePurchase` use case behind `PurchaseFormSessionViewModel` |
| `ui/navigation/VenteFormNavGraph.kt` (817), `TourneeVenteFormNavGraph.kt` (722), `ChargementNavHost.kt` (457) | The same `doSave` / `requestSave` pattern: `Amount.paidOrNull`, `advanceOf`, line maps (Vente l. 694–760, Tournée l. 621–690, Chargement l. 313) | `SaveVente`, `SaveTourneeVente`, `SaveChargement` use cases |
| `ui/products/ProductFormScreen.kt` (1 361) | Field rules (name and barcode required, prices > 0, a code typed twice), the product payload as a map, the « marge » warning, and routing an error to a field by searching its text (`error.contains(barcode)`) | A `ProductInput` validated in the ViewModel; errors as types, not text |
| `ui/ventes/VentesScreen.kt` (l. 730–760), `ui/purchases/PurchaseOrderDetailScreen.kt` (l. 167–178), `ui/components/ReceiptData.kt`, `NumberToWordsFr.kt` | The receipt is assembled in composition (pack sizes read through a `produceState`) and amounts are written in words | A `ReceiptBuilder` in `data/print`, beside the layout engine that prints it |
| `ui/tournees/TourneesScreen.kt` (1 791) | Filters and groups the tournée's ventes and counts visited clients in the screen (≈ l. 631–648, 1246) | `TourneeViewModel` state |
| Screen files | Cart models declared beside the composables: `VenteCartItem` (`VenteFormScreen.kt:53`), `CartItem` (`PurchaseFormScreen.kt:46`), `TourneeVenteCartItem`, `ChargementCartItem` | Model files next to their ViewModels |
| `MainActivity.kt` (1 147) | The app shell's state: entry decision (`EntryPolicy`), account initials and photo, license state, policy and banner (in `SharedPreferences`), onboarding follow-up, the « autre entreprise » dialog, Back-to-exit, the Plus drawer's gestures | An `AppShellViewModel` and a shared `AppRoot` composable; the activity keeps only Android duties |
| `ui/retours/NewRetourViewModel.kt` (l. 200–276), `RetourClientViewModel`, `RetourFournisseurViewModel` | Read DAOs directly through `AppDatabase`, and compute returnable quantities (purchased − returned) in the ViewModel | `RetourClientRepository` / `RetourFournisseurRepository` |
| `ui/settings/data/DataBackupViewModel.kt`, `ExportViewModel.kt` | Read `appMetaDao` / `businessSettingsDao` / the database directly | Their repositories |
| 37 UI files | Import `data.local` entities or DAO row types | Models, or the rows moved out of `data.local` |
| 7 ViewModels with `@ApplicationContext` | `DashboardViewModel` (SharedPreferences), `ReceiptPrintViewModel`, `CloudBackupViewModel` (WorkManager, PendingIntent), `DataBackupViewModel` (notification permission, `Uri`), `ExportViewModel` (FileProvider, SAF), `ImportViewModel` (`Uri`), `PrinterSelectionViewModel` | Platform services injected through interfaces (§2.3) |
| Logic files in `ui/` | `common/ListFilters.kt`, `DraftFiltering.kt`, `DraftSelection.kt`, `DraftAutosave.kt`, `products/ProductListFilters.kt`, `PriceHistoryModel.kt`, `purchases/PurchaseProductFilters.kt`, `PurchaseCartDefaults.kt`, `ReopenOrder.kt`, `rapports/SalesBuckets.kt`, `DebtorListQuery.kt`, `mouvements/MovementFilters.kt`, `onboarding/EntryPolicy.kt` | Fine as shared presentation logic. `EntryPolicy` loses its `Context`. |

Also: 14 ViewModels expose `onSuccess` / `onError` lambdas and report errors as `String`. That works in KMP, but it
is why `ProductFormScreen` has to match error text. Moving to typed results is part of A2, only where it removes
such matching.

### 1.4 Android inside the data layer

| Concern | Where | Count |
|---|---|---|
| `ProductRepository` | `data/ProductRepository.kt` (package `data.repository`): catalogue, suppliers and their ledger, purchases, ventes, clients and their ledger, chargements, movements, tournées, secteurs | 2 262 lines, ~168 functions |
| Untyped payloads | `addProduct(product: Map<String, Any?>)` (l. 427), `addSupplier` (l. 837), `createPurchaseOrder(order: Map…)` (l. 950), `createVente(items: List<Map…>)` (l. 1336), `addClient` (l. 1686), `createChargement` (l. 1770); also `ChargeRepository`, `PerteRepository`, `InventoryRepository`, `RetourClient/FournisseurRepository`, `DepotStockGuard`, `LineQuantities` | 78 `Map<String, Any?>` in `data/` |
| Android resources | `R.string` / `R.plurals` through `UiText` and `refuse()` in ~40 data files: `ListWords` 88, `ImportPlanner` 60, `LicenseClient` 31, `ProductRepository` 30, `LicensePolicy` 29, `PrinterGate` 23 | ~450 refs |
| `Context` | backup, cloud backup, license, print, image, geo, maintenance, `AppDatabase.getDatabase(context)` | 45 files |
| Old SQLite API | `SupportSQLiteDatabase` (Migrations, ChangeTracking, DeviceTracking, DocumentCounterMarks, LicenseWriteGate, StockLedger…), `SimpleSQLiteQuery`/`SupportSQLiteQuery`, `@RawQuery`, `withTransaction`, `Cursor`, `openHelper` | 90 / 105 / 24 / 87 / 53 / 11 |
| Raw database files | `android.database.sqlite.SQLiteDatabase.openDatabase` in `DatabaseSnapshot`, `RestoreInstaller`, `RestorePreparer`, `RestoreBusiness`, `RestoreStockRule`, `DocumentCounterMarks` | 7 places |
| Files through SAF | `Uri`, `ContentResolver`, `DocumentsContract` in `BackupCreator`, `BackupInspector`, `BackupFolder`, `RestoreCoordinator`, `RestorePreparer`, `AutoBackupRunner` | 6 files |
| Background jobs | WorkManager: 6 `@HiltWorker`s and 3 schedulers (auto backup, cloud backup, license check-in, grace, reminder, backup now) | 9 files |
| Device trust | `DeviceKey` and `SessionStore` (Android Keystore), `AndroidDeviceFacts` (`ANDROID_ID`), `TrustedClock` (`SystemClock`), `DeviceIdentity` (`noBackupFilesDir`) | license and auth |
| Notifications | `CheckInAlerts`, `AutoBackupAlerts`, `CloudBackupAlerts`, `ui/settings/data/BackupJobNotifications` (provided from `di/AppModule`) | 4 files |
| Printing | Bluetooth (`BluetoothSppTransport`, `BluetoothScanner`, `PrinterGate`), Wi-Fi (`WifiInfoProvider`), drawing (`CanvasReceiptRenderer`, `ReceiptRasterizer`: `StaticLayout` for Arabic shaping and bidi) | 6 files |
| JVM-only (fine on desktop, not on iOS) | `java.time` (135 files, 40 of them in models/repositories/database), `BigDecimal` (Amount, Quantity, PaymentState, MoneyFormatter), `java.text.Collator`/`Normalizer` (sorting, accent-free search), `java.security`/`javax.crypto` (license, backup encryption), Gson (27 files, including the drafts' `items_json`), `javax.xml` (XlsxReader) | — |

### 1.5 Networking

Supabase is called over HTTPS with OkHttp and Gson, without an SDK (`FunctionCalls`, `AuthApi`, `LicenseClient`,
`CodesAdminClient`), and Google Drive over its REST API (`DriveClient`). Only the sign-in pieces are Android:
Credential Manager + Google ID (`ui/account/GoogleSignIn.kt`), the Drive Authorization API (`DriveAuthorizer`), Play
Billing (`PlayBillingGateway`). `ConnectivityObserver` (in `ui/common`) uses `ConnectivityManager`.

---

## 2. Target structure

### 2.1 Modules

```
DistriGo/
├─ build-logic/                 convention plugins: kmp-library, compose-multiplatform, android-app, desktop-app
├─ shared/
│  ├─ core/                     KMP, commonMain only: models, rules and policies (Amount, Quantity, ProductUnit,
│  │                            PaymentState, StockPolicy, LicensePolicy, later RolePolicy), UiText, ids, dates
│  ├─ data/                     KMP: Room database (entities, DAOs, migrations, triggers), repositories and use
│  │                            cases (every write path, with the ledger and the guard), backup format, import and
│  │                            export, print layout engine, license verification, HTTP clients, platform-service
│  │                            interfaces (§2.3)
│  ├─ ui/                       Compose Multiplatform: design system, screens, ViewModels, navigation, DrillDown,
│  │                            composeResources (FR/AR strings, plurals, fonts, drawables)
│  └─ sync/                     later (S4 of docs/sync_plan.md): marks, push, pull, apply
├─ app/                         the Android application, name and applicationId unchanged (com.distrigo.app):
│                               MainActivity, Application, WorkManager workers, CameraX + ML Kit, maps, Credential
│                               Manager, Play Billing, Bluetooth, notifications, FileProvider, manifest
├─ desktopApp/                  Compose Desktop: main(), window, tray, MSI installer, Windows printing, keyboard
│                               scanner, browser sign-in, DPAPI, local folders
├─ desktop/firebird-bridge/     later, JVM only: Jaybird (§6.4)
├─ iosApp/                      later: Xcode project hosting the shared UI
├─ baselineprofile/             unchanged, still targets :app
└─ supabase/, tools/, docs/
```

Why this split:

- **AGP 9 requires it.** From AGP 9 the Kotlin Multiplatform plugin no longer shares a module with
  `com.android.application`. Shared code goes in modules using `com.android.kotlin.multiplatform.library`, and the
  application stays a separate Android module (§12).
- **`:app` keeps its name and its `applicationId`.** Same install, same data folder, same database file
  (`databases/distrigo`), same Play listing, same `:baselineprofile` target, same paths for the tools.
- **Four shared modules, not twenty.** One developer, one laptop: more modules cost build configuration and Gradle
  memory. `core` stays separate because it compiles in seconds and carries most of the 914 JVM tests. `ui` stays
  separate because Compose compilation is the slow, memory-hungry part (see `gradle.properties`), and a data change
  should not recompile 67 000 lines of screens.
- **Packages do not change.** Files move with `git mv` and keep `com.distrigo.app.*`, so history and imports stay
  readable.
- **Use cases only where logic exists.** One class per write flow that today lives in a composable or in
  `ProductRepository` (`SaveVente`, `SavePurchase`, `ReceivePurchase`, `SaveChargement`, `SaveRetour`, `SavePerte`,
  `CountInventory`…), taking a typed command. There is no use case for every read and no repository interface for
  every DAO: that ceremony would buy nothing here.

### 2.2 Source sets

| Source set | Holds | Libraries |
|---|---|---|
| `commonMain` | `core` entirely; in `data`: entities, DAOs, `AppDatabase`, migrations, triggers, repositories, use cases, draft JSON; all of `ui` | Room (KMP), kotlinx-coroutines, kotlinx-datetime, kotlinx-serialization, Paging (common + compose), Compose Multiplatform, lifecycle-viewmodel, navigation |
| `jvmShared` (an intermediate source set for the Android and desktop targets) | What is JVM today and costs nothing to keep for Android + desktop: backup/restore file code, cloud backup crypto (`javax.crypto`), license token verification (`java.security`), HTTP clients (OkHttp + Gson), XLSX reader/writer, print renderers (`java.io`, `java.nio`), image store, ZXing QR | OkHttp, Gson, ZXing core, JDK |
| `androidMain` | Android implementations of the platform services: Keystore, `ANDROID_ID`, SAF, WorkManager, notifications, Bluetooth SPP, Canvas/StaticLayout drawing, `AndroidSQLiteDriver` | AndroidX |
| `desktopMain` (JVM) | Windows implementations: `%LOCALAPPDATA%` folders, DPAPI, Windows print spooler, in-process job timer, tray notifications, Skia receipt drawing, `BundledSQLiteDriver` | JDK, Compose Desktop, JNA |
| `iosMain` (later) | Replaces `jvmShared` piece by piece (§8, phase I) | Ktor Darwin, cryptography-kotlin, … |

This is my recommendation K5: **pay the iOS cost now only where it is cheap now and expensive later**, in the models,
rules, database and screens, which are `commonMain` from the first day. The JVM-only pieces wait in `jvmShared`
until iOS starts. A shared Android + desktop source set has to be declared by hand in the hierarchy; check it with
the AGP 9 KMP plugin in P0's spike.

### 2.3 Platform services: interfaces first, `expect/actual` for small things

Services are **interfaces in `shared/data` commonMain, implemented in each app and injected**. They can be faked in
tests, and a desktop implementation can arrive later than the interface. `expect/actual` is kept for small pure
functions and for what Room requires.

| Interface (new unless named) | Android | Desktop | Replaces today |
|---|---|---|---|
| `AppDirs` (files, noBackup, cache, databases) | `Context.filesDir`… | `%LOCALAPPDATA%\DistriGo\…` | 45 files reading `Context` for a folder |
| `KeyValueStore` | SharedPreferences (same files, so nothing is lost) | a properties file or DataStore | `AppLanguage`, Dashboard prefs, `LICENSE_UI_PREFS`, `OnboardingIntro` |
| `SecureStore` (seal small secrets) | Keystore AES (as `SessionStore`) | Windows DPAPI | refresh token, backup keys, clock anchor |
| `DeviceKeyProvider` | Keystore EC key + attestation (`DeviceKey`) | software EC key sealed with DPAPI (§5, K6) | `DeviceKey`, `AndroidDeviceFacts` |
| `TrustedClockSource` | `elapsedRealtime`, boot count | `GetTickCount64` through JNA, boot time | `TrustedClock`'s clocks |
| `BackgroundJobs` | WorkManager | coroutine timer while the app runs, catch-up at start | 3 schedulers, 6 workers |
| `Alerts` | notifications | tray notification (`TrayState.sendNotification`) | `AutoBackupAlerts`, `CloudBackupAlerts`, `CheckInAlerts`, `BackupJobNotifier` |
| `DocumentAccess` (open/save a stream chosen by the user) | SAF `Uri` | `java.nio` paths + file chooser | backup, export, import |
| `PrinterTransport` (exists) + `PrinterDiscovery` | Bluetooth SPP, TCP | TCP, Windows spooler (RAW), COM port | `BluetoothSppTransport`, `BluetoothScanner` |
| `ReceiptRasterizer` | Canvas + StaticLayout | Skia Paragraph (HarfBuzz + ICU, like Android) | `CanvasReceiptRenderer`, `ReceiptRasterizer` |
| `PdfWriter` | `PdfDocument` | PDFBox/OpenPDF, or Skia's PDF backend if Skiko exposes it | `ReceiptPdfGenerator`, `CodeCardsPdf` |
| `ImageCodec` (decode, resize, EXIF upright) | Bitmap | Skia / ImageIO | `ImageCapture`, `PhotoPicker`, `ImageBackfill` |
| `Share` | share sheet, WhatsApp intent, dialer | open the folder, `wa.me` link in the browser, copy | 15 `Intent` uses in UI |
| `GoogleAuth` | Credential Manager | system browser + loopback redirect, PKCE | `GoogleSignIn`, `DriveAuthorizer` |
| `Billing` (exists as a gateway) | Play Billing | none: the license comes from the account | `PlayBillingGateway` |
| `Connectivity` | ConnectivityManager | a reachability check | `ConnectivityObserver` |
| `Logger` | `android.util.Log` | a file log | `Log` in data and UI |
| UI slots: `BarcodeScanner`, `MapView`, `LocationPicker`, `PhotoSource` | CameraX + ML Kit, Google Maps / osmdroid | keyboard scanner field, map in the browser (§6.2) | `BarcodeScannerScreen`, `TourneeMap`, the two map pickers |

`expect/actual`: `AppDatabaseConstructor` (Room), `roundHalfUp(value, scale)` (BigDecimal on the JVM, so amounts
round exactly as today), `TextCollation` (Collator / Normalizer), `sha256`, `randomUuid`, `formatDate` in the
user's language.

### 2.4 The UI: shared, with Compose Multiplatform

**Recommendation K1: one UI, in `shared/ui`, with Compose Multiplatform.** Reasons, from this project:

1. **Same API.** Every screen is Jetpack Compose + Material 3, and Compose Multiplatform exposes the same
   `androidx.compose.*` packages. On Android its artifacts resolve to Google's Compose, so the phone's rendering and
   frame rate do not change. Most of the 67 000 UI lines move as files, not as a rewrite.
2. **The expensive part is written once.** The FR/AR wording (2 619 strings, the glossary, the review tool), the RTL
   rules (`layoutEnd()`, `ltrIsolate()`, AutoMirrored icons), the design system (`BrandComponents`, `Ds*`) and the
   drill-down all stay single.
3. **iOS later uses the same screens.** Compose on iOS has been stable since Compose Multiplatform 1.8.

What stays per platform: the platform slots of §2.3 (camera, maps, photo source, pickers, share, permissions); the
app shells (`MainActivity` / desktop `main()` / iOS host); and **layouts for wide windows**. The desktop first runs
the phone screens in a resizable window, which gives a working app early. Then the main screens get wide layouts
through window size classes (`material3-adaptive` is multiplatform): list + detail side by side, tables for Produits,
Ventes, Achats and Clients, keyboard shortcuts. They are the same ViewModels with a second layout, not a second app.

Writing the desktop UI separately (Compose Desktop alone, or JavaFX) is not recommended: two UIs to keep in step,
in two languages, for one developer.

---

## 3. Dependencies

| Library (today) | Works in KMP? | For Android + desktop | For iOS (later) | When |
|---|---|---|---|---|
| **Room 2.7.2** (KSP) | Yes, through the `SQLiteDriver` APIs. **Room 3.0** (`androidx.room3`, stable 3.0.3, Sept 2026) is KMP-first: no `SupportSQLiteDatabase`, `Cursor` or `Observer` APIs, suspend-only DAOs off Android, KSP only. Room 2.x is in maintenance. | A7: driver APIs on Room 2.8 (`AndroidSQLiteDriver`, the same framework SQLite as today). B3: Room 3. Desktop: `BundledSQLiteDriver`. | same, `BundledSQLiteDriver` | A7, B2, B3 |
| SQLite on desktop | — | `androidx.sqlite:sqlite-bundled` (ships SQLite for Windows x64) | same | C1 |
| **Paging 3.3.6** (+ compose) | Yes: paging-common and paging-compose ship JVM-desktop artifacts (3.5.1 stable) | the custom PagingSources stay; `@RawQuery` takes `RoomRawQuery` | same | B2 |
| **Hilt 2.56** | **No** (Dagger is Android/JVM; Hilt is Android) | **Koin** (recommended, K2): runtime DI, `koin-compose-viewmodel`, `workerOf` for WorkManager, `verify()` checks the graph in a unit test. **Metro** 1.x (compile-time, Hilt-like, KMP) is the alternative if build-time checking matters more: it is a compiler plugin tied to each Kotlin version. | same | B5 |
| **Lifecycle ViewModel 2.7 / runtime-compose** | Yes (2.8+ is KMP: ViewModel, `viewModelScope`, `SavedStateHandle`, `collectAsStateWithLifecycle`) | JetBrains `org.jetbrains.androidx.lifecycle` artifacts | same | P0 (upgrade), B5 |
| **Navigation Compose 2.8.4** (string routes, nested graphs, graph-scoped ViewModels) | Yes: JetBrains `org.jetbrains.androidx.navigation:navigation-compose`, the same API. Navigation 3 is multiplatform since Compose Multiplatform 1.10, but its 1.2 line is still pre-release, and it is a different model. | **Keep the Navigation 2 API** on the KMP artifact (K3); move routes to type-safe `@Serializable` routes section by section; consider Navigation 3 only after the move | same | B5 |
| **Compose BOM 2024.09, Material 3, material-icons-extended** | Yes: Compose Multiplatform (1.12 stable Aug 2026, 1.13 in beta), Material 3, icons | `org.jetbrains.compose` plugin | same | B4–B6 |
| **Coil 2.5** | Coil 3 is KMP | Coil 3 (2 files use Coil) | same | B5 |
| **Gson 2.8.5** (27 files) | JVM only | keep in `jvmShared`; the drafts' `items_json` moves to kotlinx-serialization in A6 because the draft repositories go to `commonMain`, with golden-JSON tests so existing drafts still open | kotlinx-serialization everywhere | A6, then I |
| **OkHttp 4.12** | JVM only (works on desktop) | keep for today's clients; **new code (sync) on Ktor client** with the OkHttp engine | Ktor Darwin engine | S4, then I |
| **kotlinx-coroutines 1.7.3** | Yes | upgrade (≥ 1.9 for current libraries) | same | P0 |
| **java.time** (135 files) | No (JVM) | kotlinx-datetime in models, rules and repositories (A6); `java.time` formatting kept behind `formatDate` | same | A6 |
| **BigDecimal** | No (JVM) | `expect fun roundHalfUp`, JVM actual = BigDecimal (same results) | a decimal library or own rounding, tested against the JVM results | A6, I |
| **java.text Collator / Normalizer** | No (JVM) | `TextCollation` expect/actual | `NSString` | A6, I |
| **java.security / javax.crypto** | No (JVM) | stay in `jvmShared` (license ES256, AES-GCM backups, HMAC) | cryptography-kotlin | I |
| **WorkManager 2.10** + hilt-work | Android only | `BackgroundJobs` interface; WorkManager on Android, an in-process timer on desktop | BGTaskScheduler | A5 |
| **CameraX 1.6 + ML Kit barcode** | Android only | Android slot; desktop: USB scanners type like a keyboard (§6.2) | AVFoundation / VisionKit | B6, C2 |
| **ZXing core 3.5.3** (QR) | JVM | `jvmShared` | a KMP QR library | I |
| **Bluetooth printing** (own code) | Android only | `PrinterTransport` per platform; TCP shared on the JVM | BLE only (classic SPP needs MFi on iPhone) | C2, I |
| **Image storage** (`ImageStore`, `img:<sha256>`) | JVM file code | `jvmShared` with `AppDirs`; decoding through `ImageCodec` | Okio / kotlinx-io | A5 |
| **Google Drive backup** | REST client is JVM; authorization is Play services | `DriveClient` reused; desktop OAuth with a desktop client id and loopback redirect | same REST over Ktor | C6 |
| **Credential Manager / Google ID** | Android only | `GoogleAuth`: Supabase OAuth through the browser on desktop | Sign in with Apple required beside Google on iOS | C3 |
| **Play Billing 8** | Android only | Android only; desktop shows the account's license | StoreKit | — |
| **Google Maps compose, osmdroid, play-services-location** | Android only | `MapView` slot; desktop v1 opens a position in the browser; MapLibre Compose to evaluate later | MapKit / MapLibre | C4 |
| **License code** (`data/license`) | Policy and state are pure; verification is JVM; device key and clock are Android | split along §2.3 | App Attest | A5, C3 |
| Diagnostics (crash, ANR, StrictMode) | Android | desktop: uncaught-exception handler writing the same report format | — | C5 |

---

## 4. Resources: French, Arabic and RTL across platforms

**Where.** The 32 `strings_<section>.xml` files, the plurals, the three fonts (Cairo, IBM Plex Sans Arabic, Plus
Jakarta Sans), the vector drawables and the webp images move to `shared/ui/src/commonMain/composeResources/`
(`values/`, `values-ar/`, `font/`, `drawable/`). It is the same XML format with the same names: one place, read by
Android, desktop and later iOS. Android-only resources stay in `app/src/main/res`: launcher icons, `app_name`,
`locales_config.xml`, backup rules, `file_paths.xml`, notification icons.

**What the move changes** (scripted, checked by a test):

| Item | Count | Change |
|---|---|---|
| `R.string.x` / `R.plurals.x` in code | 4 227 refs | `Res.string.x` / `Res.plurals.x` |
| `stringResource` / `pluralStringResource` | 2 444 calls | same name, import from `org.jetbrains.compose.resources` |
| Non-positional `%s` / `%d` | 145 | **must become `%1$s` / `%1$d`**: Compose Multiplatform fills positional placeholders only |
| `\'` escapes | 3 263 | to check in the spike, with a test that writes every string both ways and compares |
| Arabic plurals (six forms) and French `many` | 108 plurals | to check in the spike against CLDR rules |
| `UiText.Res(@StringRes Int)` | the whole data layer | `UiText.Res(StringResource)`. Writing outside Compose (`AppStrings.write`, notifications, `UserFacingException.message`) uses Compose resources' `getString`, which is `suspend`: workers already are; the exception message reads it with a blocking call on the JVM |

**Language choice.** It stays a choice of the device, never automatic (D1 of `i18n_rtl_plan.md`).
- Android: unchanged (`LocaleManager` from Android 13, the stored choice before). Compose Multiplatform resources
  read the activity's configuration, so the per-app language should keep working. That is to prove in the spike on
  Android 12 and 14.
- Desktop: the choice is stored in `KeyValueStore`; at start, and on a change, the app sets the resource environment's
  locale (Compose Multiplatform documents a customizable resource environment) and provides
  `LocalLayoutDirection = Rtl` for Arabic. A change rebuilds the root composition, as the activity is recreated today.
- Digits stay 0–9 (`WesternDigits`): on desktop, `Locale.setDefault` uses the same Latin-digit locale the activity
  builds today.

**RTL.** It is Compose's own `LayoutDirection`, identical on desktop and iOS. `layoutEnd()`, `ltrIsolate()`,
`BidiText`, `MirrorInRtl` and `Icons.AutoMirrored` are plain Compose and move as they are. Desktop text is shaped by
Skia with HarfBuzz, so Arabic joins correctly. `ArabicWeightFont.kt` uses `android.graphics`: it gets a common
version.

**Tools and rules that follow the files:** `tools/i18n/catalog.py` and `apply.py` (the `app/src/main/res` paths),
`HardcodedTextGuardTest` and `MoneyFormattingGuardTest` (source paths), the test helper `FrenchStrings` (it reads
`R.string` by reflection today, and will read the composeResources XML). The CLAUDE.md rule "French and Arabic
written together" stays; only the path changes. What stays French (receipts, PDFs, WhatsApp, exports, import
templates, Administration) does not change.

---

## 5. What stays platform-specific

| Concern | Android (today) | Desktop (Windows) | iOS (later) |
|---|---|---|---|
| Thermal printers | Bluetooth SPP, TCP 9100; ESC/POS, TSPL, CPCL | the same renderers. Transport: USB printers through the Windows spooler in RAW mode (`javax.print`), network printers over TCP (`TcpTransport` as it is), Bluetooth printers paired as a COM port (jSerialComm) | BLE printers only |
| Drawing a receipt (Arabic names, bidi) | Canvas + `StaticLayout` | Skia Paragraph (HarfBuzz + ICU) behind `ReceiptRasterizer`; the 1-bit raster (`ThermalRaster`) is shared | Core Text / Skia |
| A4 documents | `PdfDocument`, Android print framework | PDF + the Windows print dialog | UIKit printing |
| Camera, scanner | CameraX + ML Kit | USB/Bluetooth scanners in keyboard mode: a scan arrives as fast keystrokes ending with Enter. One shared "scan field" detects it, so the scanner works in every search and picker | VisionKit |
| Photos | camera, gallery, EXIF | file chooser, drag and drop | PhotosPicker |
| Files and backups | SAF, auto-backup folder, `noBackupFilesDir` | real folders, the auto-backup folder anywhere on disk (or a USB stick) | Files app |
| `.distrigo` format | — | **the same file**: a phone backup restores on the PC and back, since one shared schema guarantees the same `DATABASE_VERSION` on both | same |
| Background jobs | WorkManager, no foreground service (Play rule) | runs while the app is open, catches up at start; Windows Task Scheduler only if a backup must run with the app closed | BGTaskScheduler |
| Notifications | channels | tray notifications | UNUserNotificationCenter |
| Device identity | `DeviceIdentity` in `noBackupFilesDir`, `ANDROID_ID` as a hint | an id in `%LOCALAPPDATA%` (not roaming), `MachineGuid` as a hint | `identifierForVendor` |
| License device key | Keystore key with hardware attestation + Play Integrity, checked by the server | **no attestation on a PC without real TPM work**: a software key sealed with DPAPI, so the server gets weaker proof. Proposed: a `platform` claim, a shorter offline window, a counted seat (K6, server change) | App Attest |
| Trusted clock | `elapsedRealtime`, boot count | `GetTickCount64` + boot time through JNA; the floor logic is shared | `systemUptime` |
| Sign-in | e-mail, code, Google through Credential Manager | e-mail, code, Google through the browser (PKCE, loopback) | + Sign in with Apple |
| Subscription | Play Billing | none in the app: the license comes from the business account | StoreKit |
| Maps, GPS | Google Maps, osmdroid, fused location | positions recorded on the phone; the desktop shows them (browser first, embedded map later) | MapKit |

---

## 6. Desktop specifics

### 6.1 What the JVM gives

The desktop app is a JVM program, so everything already written for the JVM runs there unchanged: OkHttp, Gson,
`java.time`, `javax.crypto`, the XLSX reader and writer, ZXing, the print renderers and `TcpTransport`. It also opens
what a phone cannot: JDBC drivers (Jaybird for Firebird, §6.4, and later other POS databases), PDFBox, large Excel
exports, the full file system, and an embedded HTTP server (Ktor server) on the shop's Wi-Fi if a local hub is ever
wanted. The cost: the installer carries a Java runtime (about 100 MB) and the app uses 300–500 MB of RAM. Startup is
helped by Compose Multiplatform 1.13's AppCDS/AOT caching.

### 6.2 Work that exists only on desktop

| Item | Note |
|---|---|
| Data folder | `%LOCALAPPDATA%\DistriGo\` (databases, files, images, no-backup), never roaming |
| One instance | a lock file: two windows must never open the same database |
| Window | size and position remembered; minimum width = one phone column |
| Keyboard | Enter / Échap / Ctrl+F / Ctrl+N; the scan field (§5); Tab order in forms |
| Printing | thermal (spooler RAW, TCP, COM) and A4 (PDF + print dialog); the printer setup screen gets a desktop variant |
| Maps | v1: « Voir sur la carte » opens the browser; embedded map (MapLibre Compose) evaluated in C4 |
| Packaging | MSI through `jpackage` (Compose `packageMsi`); a code-signing certificate, or Windows SmartScreen warns on every install |
| Updates | an update check against the website (or a tool such as Conveyor); the DB migrates at first open, as on the phone |
| Diagnostics | the crash report format of `diagnostics/`, written by an uncaught-exception handler |
| Hardware for tests | one Windows machine with a USB thermal printer and a USB scanner; the owner's laptop for development |

### 6.3 The desktop before sync

Until `docs/sync_plan.md` reaches S6, **a phone and a PC do not share data**: each has its own database. Moving a
`.distrigo` copies the data across and makes the restoring device a new device. Before sync, a desktop is useful in
two ways:

1. **"DistriGo Solo on a PC".** A business that works at a counter (a wholesaler's counter, a supermarket's back
   office) uses only the PC. It is the same product as Solo, on another screen.
2. **A phone backup opened on the PC**, to read, print or export, without writing back.

Working on the phone and the PC on the same live data needs sync. This is decision K7: what the desktop is before
sync.

### 6.4 The Firebird bridge

The friend's case (memory, 2026-11-13 to 11-15): a wholesale Firebird database (`2021.FDB`), a local Wi-Fi bridge
with no cloud, sales and purchases written into his software (BON1/BON2/CARNET_C/CAISSE2). His phone app exports one
SQL script per bon (`.BLV`).

The desktop is its natural home. Jaybird is a pure-Java JDBC driver, and the PC sits on the same network as his
Firebird server. Plan:

- a JVM-only module `desktop/firebird-bridge`, depending on `shared/data`'s document models and never the reverse;
- the mapping and the write recipe worked out in `C:/dev/FirebirdWork` (Python today) rewritten in Kotlin, with the
  same read-only-first approach: read and compare first, then write one bon type at a time on a copy of his database;
- Jaybird's line chosen from his server's version (Jaybird 6 needs Java 17 and supports Firebird 3 and later;
  Jaybird 5 still covers 2.5). To check on his server.

How DistriGo's documents reach the PC is the sync question again. Either the PC is the friend's only DistriGo device,
or phones send to it. The second needs sync, or a local hub speaking the same document format (§7). The bridge comes
after C2, and separately from the KMP move.

### 6.5 Stock locations: dépôt, camions, and later rayon / réserve

**Today:** a movement says `emplacement = 'depot' | 'camion'`; chargements are transfer lines (`chargement_items`,
`vers_camion` / `vers_depot`); `products.stock` and `products.camion_stock` are caches kept by the ledger triggers.
The dépôt stock is `stock − camion_stock`, guarded by `DepotStockGuard`. The sync plan (§4.4) adds
`stock_locations (kind 'depot' | 'camion', rep_id)` **on the server only**, and keeps one camion figure on a rep's
phone.

**Proposal (K9):** put `stock_locations` **in Room too**, in sync's S1, with an open `kind`: `depot`, `camion`, and
later `reserve`, `rayon` and `magasin`.

- `stock_movements.location_id` beside `emplacement` (new column last, filled by the migration from `emplacement`).
- A chargement becomes a transfer between two locations. Réserve → rayon is the same transfer for a supermarket.
- A cache table `stock_levels (product_id, location_id, quantity)` kept by the same triggers. `stock` and
  `camion_stock` stay as caches, so no screen changes the day it lands.
- `DepotStockGuard` becomes a guard per location, with the same rule: refuse a write that leaves a location below
  zero *and lower than it started*. `StockPolicy` gives the caps per location.
- A Solo phone has one dépôt and one camion, created by the migration: nothing changes on screen.

The supermarket cases then need no new schema: purchases into the réserve, transfers to the rayon, sales at the
caisse from the rayon, inventory per location. The caisse screen (fast keyboard scanning, cash) is desktop work for
later. It lives in shared code like any other screen and is not part of this plan's phases. It is a schema change
(version bump, triggers rebuilt), so it lands with S1 under the database rules, not inside a KMP phase.

---

## 7. Impact on the sync plan

The sync plan stays valid: Room is still the database every screen reads, the triggers do the tracking, and
documents are pushed whole. What changes is **where the code lives and which libraries it uses**, so that sync is
written once:

| What | Shared where | Change to `docs/sync_plan.md` |
|---|---|---|
| Sync engine: marks, dirty detection, push, pull, apply, uuid ↔ id translation, conflict rules, scope reset | `shared/sync` commonMain | §6 says "through the app's OkHttp client and Gson": **use Ktor client + kotlinx-serialization instead** (still no SDK). OkHttp stays the engine on Android and desktop. |
| The document JSON (header + lines + movements) | `@Serializable` classes in `shared/data` | The **contract**: the same classes feed Supabase, a possible local hub (§6.4) and the Firebird bridge |
| Triggers: `sync.applying`, `Allowance.SYNC_APPLY`, tombstones as the outbox, the ledger on a rep's phone | `shared/data` commonMain, installed through `SQLiteConnection` | none: they are SQL |
| `RolePolicy` | `shared/core`, beside `LicensePolicy` | none |
| Auth token renewal (`AuthRepository`, `FunctionCalls`) | `shared/data`, the refresh token through `SecureStore` | none |
| When to sync | `BackgroundJobs`: WorkManager with a network constraint on Android; after a save, at focus and on a timer on desktop | §6.7 gains the desktop line |
| Sync status screen, members screen, « J'ai un code vendeur » | `shared/ui` | none |
| A desktop as a device | a member's device and seat, usually the owner's or the manager's; numbers prefixed with the device's four characters (D5) | §3.4 seats count desktops too |
| Tests | two "phones" as two database files in one JVM test, on the desktop target with bundled SQLite, against the local Supabase | a cheaper S4–S7 test harness than two emulators |

**Ordering with the sync phases.**
- **S2** (server schema) does not touch the app and can run at any time.
- **S1** (entities, voiding, `photo_path`, locations) should come **after A7**, so that its migrations are written
  once with `SQLiteConnection`.
- **S3–S8** app code goes into the shared modules, so it starts **after B2**. Otherwise `data/sync/` is written in
  the Android module and moved a second time.

---

## 8. Migration in small phases

### 8.1 Rules for every phase

- **The Android app and Solo keep working.** Each phase ends with the JVM tests and the instrumented tests passing,
  a debug build walked on the phone over the screens it touched, in French and in Arabic. A benchmark build comes at
  the end of each group (A, B), as the project already does.
- **No data loss, proved, not assumed.** Phases A7, B2 and B3 touch how the database opens. For them, a set of real
  databases is opened before and after, with `DataFingerprint` compared: a copy of the owner's phone (from a
  backup), the stress database (80 186 sales, 472 783 movements), and backups from several past versions. Plus the
  migration tests (`MigrationTestHelper`, every version from 32 to 70), a restore of an old backup, and an automatic
  backup on the phone before installing.
- **No schema change inside a KMP phase.** `DATABASE_VERSION` stays 70 through A and B. Schema changes belong to S1
  and to stock locations, under the CLAUDE.md « Database » rules.
- **Stop after each phase** for the owner's check, one at a time, commit and push when it is approved (project
  practice).
- **Behaviour does not change.** A–B are refactors: the same screens, words, numbers and receipts. A bug found on the
  way is noted, not fixed in passing, unless it blocks.
- **The two kinds of forms stay as they are** (CLAUDE.md): Ventes, Achats, Tournée ventes and Chargements keep their
  graphs; only their save logic moves out of the composables.
- **Architecture ratchets.** Like `HardcodedTextGuardTest`, a count may only go down: `android.*` imports in `data/`,
  `data.local` imports in `ui/`, `Map<String, Any?>` in repository signatures, `SupportSQLite*` references.

### 8.2 Phases

| | Phase | What | Done when |
|---|---|---|---|
| **P0** | **Groundwork** | (a) Tag the current Solo state as the baseline. (b) Toolchain, one upgrade per step, each tested: Kotlin 2.2+ / KSP2, coroutines, Compose BOM, lifecycle, navigation 2.9, Room 2.8, AGP 9; `gradle.properties` resized for this laptop (15.6 GB, 12 threads, not the 7.75 GB it was written for). (c) The ratchet tests of §8.1. (d) **Spike on a branch, thrown away:** a KMP module with Room + bundled SQLite opening a copy of the phone's database on the desktop JVM; Compose Multiplatform resources with 50 real strings (placeholders, `\'`, Arabic plurals, language switch on Android 12/14 and on desktop); the Android + desktop intermediate source set under AGP 9. | The app builds and runs as before on the new toolchain; the spike answers its questions in a short note, and §4 and the plan are corrected by it |
| | **A — inside the Android app** | | |
| **A1** | Typed commands | `ProductInput`, `ClientInput`, `SupplierInput`, `NewVente` / `VenteLine`, `NewPurchaseOrder` / `PurchaseLine`, `ChargementLine`, `PerteLine`… replace the 78 `Map<String, Any?>`; typed results replace `Map<String, Any>` returns. Section by section. | No `Map<String, Any?>` left in repository signatures; repository tests pass unchanged |
| **A2** | Logic out of composables | Save flows of §1.3 into the form ViewModels / use cases (validation, totals, advance check, the bon's date from `BusinessDates`); product form rules; `ReceiptBuilder` in `data/print`; tournée filtering into its ViewModel; cart models out of screen files; `AppShellViewModel` from `MainActivity`; typed errors where screens match text | No form graph builds a payload or reads the clock; new JVM tests on each use case; walks of the four forms in FR/AR |
| **A3** | Split `ProductRepository` | Into catalogue, suppliers (+ ledger), purchases, ventes, clients (+ ledger), chargements, movements, tournées/secteurs. Pure moves behind the same function names; the ledger and the guard untouched | Same tests pass; no file above ~600 lines in `data/repository` |
| **A4** | ViewModels off the database | `NewRetourViewModel`, `RetourClient/FournisseurViewModel`, `DataBackupViewModel`, `ExportViewModel` through repositories; the 37 UI files stop importing `data.local`; no `Context` in ViewModels | Ratchets at zero for `ui → data.local` and for `Context` in ViewModels |
| **A5** | Platform services | The interfaces of §2.3 with their Android implementations (`AppDirs`, `KeyValueStore`, `SecureStore`, `BackgroundJobs`, `Alerts`, `DocumentAccess`, `Logger`, `TrustedClockSource`, `DeviceKeyProvider`); Android code gathered under `platform/android`; `GeoRepository` reads `wilayas.json` through a resource loader. The same files and preference names, so nothing on the phone is lost. | `android.*` imports in `data/` only under `platform/android`; backups, cloud backup, license check-in and print walked on the phone |
| **A6** | Multiplatform-friendly types | kotlinx-datetime in models, rules, repositories and the database code (40 files, ~200 refs); `roundHalfUp`, `TextCollation`, `randomUuid` helpers; drafts' `items_json` on kotlinx-serialization with golden-JSON tests from real drafts | JVM tests prove the same totals, rounding and dates; old drafts reopen |
| **A7** | Room on the driver API | Room 2.8 with `AndroidSQLiteDriver` (the framework SQLite, as today). Sub-steps, each shipped alone: **a** `@RawQuery` to `RoomRawQuery` (105 refs), invalidation observers to `createFlow`; **b** backup and restore open their files through the driver (7 places); **c** callbacks and the 1 421 lines of migrations to `SQLiteConnection` (trigger installers, device tracking, counter floor, license gate); **d** `withTransaction` (87) to `useWriterConnection { immediateTransaction }`. Leftovers through the sqlite-wrapper, and none left at the end. | The data proof of §8.1 on all real databases; migration tests 32→70; restore of old backups; the stress database is no slower (benchmark); zero `SupportSQLite` |
| | **B — KMP modules, Android the only shipped target** | | |
| **B1** | Build logic and `shared/core` | `build-logic/` convention plugins; `shared/core` with android + desktop targets; models, rules and `UiText` moved; their JVM tests to `commonTest` | The app ships from the new layout; core tests run on the desktop JVM too |
| **B2** | `shared/data` | Room in commonMain (`@ConstructedBy`, Room Gradle plugin, `schemas/` moved with its history); entities, DAOs, migrations, triggers, repositories, use cases; `jvmShared` / `androidMain` per §2.2. The desktop target compiles but is not shipped. The same identity hash for v70 is checked against a database made by the old build | The data proof of §8.1; instrumented DB tests pass; the DB tests also run on the desktop JVM with bundled SQLite |
| **B3** | Room 3 | `androidx.room3`, KSP-only, package rename; nothing else | The data proof of §8.1 again (identity hash, real databases, old backups) |
| **B4** | Resources | Strings, plurals, fonts, drawables to composeResources (§4), the 145 placeholders made positional; `R.string` → `Res.string`; `UiText` on `StringResource`; tools/i18n, guards and `FrenchStrings` follow | A test compares every string, in both languages, as written before and after; a phone walk in FR and AR; a pseudo-locale pass |
| **B5** | DI and Jetpack libraries, in place | Hilt → Koin (K2), with a `verify()` test; JetBrains lifecycle and navigation artifacts; Coil 3; WorkManager workers built by Koin | The app runs; the graph test passes; every section opened |
| **B6** | `shared/ui` | The design system and `ui/common` first, then one section per step, as Phase 4 of the i18n plan did (shell, Dashboard, Ventes, Tournées, Produits, Achats, Clients/Fournisseurs, Inventaire/Pertes/Retours, Charges/Mouvements, Rapports, Paramètres, Compte/Onboarding); platform slots provided by `:app`. After the move, `:app` holds only the Android shell and platform code. | Each section walked in FR/AR; benchmark FPS on the phone as before; baseline profile regenerated |
| | **C — the desktop app** | | |
| **C1** | Desktop skeleton | Window, Koin graph, bundled SQLite in `%LOCALAPPDATA%`, single instance; restores a `.distrigo` from the phone; every shared screen opens (phone layouts); FR/AR + RTL; slots not yet built show « bientôt » | A phone backup reads on the PC and its numbers match the phone's (fingerprint + reports) |
| **C2** | Desktop services | Local backups and restore (both directions with the phone), auto backup while open, Excel import/export, keyboard scanner field, thermal printing (spooler RAW, TCP, COM) with the test strip, A4 PDF + print dialog, tray notifications, jobs timer | A day of Solo work on the PC (sales, purchases, printing, backup), restored on the phone without loss |
| **C3** | Account and license on desktop | E-mail, code and Google (browser) sign-in; desktop device key with DPAPI, desktop trusted clock; server: `platform` in `license-activate`, policy for desktops (offline window, seats), SQL tests (K6) | A desktop activates, works offline within its window, is revoked from the server |
| **C4** | Wide layouts | Window size classes; list + detail for Produits, Clients, Fournisseurs, Ventes, Achats; tables; keyboard shortcuts; map in the browser | The main sections are comfortable on a 1366×768 screen and still right on the phone |
| **C5** | Ship | MSI, code signing, update check, crash reports, a short install guide | Installed on a clean Windows PC from the website |
| **C6** | Drive backup on desktop | Desktop OAuth client; `DriveClient` reused | A Drive backup made on the PC restores on the phone |
| | **Later** | | |
| — | Stock locations (§6.5) | With sync S1 | Solo unchanged on screen; ledger tests per location |
| — | Firebird bridge (§6.4) | After C2 | One bon type written into a copy of the friend's database and read back by his software |
| **I** | iOS | `iosMain` actuals for `jvmShared` (crypto, HTTP over Ktor, Gson leftovers, rounding, collation, dates, files), the iOS host, VisionKit scanning, BLE printers, App Attest, StoreKit, Sign in with Apple | — |

**A shorter path, if time presses:** A5–A7 are the minimum before B, because without them the code cannot compile in
`commonMain`. A1–A4 could be cut short and finished later inside the shared modules, saving about 15–25 days. The
cost is moving today's leaks (untyped maps, save logic in composables) into shared code, where every platform
inherits them. I recommend the full path.

### 8.3 How it fits with the rest of the roadmap

1. Finish what is in flight for Solo first: the billing app part waiting for review, cloud backup P7 QA, the
   `solo-v1.0` tag. P0(a) tags that state.
2. P0 and A1–A7 interleave with feature work, one section at a time. A section being refactored gets no feature
   work in the same week.
3. Sync S2 (server) at any time; S1 after A7; S3+ after B2 (§7).
4. B6 moves 67 000 lines: during each section's step, that section is frozen for other work.
5. C starts as soon as B6 has moved the shell, the design system and the first sections: the desktop can open those
   sections while the rest is still moving.

---

## 9. Risks

| Risk | Answer |
|---|---|
| **A database fails to open or loses data** after A7, B2 or B3 (migrations rewritten, a new driver, the Room 3 rename, a different identity hash) | The data proof of §8.1 on real databases, migration tests 32→70, old backups restored. The policy of `withMigrationPolicy` (no destructive fallback from 32) stays as it is. Shipped first to the owner's phone with an automatic backup taken before. A7 is cut in four sub-steps. |
| Triggers behave differently on another SQLite | Low: they already run on Android 8's SQLite (3.18), and bundled SQLite is newer. The trigger and ledger tests run on both drivers from B2. |
| Compose resources differ from Android's (placeholders, escapes, Arabic plurals, language switch) | The spike in P0; a test in B4 that compares all 2 619 strings in both languages; the pseudo-locale pass. |
| Per-app language on Android breaks once strings are Compose resources | Checked in the spike on Android 12 and 14 before B4 starts. |
| DI mistakes found at run time (Koin) | `verify()` in the unit tests, plus every section opened in B5's walk. Metro instead if this is judged too weak (K2). |
| Toolchain churn: AGP 9, Kotlin, Compose Multiplatform, Room 3 | One upgrade per step in P0, and no pre-release libraries (Navigation 3's 1.2 line, Room 3.1 alphas). |
| Frame rate or start-up on the phone | Compose Multiplatform uses Google's Compose on Android; FPS measured on the benchmark build after B6, baseline profile regenerated. |
| Desktop performance on modest Windows PCs | Measured in C1 on a low-end PC; AppCDS/AOT caching; paging already limits lists. |
| **The license is weaker on desktop** (no hardware attestation, no Play Integrity) | A desktop-specific server policy: shorter offline window, a counted seat, revocation; TPM attestation as a later hardening. To be accepted by the owner (K6). |
| Phone and PC diverge before sync | Said plainly in the product (K7); restoring makes the restoring device a new device, as today. |
| Serialization format drift (drafts, later backups and stores) | Golden-JSON tests from real files before any switch from Gson. |
| Work in parallel (sync, rep screens, billing, Solo fixes) collides with moves | One section at a time, a section frozen while it moves, small commits pushed after each approval. |
| Build time and memory with several modules | `gradle.properties` resized in P0; parallel builds enabled once modules are decoupled; `ui` kept separate from `data`. |
| Windows printing varies by printer and driver | RAW through the spooler covers USB printers with a driver; TCP and COM as alternatives; the test strip already exists. |
| Desktop scope creep (a supermarket caisse) | Desktop v1 = the same app as the phone, then wide layouts. The caisse is a separate later item, with its own plan. |
| CLAUDE.md, memory and docs point at old paths | Updated in the phase that moves the files. |

---

## 10. Effort

Rough, in **focused working days with Claude Code**, at this project's pace. The whole i18n Phase 4 took about two
weeks. The database phases are slower than the mechanical moves, because each one needs real databases, migration
tests and a phone walk.

| Phase | Days |
|---|---|
| P0 groundwork (tag, toolchain, ratchets, spike) | 5–9 |
| A1 typed commands | 4–6 |
| A2 logic out of composables, app shell ViewModel | 6–9 |
| A3 split `ProductRepository` | 3–5 |
| A4 ViewModels off the database and `Context` | 3–4 |
| A5 platform services | 5–8 |
| A6 multiplatform-friendly types | 4–6 |
| A7 Room driver API (4 sub-steps) | 8–12 |
| **A total** | **33–50** |
| B1 build logic + `shared/core` | 3–5 |
| B2 `shared/data` with Room KMP | 6–10 |
| B3 Room 3 | 2–4 |
| B4 resources to Compose Multiplatform | 4–6 |
| B5 Koin, KMP lifecycle/navigation, Coil 3 | 4–7 |
| B6 `shared/ui`, section by section | 8–14 |
| **B total** | **27–46** |
| C1 desktop skeleton reading a phone backup | 4–6 |
| C2 desktop services (files, printing, scanner, jobs) | 8–12 |
| C3 account and license on desktop (with server) | 8–12 |
| C4 wide layouts | 10–20 |
| C5 installer, signing, updates, crash reports | 3–5 |
| C6 Drive backup on desktop | 2–4 |
| **C total** | **35–59** |
| Later: stock locations | 8–12 |
| Later: Firebird bridge | 8–15 |
| Later: iOS | 30–50 |

Milestones:
- **Android on shared modules** (P0 + A + B): about **65–105 days**. The phone works as today, and the code is
  ready for any platform.
- **A Windows window reading a phone backup** (+ C1): about **70–110 days**.
- **A desktop app to hand to a user**, with phone layouts (+ C2, C3, C5): about **90–140 days**.
- With wide layouts and Drive (+ C4, C6): about **100–165 days**.

---

## 11. Decisions for the owner

My recommendations; each is the owner's to take.

| | Question | Recommendation |
|---|---|---|
| **K1** | Share the UI or write it per platform? | **Share it** with Compose Multiplatform; desktop layouts added with window size classes (§2.4). |
| **K2** | Which DI replaces Hilt? | **Koin**, with a graph test. Metro if compile-time checking matters more than following each Kotlin release. |
| **K3** | Navigation | **Keep the Navigation 2 API** on JetBrains' KMP artifact; type-safe routes section by section; Navigation 3 later, if ever. |
| **K4** | Room 3 when? | **After** the driver-API migration on Room 2.8 (A7), as its own phase (B3). |
| **K5** | How much iOS cost now? | **Models, rules, database and screens in `commonMain`** from the start; JVM-only pieces in a shared Android + desktop source set until iOS starts. |
| **K6** | Desktop license | A **software device key sealed with DPAPI** and a desktop server policy (shorter offline window, a counted seat). Also: which plans include a desktop. |
| **K7** | What is the desktop before sync? | Ship it as **"Solo on a PC"** and as a reader of phone backups; phone + PC on the same data waits for sync S6. |
| **K8** | Sync's network stack | **Ktor client + kotlinx-serialization** for `shared/sync` (amend sync plan §6), still no Supabase SDK. |
| **K9** | Stock locations | **A local `stock_locations` table in S1** with an open `kind` (dépôt, camion, later réserve, rayon), `stock` and `camion_stock` kept as caches (§6.5). |

---

## 12. Sources checked (2026-11-23)

- Room 3.0, KMP-first, SupportSQLite removed, Room 2.x in maintenance:
  [Android Developers Blog, "Room 3.0: modernizing Room"](https://android-developers.googleblog.com/2026/03/room-30-modernizing-room.html),
  [Room 3 release notes](https://developer.android.com/jetpack/androidx/releases/room3),
  [Room for KMP](https://developer.android.com/kotlin/multiplatform/room)
- AGP 9 and KMP, the application split, `com.android.kotlin.multiplatform.library`:
  [Kotlin docs: AGP 9 migration](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html),
  [JetBrains blog: update your projects for AGP 9](https://blog.jetbrains.com/kotlin/2026/01/update-your-projects-for-agp9/)
- Compose Multiplatform 1.12 / 1.13:
  [Compose Multiplatform 1.12.0](https://blog.jetbrains.com/kotlin/2026/08/compose-multiplatform-1-12-0/),
  [What's new in 1.13](https://kotlinlang.org/docs/multiplatform/whats-new-compose-113.html)
- Compose resources (plurals, placeholders, localisation, environment):
  [Resources usage](https://kotlinlang.org/docs/multiplatform/compose-multiplatform-resources-usage.html),
  [Localize strings](https://kotlinlang.org/docs/multiplatform/compose-localize-strings.html),
  [Resource environment](https://kotlinlang.org/docs/multiplatform/compose-resource-environment.html),
  [Plurals in 1.6.10](https://kotlinlang.org/docs/multiplatform/whats-new-compose-1610.html)
- Navigation 3 on Compose Multiplatform:
  [Kotlin docs: Navigation 3](https://kotlinlang.org/docs/multiplatform/compose-navigation-3.html),
  [Navigation 3 releases](https://developer.android.com/jetpack/androidx/releases/navigation3)
- Paging on desktop: [Paging releases](https://developer.android.com/jetpack/androidx/releases/paging)
- Metro DI: [Metro documentation](https://zacsweers.github.io/metro)

Points marked "to check in the spike" (§4, §2.2, §6.4) were not settled by these sources.
