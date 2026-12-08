# Branching: Solo on `main`, the Business pilot on `business/s1`

Status: **agreed 2026-12-08.** Applies from the `solo-v1.0` tag. The pilot itself is planned in
`docs/sync_plan.md`; this page only says how the two lines of work live side by side.

---

## 1. The two branches

| Branch | Holds | Released as |
|---|---|---|
| `main` | Solo: releases, fixes, small features. **Also every schema change, Solo's and Business's (§3).** | `solo-v1.0`, `solo-v1.0.1`, … |
| `business/s1` | The pilot's behaviour: sync, roles, the rep's app, the manager's view of the team | `pilot-b1`, `pilot-b2`, … |

- Changes go one way only: **`main` → `business/s1`**, by merge. `business/s1` is never merged into `main` until the
  Business release (§9), never rebased (it is pushed, and the pilot builds come from it), and nothing is
  cherry-picked from it to `main`.
- Both branches are pushed after every commit: `business/s1` would otherwise exist on one laptop only.

## 2. One rule: `main` owns everything a phone or the server keeps

Anything that outlives the build that wrote it, and that both branches must read the same way, is changed **only on
`main`**. `business/s1` receives it by merge and never edits it.

| Owned by `main` | Where |
|---|---|
| `DATABASE_VERSION`, every migration, `FIRST_MIGRATABLE_VERSION` | `data/local/database/AppDatabase.kt`, `Migrations.kt` |
| Every `@Entity` and the entity list of `AppDatabase` | `data/local/entity/`, `AppDatabase.kt` |
| The exported schemas | `app/schemas/` |
| The backup format (`FORMAT_VERSION`, the manifest) and the Drive layout | `data/backup/` |
| Server migrations | `supabase/migrations/` |
| The Edge Functions Solo already uses, and their shared code | `supabase/functions/_shared`, `license-*`, `code-redeem`, `codes-admin`, `device-release`, `account-delete`, `business-profile`, `play-*` |
| `versionCode` / `versionName` lines of `defaultConfig` | `app/build.gradle.kts` (the pilot adds its own numbering beside them, §6) |

Everything else may differ between the branches: screens, ViewModels, repositories, DAOs and queries, the sync code,
triggers (§3.5), new Edge Functions used only by Business.

## 3. The database

### 3.1 Why `main` holds the version numbers

Room knows a database by one integer. At open it runs the migrations from the stored version up to
`DATABASE_VERSION`, then checks that the tables match the entities. A database at the right version with the wrong
shape fails that check, and the app crashes on launch.

If each branch bumped 72 → 73 on its own, there would be two different "73"s:

- a Solo phone at Solo's 73 that installs a pilot build at Business's 73 runs no migration (same number) and crashes
  on the schema check;
- renumbering one of them afterwards does not help: a phone already holding Business's 73 would be taken through the
  new "73 → 74", which adds columns it already has (`duplicate column name`), and Solo's change would never be
  applied.

With one owner, **a version number means one schema, on every branch, forever**. `business/s1` is then always at
`main`'s version as of its last merge, never above it, and every Solo database version is also a Business one. A
Solo user who installs the pilot build goes through the same migrations Solo users already go through.

The price: Business's tables and columns reach Solo users before they are used, unused. `docs/sync_plan.md` §9
already planned that S1 ships to Solo first. Solo never reads them.

### 3.2 A Business schema change

1. **Draft it on `business/s1`, uncommitted.** Bump `DATABASE_VERSION` to `main`'s next number before compiling
   (CLAUDE.md « Database »), write the entities and the migration, and build the phase's first code against them.
   A draft can be renumbered or reshaped freely; only phones you can reset run it (§3.4).
2. **When the shape holds, move it to `main`.** Worktrees share the stash:
   `git stash push -- <entity files> AppDatabase.kt Migrations.kt app/schemas` in the business worktree,
   `git stash pop` in the main worktree. If `main` took that number meanwhile, take the next one.
3. **On `main`, one commit, schema only:** the entities, the migration, the exported JSON, its case in `MigrationTest`.
   No behaviour. Message: `schema(v73): … (unused by Solo; Business P1)`. Push.
4. **Merge `main` into `business/s1` at once** (§5), then commit the business code that uses the new schema.

Batch: design a phase's columns first and land them as **one version**. A later need in the same phase is another
version.

### 3.3 Rules for a schema commit on `main`

Every schema commit on `main` must be ready to release as soon as it lands: a Solo release can follow it at any time.

- New columns go last, nullable or with a default (CLAUDE.md).
- No new constraint that existing Solo data could break: no unique index, check or `NOT NULL` that old rows might
  violate.
- A table rebuild drops its triggers first (CLAUDE.md), and is checked on the stress database and on the restore of an
  old backup.
- Nothing Solo reads changes meaning.
- `MigrationTest` covers the new version.

**A version is frozen once it is committed.** Its migration and its JSON never change again; a correction is a new
version. Numbers cost nothing.

### 3.4 When both branches need a change in the same week

Both land on `main`, one after the other, in the order they are ready: Solo's feature takes 74, Business's takes 75
(or the reverse). `business/s1` merges `main` and gets both. The next Solo release ships both; Business's is unused
there. There is no case where the two branches compete for a number, because only one of them hands numbers out.

A draft on `business/s1` whose number `main` has just taken is renumbered before it moves (§3.2, step 2). A dev
phone that ran the draft holds a schema that may not match the final one under the same number. So before installing
a build with a draft version, take a `.distrigo` backup on that phone; once the final schema lands, restore the backup
(restoring migrates it). Never install a draft on the customer's phones.

### 3.5 What may differ: triggers, data steps, `app_meta`

- **Triggers** are not part of the schema Room checks. They are reinstalled from the running build at every open
  (`replaceIfChanged`, `ChangeTracking.kt`), so each build always runs its own. A trigger change for Business (for
  example `sync.applying`) is ordinary code on `business/s1`, as long as it only uses tables and columns `main` has.
- **Data steps.** If every phone needs one, it is a migration on `main`. If only a Business phone needs it (for
  example creating the rep's camion), it is a step at open on `business/s1`. That step can be run twice, is guarded
  by an `app_meta` key, and copes with a Solo build having opened the database in between.
- **`app_meta` keys** added by Business are just data. Solo ignores keys it doesn't know.

## 4. The server

Solo and the pilot share **one production Supabase project**, so the same rule applies there.

- **Migrations reach production only from `main`.** `supabase db push` refuses when the remote holds migrations
  that are missing locally, and refuses a migration older than the last one applied unless `--include-all` is passed.
  Pushing from both branches would block `main`'s next push. Business's migrations are drafted on `business/s1`
  against the local stack (`supabase db reset`), then moved to `main` as in §3.2. Each one:
  - is named with the timestamp of the day it lands on `main`;
  - only adds: new tables locked by RLS, new private functions;
  - has its SQL test in `supabase/tests/local`.
- **Existing Edge Functions are changed only on `main`.** They are deployed from `main`, so a change deployed from
  `business/s1` would be overwritten by `main`'s next deploy. Example: the `role` and `rep` claims in
  `license-refresh`. Today's apps ignore claims they don't know (`License.kt`), so adding them is safe for Solo.
- **New functions used only by Business** (`member-invite`, the sync calls, …) live on `business/s1` and are deployed
  from there. They don't edit `_shared`: a helper they need goes in their own folder, or lands on `main` first.
- Every server change must keep the released Solo app working: add things, never change or remove them.

## 5. Merging `main` into `business/s1`

**When:**

| Event | Merge |
|---|---|
| A commit on `main` touches an owned path (§2) | at once, before any more business work |
| A Solo release is tagged | the same day |
| Before every pilot build | always (§7) |
| Otherwise | at the end of each pilot phase (P1…P7), and at least once a week |

Small, frequent merges keep conflicts small. Because the owned paths only ever change on `main`, they never conflict;
if one does, the rule was broken. In that case, take `main`'s side and redo the Business change through `main`.

**How** (in the business worktree):

```
git fetch origin
git merge --no-ff origin/main -m "merge: main (1.0.5) into business/s1"
# resolve conflicts (owned paths: main's side, always)
# build and unit tests in the background, output to a file
# branch check (§7, steps 1–2)
git push origin business/s1
```

**Where a fix goes:**

| The bug is in | Fix on | Then |
|---|---|---|
| Code both branches have | `main` | merge into `business/s1` |
| Code only `business/s1` has | `business/s1` | — |
| Code both have, found by the pilot customer | `main` | merge, then a pilot build |

## 6. Versions and builds

- **Same `applicationId` (`com.distrigo.app`) and the same signing key, always.** Otherwise the "upgrade" is a second
  app with an empty database, or an install Android refuses. Uninstalling to get around that deletes the phone's data.
- **`versionCode`:**
  - `main` keeps counting as today: 6, 7, …
  - `business/s1` uses **10 000 + the pilot build number**, with `versionName` = `<the Solo version merged>-b<n>`,
    e.g. `1.0.5-b3`.

  Android refuses to install a lower `versionCode` over a higher one, and Google Play gives testers the highest code
  among the tracks they can see. So a pilot phone can never be handed an older Solo build by mistake.
- This numbering is a small block on `business/s1` in `app/build.gradle.kts`, after the `android {}` block, that reads
  `PILOT_BUILD` from `pilot.properties` (0 until the first pilot build). It sits outside `defaultConfig`'s two version
  lines, so `main`'s version bumps still merge without conflict.
- **Distribution:** while Solo is installed by APK, the pilot is an APK signed with the release key, as 1.0.4 was.
  Once Solo is on Google Play with Play App Signing, the pilot must move to a Play **closed testing** track. A
  sideloaded APK cannot update a Play install.
- Tags: `solo-v1.0`, `solo-v1.0.1`, … on `main`; `pilot-b1`, `pilot-b2`, … on `business/s1`.

## 7. Before every pilot build

1. **The latest Solo release is merged:** `git merge-base --is-ancestor <latest solo tag> HEAD`.
2. **`business/s1` changed no owned path.** With `base=$(git merge-base HEAD origin/main)`:
   - `git diff --quiet $base HEAD -- app/schemas supabase/migrations app/src/main/java/com/distrigo/app/data/local/database/Migrations.kt`
   - `DATABASE_VERSION` is the same at `$base` and at `HEAD`;
   - after the build, `git status --porcelain app/schemas` is empty, which proves the code compiles to `main`'s
     schema.

   `tools/branch_guard.sh` on `business/s1` runs steps 1–2. Run it before the build, again with `--after-build`
   after it, and with `--commits` before a push while a schema draft is open in the working tree.
3. Unit tests pass. If this build carries a database version the previous pilot build didn't, `MigrationTest` is run
   on a device too.
4. **The upgrade walk**, under the same condition: install the latest Solo release on a test phone with data, install
   the pilot build over it, check it opens and the totals are unchanged. Then restore a Solo backup on the pilot
   build.
5. Bump `pilot.properties`, build, tag `pilot-bN`, push the tag.

## 8. What each case gives

| Case | Result |
|---|---|
| A Solo phone (any released version) installs a pilot build | Migrates through `main`'s migrations: the pilot build includes every released Solo version (§7.1) |
| A pilot phone is offered a Solo build | Not possible: lower `versionCode`, refused by Android and never offered by Play |
| A Solo backup restored on a pilot build | Same or older version: it migrates |
| A pilot backup restored on Solo | Works when Solo is at the same version or newer; otherwise refused as « plus récente » (existing check in `BackupFormat`), file untouched |
| A database newer than the build opening it | Refused at open, file untouched (`withMigrationPolicy`, `AppDatabase.kt`): never wiped |
| Solo and Business both change the schema the same week | Consecutive versions on `main` (§3.4) |

## 9. The end of the pilot

When Business is ready for everyone:

1. Merge `business/s1` into `main`. It brings only behaviour, since the schema was always on `main`. Solo phones keep
   behaving as Solo because everything new depends on the role in the license.
2. `main`'s `versionCode` jumps above the last pilot code, to 20 000.
3. Tag the release. `business/s1` is closed.
4. Later Business work starts a new branch under the same rules, or lives on `main` behind the role.

## 10. Day to day

- **Two worktrees** keep each branch's Gradle build warm and let a schema commit happen on `main` while business work
  is open:
  - `C:/dev/DistriGoLocal` stays on `main`;
  - `git worktree add ../DistriGoBusiness business/s1` holds the pilot.

  Untracked local files (`local.properties`, signing, Supabase env) are copied to the new worktree once.
- **Dev phones:** both branches install as `com.distrigo.app`. A `main` build over a pilot build is refused (lower
  `versionCode`), and uninstalling wipes the data. Keep one device per branch, or take a backup before switching.
- **New files for new things:** Business strings go in their own `strings_<section>.xml` (French and Arabic together),
  and Business code in its own packages (`data/sync/`, the team screens). Merges then rarely meet.
- **After a merge**, `HardcodedTextGuardTest`'s baseline is set to the count it measures (it only goes down).
- **Translations:** run `tools/i18n` on the branch that holds the text. Wording approved for text both branches have
  is applied on `main` (`apply.py`) and reaches the pilot by merge.
- **Gradle dependencies** change on `main`; `business/s1` only adds the ones it needs.
