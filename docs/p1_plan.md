# P1: app groundwork for the Business pilot — plan

Status: **closed 2026-12-12** (P1.7). Approved by the owner 2026-12-09, with the decisions of §3. P1 of `docs/sync_plan.md` §12.7, on
`business/s1`. Its schema (v73) is already on `main` (`3cf128f`), so P1 changes no schema.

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
- **As built (`business/s1`, P1.2):** the two repositories read the identity themselves at each write
  (`di/AppModule.kt` passes it), so the four ViewModels are unchanged. The rule is one pure function,
  `data/pilot/Authorship.kt`, unit-tested in `AuthorshipTest`:
  - `rep_id`, on a rep's phone, is the rep. On a manager's phone it is the camion's rep when the document names one (a
    tournée sale: its tournée's; a return into the camion: the open tournée's), else null.
  - A tournée is its opener's, a manager's too (P1.3 counts one open tournée per `rep_id`).
  - An edit (`updateVente`) never writes `created_by` or `rep_id`; with a role it keeps the sale's `user_name` too.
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
- **As built (`business/s1`, P1.3):** `data/pilot/OpenTourneeScope.kt` (unit-tested) and `TourneeDao.getOpenTourneeOf`.
  With no role the old query runs unchanged. A tournée with no `rep_id` (from before the pilot) counts as the
  manager's. Reopening counts with the tournée's own rep. The « + » button's toast already used the phone's open
  tournée, so it follows the rule with no change. A manager's return into the camion now counts for the rep of the
  sale's tournée, since several can be open (P1.2 took the open one).
- **Tests (androidTest):**
  - Two reps can each have an open tournée; one rep cannot have two.
  - With no role, a second open tournée is refused, as today.
- **Check:**
  1. As « Vendeur test », open a tournée.
  2. Switch to « Gérant » and open another: accepted.
  3. Back as « Vendeur test », try a second one: refused with today's message.

### P1.4 Trusted times

- **Does:** on a rep's phone, a stamp is written in the same transaction as each of six events: a tournée's start, its
  close, a client visited, a bon, an encaissement, a client return (decision 4). Each stamp holds the phone's time, the
  `TrustedClock` floor, the uptime, the boot count and whether the date was automatic.
  - A stamp is never edited: editing a bon keeps the first stamp.
  - Deleting an unsent bon, encaissement or return deletes its stamp.
  - Closing a tournée under « Consultation seule » still writes its stamp, inside the existing `TOURNEE_CLOSE`
    allowance.
- **Files:**
  - New: `data/pilot/TrustStamper.kt`, `data/local/dao/TrustStampDao.kt` (a DAO, not schema).
  - Changed: `AppDatabase.kt` (the DAO getter, outside the `@Database` block that `main` owns), `ProductRepository.kt`
    (`createTournee`, `closeTournee`, `markTourneeClientVisited`, `createVente`, `addClientPayment`, and the matching
    deletes), `RetourClientRepository.kt` (`createRetour`, `deleteRetour`), and `LicenseManager.kt`, which shares its
    `TrustedClock`.
  - On `main`, comment only: the `kind` list in `TrustStampEntity` gains `retour`.
- **Tests:**
  - Unit, with the test clocks of `LicenseTestSupport`: same boot; after a reboot; date set by hand; no anchor yet.
  - androidTest: a rep's sale writes one `bon` stamp; a refused sale writes none; a role `none` sale writes none;
    deleting the sale deletes its stamp.
- **Check:**
  1. As « Vendeur test », start a tournée, visit a client, sell, take an encaissement, record a return, close the
     tournée.
  2. Set the emulator's date back by hand and sell again.
  3. I show you the stamps: the last one shows the date set by hand and a phone time behind the floor.
- **As built (`business/s1`, P1.4):** `TrustStamper` (from `di/PilotModule.kt`) reads `LicenseManager.trustedTime()`
  and `AndroidClocks`; `TimeReading.stamp(kind, subject)` makes the row. Only the « Vendeur » role stamps.
  - The time is read **before** each transaction, never inside it: `LicenseManager` holds its lock while it writes to
    the database through the gate, so reading the clock inside a transaction could deadlock. A write that is then
    refused has read the time for nothing and writes no stamp (its transaction rolls back).
  - Subjects: the tournée's uuid for start and close, the client's uuid for a visit, the bon's, the encaissement's and
    the return's own uuid.
  - `markTourneeClientVisited` is now one transaction (status and stamp together). It is called by « Marquer sans
    vente » and again by each tournée sale, and it moves `visited_at` each time, so a client visited then sold to has
    two `visit` stamps: one per write, the history `visited_at` itself does not keep.
  - Deleting a tournée deletes its two stamps too, beside the bon, encaissement and return deletes.
  - Tests: `TrustStamperTest` (6 unit) and `TrustStampsTest` (5 on the emulator, a whole rep's day included, the close
    under « Consultation seule »).
  - Walk (emulator, 2026-12-09): the seven stamps of a rep's day with automatic time, then a dépôt sale with the date
    set 3 h back by hand: `auto_time` false, phone time 179.5 min behind the floor. Set 2 days back, the app is in
    « Consultation seule » and refuses the sale (`CLOCK_BLOCK` = 24 h, existing rule): a stamp can only show a lag
    under 24 h.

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
- **As built (`business/s1`, P1.5):** `BonLocator` (rules) over `LocationSource` (`AndroidLocationSource`: fused
  location, from `di/PilotModule.kt`). `TourneeVenteFormSessionViewModel` makes a locator only when the role is
  « Vendeur » at the form's opening, and starts it each time the sale's client is set: picked, preset by the tournée,
  or from a resumed draft. One request per sale: the last known fix, and one fresh high-accuracy fix.
  - **Best fix:** a fix newer by more than a minute wins; otherwise the more accurate one. A fix without an accuracy
    loses to one with it. The age is measured on the uptime clock, from the fix's own `elapsedRealtimeNanos`.
  - **At save,** `session.bonPlace()` is read and never waited for. With no fix, the reason in order:
    `no_permission`, then `location_off`, then `no_fix` (requested, nothing yet). A fix already held stays, even if
    the permission is withdrawn before the save.
  - **The prompt** (`BonLocationPrompt` in `TourneeVenteFormNavGraph`): Android's own dialog, asking fine and
    coarse location, once per sale (`locationAsked`, kept in the saved state), as soon as the client is known. It is
    shown only while the permission is missing. Whatever the answer, the request is retried, and the sale goes on.
  - **Where the place goes:** `createVente(place = …)` passes it through to the bon's stamp (`TimeReading.stamp(kind,
    subject, place)`). The dépôt sale form passes none: its stamp has no GPS columns and no `gps_issue`.
  - **Tests:** `BonLocatorTest` (12 unit: age, accuracy and fake flag; each missing case; one request; the
    permission granted at the prompt; best fix; the stamp's columns). `TrustStampsTest` gains one case on the
    emulator: a rep's bon keeps its place or its reason, and role `none` stamps nothing. 994 unit tests; 17 pilot
    tests on the emulator.
  - **Walk** (emulator, 2026-12-11, from « pilot-ready », not saved):
    - As « Vendeur test », on a new tournée in Abadla, the first sale showed Android's prompt (« While using the
      app »).
    - With the position set by `geo fix` to Béchar: lat 31.6174, lng −2.2162, 5 m, fix 20 s old, `mock` false.
      The emulator's default position before the `geo fix` gave Mountain View, 48 s old, as expected.
    - « Don't allow »: the sale saved, with `no_permission`. Location turned off: `location_off`.
    - As « Gérant », then « Aucun », with the permission withdrawn: no prompt, no stamp. The « Aucun » sale has no
      `created_by`, `rep_id` or `user_name`, as in Solo.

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
- **As built (`business/s1`, P1.6):** `DocumentLock.reason(identity, createdBy)` gives `OTHER_AUTHOR` or `BUSINESS`
  (null author, on a rep's phone), else null. The role `none` locks nothing.
  - **The repository:** `ProductRepository.requireUnlocked` refuses `updateVente`, `deleteVente`,
    `updateClientPayment`, `deleteClientPayment`, `updateTournee` and `deleteTournee`, inside their transactions, with
    the note as the message. `RetourClientRepository.deleteRetour` refuses the same way (a return is never edited).
    `ClientPaymentDao.getPaymentById` is new: a DAO query, no schema.
  - **A tournée, all of it** (owner, 2026-12-11): `requireTourneeUnlocked` also refuses closing and reopening it,
    adding or removing its clients, marking one « visité » or current, and a sale made in it (`createVente` with a
    tournée). A dépôt sale stays anyone's. The note for a tournée says so: « Tournée d'un autre compte : seul son
    auteur peut y vendre, la modifier ou la clôturer. » (`LockReason.noteFor`). The manager's forced close, with a
    reason, is P6's (sync plan §12.7).
  - **A rep's camion takes the rep's returns only** (owner, 2026-12-12): `RetourClientRepository.createRetour` refuses
    the manager a client return into the camion when the camion is another account's tournée (« Camion d'un autre
    compte : seul son vendeur peut y faire un retour. Le retour au dépôt reste possible. »). Into the dépôt it stays
    the manager's. The camion is the sale's tournée; for a sale made on none, the manager's own open tournée (or one
    with no rep), no longer whichever tournée is open first, which would have been a rep's and refused for no visible
    reason. With no role, nothing changes. In the return form, once the sale is picked (`camionReturnLocked`),
    « Camion » is greyed, « Dépôt » is picked, and the note replaces the hint.
  - **The screens:** `ProductRepository.documentLock(kind, id)` (`LockedDocument`: vente, encaissement, tournée,
    retour) is read through each view model's `lockOf` and `rememberDocumentLock` (`ui/common/DocumentLockNote.kt`),
    for the one document shown. Where « Modifier » and « Supprimer » were, `DocumentLockNote` says why:
    - a sale's long-press, in Ventes and in a tournée;
    - a sale's detail menu;
    - the tournée's menu: no « Ajouter un client », « Modifier les informations », « Clôturer », « Rouvrir » or
      « Supprimer la tournée »;
    - the tournée's client strip: no « + », and tapping a client shows the note instead of its sale and visit actions;
    - an encaissement's long-press, on the client page and in the Clients section;
    - a client return's detail.

    While the lock is read (one row), the actions show for a moment; the repository refuses anyway.
  - **Tombstones:** `Housekeeping` prunes them by age only when `PilotIdentitySource.knownRole()` is `NONE`. That
    answer is null at launch until the license is read (unless a debug build has a role set), so a rep's phone never
    prunes its outbox of deletes by mistake.
  - **Not locked:** chargements (the manager's only, P6).
  - **Tests:** `DocumentLockTest` (6 unit: the role × author table, pruning, the role known only once the license is
    read). `DocumentLocksTest` (4 on the emulator): the manager is refused a rep's sale, encaissement, tournée and
    return, and nothing changes; a document without an author is the manager's, not the rep's; with no role, nothing is
    locked. `PilotWritesTest.anEditKeepsWhoRecordedTheSale` now has the author edit (P1.2's manager edit is refused
    since P1.6). 1000 unit tests; 21 pilot tests and 438 data tests on the emulator (1 failure, unrelated: see below).
    - With the tournée, all of it: a fifth `DocumentLocksTest` (the manager is refused a sale, a visit, the current
      client, closing, reopening and the client list of the rep's tournée; nothing changes; a dépôt sale is still
      the manager's; the rep may do all of it). Since only the rep touches the rep's tournée,
      `PilotWritesTest.aManagerRecordsForTheCamionsRep` has the manager make a dépôt sale (for no rep) and the rep
      close the tournée; `OpenTourneeRuleTest.reopeningCountsWithTheTourneesRep` has the rep reopen. 1000 unit tests,
      22 pilot tests on the emulator.
    - With camion returns: a sixth `DocumentLocksTest` (the manager is refused the rep's camion and nothing changes,
      returns into the dépôt for no rep; the rep returns into the camion). `OpenTourneeRuleTest`'s return test: the rep
      makes the return into the rep's camion, the manager is refused, and a sale on no tournée goes back into the
      manager's own camion, not the rep's opened first. `PilotWritesTest.aManagersDocumentsCountForNoRep` (was
      `aManagerRecordsForTheCamionsRep`): the manager records for no rep.
  - **Walk** (emulator, 2026-12-11, from « pilot-ready », not saved):
    - « Vendeur test » sold V-E13F-000003 on a new tournée.
    - As « Gérant »: its long-press, its detail menu and the tournée's menu show « Enregistré par un autre compte… »
      in place of « Supprimer » and « Modifier ». In Arabic: « سُجّل من حساب آخر… », right to left.
    - As « Aucun »: « Supprimer la vente » and « Modifier les informations » are back.
    - A sale made as « Aucun » (no author), seen as « Vendeur test »: « Document de l'entreprise : seul le gérant peut
      le modifier ou le supprimer. »
    - The tournée, all of it (2026-12-12, from « pilot-ready », not saved), on the rep's « Abadla »:
      - As « Gérant », closed: the menu offers « Statuts de visite » and the note « Tournée d'un autre compte : seul son
        auteur peut y vendre, la modifier ou la clôturer. », no « Rouvrir »; tapping its client shows the note.
      - As « Vendeur test »: « Rouvrir » is offered and works; tapping the client opens its sale and visit actions.
      - As « Gérant », open: no « + » in the client strip, no « Ajouter un client » or « Clôturer », the client's tap
        shows the note; the Dashboard's « Nouvelle vente » opens « Vente dépôt ». In Arabic: « جولة من حساب آخر:
        وحده صاحبها يمكنه البيع فيها أو تعديلها أو إغلاقها. », right to left.
      - As « Aucun »: « Ajouter un client », « Modifier les informations » and « Clôturer la tournée » are back.
    - Camion returns (2026-12-12, from « pilot-ready », not saved), a client return of the rep's V-E13F-000001 (a
      camion sale on « Abadla »):
      - As « Gérant »: the summary starts on « Dépôt », « Camion » is greyed and does nothing, and the note replaces
        the hint. Confirmed: RC-E13F-000002, into the dépôt, by the manager, for no rep. In Arabic: « شاحنة حساب
        آخر: وحده مندوبها التجاري يمكنه الإرجاع إليها. يبقى الإرجاع إلى المستودع ممكنًا. », right to left.
      - As « Vendeur test »: « Camion » is picked (where the sale left from), both are offered, the usual hint.
    - 1000 unit tests; 23 pilot tests on the emulator.
  - **Seen on the way:** `AutoBackupRunnerTest.theFirstRunSavesAVerifiedBackupToThePickedFolder` still expected the
    file name `DistriGo-auto-…`, from before the DISTRONIQ rename on `main` (557b263). Fixed on `main` (2806590).

### P1.7 The Solo pass, and P1 closed

- **Does:** no new feature: the checks of §2, run in full once.
- **Files:** none, unless a check finds something.
- **Tests:** all unit tests; the database and pilot androidTest packages on the emulator.
- **Check:** the Solo walk and the upgrade walk of §2, on the emulator, in French and in Arabic. Then the benchmark
  build, to confirm the debug card is gone.
- **As built (`business/s1`, P1.7, 2026-12-12, at `1bab54f`):** no file changed; every check passed.
  - **Tests:** 1000 unit tests; the whole `com.distrigo.app.data` androidTest package on the emulator, 440 tests
    (database, backup, and the 23 pilot tests).
  - **The Solo walk**, debug build, as « Aucun », from « pilot-ready » (not saved), once in French and once in Arabic:
    - a dépôt sale recorded, edited from 1 to 2, deleted (V-E13F-000003, then V-E13F-000005);
    - an encaissement of 50, edited to 60, deleted;
    - a client return on V-E13F-000001, recorded and deleted (RC-E13F-000002, then RC-E13F-000003);
    - a tournée « Abadla » opened, Epicerie Test added, a sale in it, the client « visité », the tournée closed. No
      location request: the permission stayed never asked;
    - the camion loaded with 2 Lait, then 1 unloaded.

    After each language, the new rows have `created_by`, `rep_id` and `user_name` null, and there is no new stamp.
  - **The upgrade walk:**
    - Solo 1.0.4 (versionCode 5, database v72) installed fresh and signed in with the test account. Data recorded:
      - a product, a supplier, and a purchase received (50 Lait);
      - a client, a dépôt sale of 4 with 100 paid, and an encaissement of 50;
      - 10 loaded into the camion;
      - an open tournée with a camion sale of 3;
      - a return of 1 into the dépôt.

      Then a backup, and the totals:
      - stock 44 (camion 7, dépôt 37);
      - the client 700 billed, 150 paid, balance 450;
      - the supplier owed 4 000;
      - the Dashboard 700 sold, 100 paid at the sale, 600 credit.

      1.0.4 also writes `user_name` null on its sales.
    - The pilot **release** build (1.0.4-b0, versionCode 10 000, same key) installed over it:
      - it opens signed in, with the tournée still open, and the same totals in French and in Arabic;
      - a backup from it, compared row by row with 1.0.4's, has every old value unchanged, the v73 columns null and
        no stamp.
    - The 1.0.4 backup restored on the pilot release build, after an encaissement of 10 made on it:
      - the preview says the backup comes from an earlier version and is updated while restoring;
      - after the restore, the encaissement is gone;
      - compared row by row again: identical to 1.0.4's, with no pilot value.

      In Arabic the restore asks to type « استعادة », which adb cannot type: the dialog was read in Arabic and the
      restore run in French (« RESTAURER »).
  - **The debug card:** none in Paramètres on the release build. It replaces the benchmark build: the same code
    (`benchmark` is `initWith(release)`), and the only build that installs over 1.0.4.

**P1 is closed (2026-12-12).** Next in `docs/sync_plan.md` §12.7: P2.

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

## 3. Decisions and risks

**Decisions (owner, 2026-12-09):**

1. **Lock by account, not by phone:** a document recorded by another account (`created_by`) is locked. « Made on
   another phone » would have locked every document of a backup restored on a new phone, which carries the old
   phone's device id.
2. **The debug card with a fake « Vendeur test »**, debug builds only, so P1 is tested before P3 on one emulator.
3. **Chargements:** `rep_id` stays null in P1; the manager picks the camion in P6.
4. **Client returns are stamped too** (P1.4), beside bons, encaissements, tournée start and close, and visits.
5. **The emulator is enough for P1.** The owner gets a second phone before P3, for real GPS, reboots and clocks, and
   for the two-phone walks.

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
