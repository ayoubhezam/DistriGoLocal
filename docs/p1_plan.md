# P1: app groundwork for the Business pilot — plan

Status: **draft for the owner, 2026-12-09. No code yet.** P1 of `docs/sync_plan.md` §12.7, on `business/s1`. Its
schema (v73) is already on `main` (`3cf128f`), so P1 changes no schema.

- Nothing in P1 talks to a server.
- Everything new acts only when the phone has a **pilot role**, `manager` or `rep`. Until P3 puts the role in the
  license, a debug build sets it by hand (P1.1). A phone with no role, which is every Solo license, works as today.
- One part per session: code, tests, a check on the emulator, commit and push `business/s1`, stop.
- Checks run on the **Medium_Phone emulator** with a debug build: I ask before starting it, and you tap « Allow ». The
  M34 keeps Solo 1.0.4, because a pilot build (versionCode 10 000) would replace it.
- New code goes in `data/pilot/`; new text in `res/values/strings_pilot.xml` and `values-ar/`, French and Arabic
  together.

---

## 1. Parts

### P1.1 The role and the account on the phone

- **Does:** `PilotIdentity` holds the role (`none`, `manager` or `rep`) and the signed-in account's user id and name.
  The role comes from a `role` claim in the license; no license has one yet, so it is `none`.
  - Debug builds only: a card in Paramètres sets the role by hand: « Aucun », « Gérant », « Vendeur test ».
  - « Vendeur test » uses a fixed fake user id, so one phone can hold documents by two authors (needed for P1.6).
  - Nothing else changes on screen.
- **Files:**
  - New: `data/pilot/PilotIdentity.kt`, `ui/settings/PilotDebugCard.kt`, `strings_pilot.xml` (French and Arabic).
  - Changed: `data/license/License.kt` (read the optional `role` claim), `ui/settings/ParametresScreen.kt`, the Hilt
    module.
- **Tests (unit):**
  - No claim gives `none`; `rep` gives `rep`; an unknown value gives `none`.
  - The debug choice is ignored outside debug builds.
- **Check:** the card shows in Paramètres; switching it changes nothing else. P1.7 checks that the benchmark build
  shows no card.

### P1.2 Who recorded each document

- **Does:** with a role, five writes fill the v73 columns. An edit keeps them. `user_name` gets the account's name
  (stored only: no screen shows « Effectué par » yet; the manager's screens do in P6).

  | Write | `created_by` | `rep_id` |
  |---|---|---|
  | Vente | the author | the rep for a camion sale; null for the dépôt |
  | Encaissement | the author | the rep |
  | Client return | the author | the rep when it goes back into the camion |
  | Tournée | the author | the rep |
  | Chargement | the author (the manager) | null until P6's camion picker |

- **Files:**
  - `data/ProductRepository.kt` (`createVente`, `addClientPayment`, `createTournee`, `createChargement`).
  - `data/repository/RetourClientRepository.kt` (`createRetour`).
  - The four form ViewModels that pass `""` today: `VenteFormSessionViewModel`, `TourneeVenteFormSessionViewModel`,
    `ChargementFormSessionViewModel`, `ChargementViewModel`.
- **Tests (androidTest, `PilotWritesTest`):**
  - With role `none`, all five writes leave the new columns null.
  - With `rep`, the values in the table.
  - `updateVente` keeps them.
- **Check:** as « Vendeur test », record a tournée sale, an encaissement and a return; then the same as « Aucun ». I pull
  the emulator's database and show you the rows of both.

### P1.3 One open tournée per rep

- **Does:** the « one open tournée » rule and the open-tournée reads look at your own `rep_id` only. With no role,
  `rep_id IS NULL` matches every existing tournée, which is today's rule.
- **Files:** `data/local/dao/TourneeDao.kt` (`getOpenTournee`), `data/ProductRepository.kt`
  (`requireNoOtherOpenTournee`, `createTournee`, `reopenTournee`, `getOpenTournee`).
- **Tests (androidTest):**
  - Two reps can each have an open tournée; one rep cannot have two.
  - With no role, a second open tournée is refused, as today.
- **Check:**
  1. As « Vendeur test », open a tournée.
  2. Switch to « Gérant » and open another: accepted.
  3. Back as « Vendeur test », try a second one: refused with today's message.

### P1.4 Trusted times

- **Does:** on a rep's phone, a stamp is written in the same transaction as each of five events: a tournée's start, its
  close, a client visited, a bon, an encaissement. Each stamp holds the phone's time, the `TrustedClock` floor, the
  uptime, the boot count and whether the date was automatic.
  - A stamp is never edited: editing a bon keeps the first stamp.
  - Deleting an unsent bon or encaissement deletes its stamp.
  - Closing a tournée under « Consultation seule » still writes its stamp, inside the existing `TOURNEE_CLOSE`
    allowance.
- **Files:**
  - New: `data/pilot/TrustStamper.kt`, `data/local/dao/TrustStampDao.kt` (a DAO, not schema).
  - Changed: `AppDatabase.kt` (the DAO getter, outside the `@Database` block that `main` owns), `ProductRepository.kt`
    (`createTournee`, `closeTournee`, `markTourneeClientVisited`, `createVente`, `addClientPayment`, and the matching
    deletes), and `LicenseManager.kt`, which shares its `TrustedClock`.
- **Tests:**
  - Unit, with the test clocks of `LicenseTestSupport`: same boot; after a reboot; date set by hand; no anchor yet.
  - androidTest: a rep's sale writes one `bon` stamp; a refused sale writes none; a role `none` sale writes none;
    deleting the sale deletes its stamp.
- **Check:**
  1. As « Vendeur test », start a tournée, visit a client, sell, take an encaissement, close the tournée.
  2. Set the emulator's date back by hand and sell again.
  3. I show you the stamps: the last one shows the date set by hand and a phone time behind the floor.

### P1.5 GPS on a rep's bon

- **Does:** on a rep's phone, picking the client in the tournée-sale form starts one location request. On save, the
  bon's stamp gets the best fix: position, accuracy, age and the fake-location flag.
  - With no fix, `gps_issue` records why: `no_permission`, `location_off` or `no_fix`. The sale is never blocked or
    slowed.
  - Only Android's own permission prompt is shown, on rep phones. The explanatory notice comes with joining, in P3.
  - Manager phones and Solo phones never ask for a location.
- **Files:**
  - New: `data/pilot/BonLocator.kt` (fused location, as the client map picker already uses).
  - Changed: `TourneeVenteFormSessionViewModel`, `TourneeVenteFormNavGraph` (the permission request), `TrustStamper`.
- **Tests (unit, with a fake location source):** the fix is turned into a stamp correctly (age, accuracy, mock), and
  each missing case gets its reason.
- **Check:** the emulator's extended controls set the position.
  1. As « Vendeur test », sell: the stamp holds that position.
  2. Refuse the permission: `no_permission`. Turn location off: `location_off`.
  3. As « Gérant » or « Aucun »: no prompt and no position.

### P1.6 Locks, and deletes kept for sync

- **Does:** with a role, a document **recorded by another account** (`created_by`) cannot be edited or deleted on this
  phone (rule 1, PD5); « once sent » joins the rule in P4. Rows from before v73, with a null `created_by`, belong to
  the business: the manager may edit them, a rep may not.
  - Two layers, as for stock: a pure `DocumentLock` hides the edit and delete actions and shows a short note, and the
    repository refuses the write.
  - With a role, `Housekeeping` stops pruning tombstones by age: they become the outbox of deletes in P4.
  - With no role: no lock, and the 90-day pruning stays.
- **Files:**
  - New: `data/pilot/DocumentLock.kt`.
  - Changed: `ProductRepository.kt` and `RetourClientRepository.kt` (refuse), `data/maintenance/Housekeeping.kt`,
    `strings_pilot.xml`.
  - The screens with edit or delete actions: `VenteViewModel`, `VentesScreen`, `TourneesScreen`, `TourneeViewModel`,
    `ClientViewModel`, `RetourClientViewModel`.
- **Tests:**
  - Unit: the `DocumentLock` table (role × author × null author).
  - androidTest: a locked delete is refused and changes nothing; with no role, nothing is locked; tombstones are kept
    with a role.
- **Check:**
  1. As « Vendeur test », record a sale.
  2. As « Gérant », that sale shows no edit or delete, with the note in French and in Arabic.
  3. As « Aucun », everything is editable as today.

### P1.7 The Solo pass, and P1 closed

- **Does:** no new feature: the checks of §2, run in full once.
- **Files:** none, unless a check finds something.
- **Tests:** all unit tests; the database and pilot androidTest packages on the emulator.
- **Check:** the Solo walk and the upgrade walk of §2, on the emulator, in French and in Arabic. Then the benchmark
  build, to confirm the debug card is gone.

---

## 2. What stays exactly the same in Solo, and how we verify it

With no role (every Solo license, or « Aucun » in a debug build):

- **No new data:** no column is written (`created_by` and `rep_id` stay null), no stamp is written, `user_name` stays as
  today.
- **No new behaviour:** no location request, no lock, tombstones pruned at 90 days, the same open-tournée rule.
- **No new screen or text**, except the debug card, which only debug builds have.

Verified by:

1. **`PilotWritesTest`** (androidTest) runs every write P1 touches with role `none` and asserts no new column, stamp,
   lock or tombstone change. It runs in every part.
2. **The existing tests**: 958 unit tests, and 124 database tests on the emulator.
3. **The Solo walk (P1.7)**, as « Aucun », in French and in Arabic:
   - record, edit and delete a vente, an encaissement and a return;
   - open and close a tournée, and visit a client;
   - load and unload the camion.

   Then restore an old backup. The database shows no new value.
4. **The upgrade walk** (`docs/branching.md` §7.4), on the emulator: install Solo 1.0.4 with data, install the P1
   build over it. It opens, and stock, balances and totals are unchanged.

Solo itself ships from `main`, which gets none of this code until the end of the pilot (`docs/branching.md` §9). This
checks the case that matters in between: a Solo license running a pilot build.

---

## 3. Risks and open questions

**Questions for you:**

1. **Lock by author, not by phone.** The P1 scope said « made on another phone ». I recommend « recorded by another
   account » (`created_by`) instead: restoring your own backup on a new phone would otherwise lock every document of
   the old phone, which carries the old phone's device id. Agree?
2. **The debug card with a fake « Vendeur test »**, debug builds only, so P1 can be tested before P3 on one emulator.
   Agree?
3. **Chargements:** `rep_id` stays null in P1, and the manager picks the camion in P6. OK?
4. **No stamp on client returns.** §12.5 lists bons, encaissements, tournée start and close, and visits. A stamp on
   returns would cost nothing (no schema change). Add it?
5. **A second phone.** P1 is checked on the emulator only. Real GPS, a real reboot and real clock behaviour need a
   real phone, and P3 needs two phones anyway. Can a second Android phone be set aside for the pilot, separate from
   the M34?

**Risks:**

- `ProductRepository` is large and these writes are Solo's busiest paths. Each change is the identity passed through,
  plus one insert in the same transaction, guarded by the role; `PilotWritesTest` covers the Solo path in every part.
- `TrustedClock.read()` saves its checkpoint on every call, which means one small encrypted write per stamp. If a
  tournée sale feels slower on the emulator, the stamp is taken after the sale commits instead, in its own
  transaction.
- `boot_count` is missing on some phones. The server then cannot rule out a reboot and shows the floor, marked « ≈ »
  (§12.5), never a wrong exact time.
- The fake-location flag needs Android 12 (`Location.isMock`); older phones use the deprecated
  `isFromMockProvider`. It is a sign, not a proof.
- A stale build, seen while landing v73: after a merge that changes `DATABASE_VERSION`, unit tests can keep the old
  number compiled in. Their compiled classes are deleted before a failure is trusted.
