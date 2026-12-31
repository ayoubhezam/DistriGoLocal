# P3: members, join code, roles and « Vendeurs » — plan

Status: **approved by the owner 2026-12-31, with the answers of §6.** Q1–Q7 as recommended. Q8: the second phone is not
ready, so P3.1–P3.5 are walked on the emulator, and P3.6 waits for the phone. This is P3 of `docs/sync_plan.md` §12.7,
on `business/s1`: S3 without supervisors or rep codes.

- **What it gives:** the manager adds a vendeur on his phone and gets a code. The rep types the code on a new phone,
  grants the location permission, and gets a rep's app. That app is empty: data comes down in P5. Removing the vendeur
  stops their phone at its next check-in.
- **Already decided** (not open again here, §5):
  - a rep joins only with the location permission granted;
  - the server creates the rep's camion when they join;
  - the role comes from the license;
  - nothing touches live until the owner says so.
- **No Room change and no schema version.** The PD4 switches stay fixed values on the phone until P5 brings the
  settings row down (into `app_meta`, which is data, not schema: `docs/branching.md` §3.5).
- **Server:**
  - new SQL goes in drafts in `supabase/pilot/migrations/` (frozen once staging holds them; a fix is a new draft);
  - two new Business-only Edge Functions, `members` and `member-join`, are deployed to staging only, through
    `tools/staging.sh`;
  - main's Edge Functions keep their code. Only SQL they call is redefined, in drafts, for Business plans only.
- **App:** new code goes in `data/pilot/` and a new `ui/team/` package. New text goes in `strings_pilot.xml`, French and
  Arabic together.
- One part per session: code, tests, a check, then commit and push `business/s1`, and stop.
- **Devices:**
  - walks use debug builds pointed at **staging** (P3.1). The manager is on the Medium_Phone emulator; I ask before
    starting it.
  - the rep is on the second phone planned in P1 (decision 5). It is not ready yet (Q8): P3.1–P3.5 need only the
    emulator, and P3.6 and P3.7 wait for the phone;
  - the M34 keeps Solo 1.0.4.

---

## 1. Parts

### P3.1 Staging runs the license server, and debug builds can use it

- **Does:** a phone must be able to sign up, activate and check in on staging, because joining is an activation.
  - **Staging gets main's license functions,** deployed by name from the business worktree, to staging's ref only:
    `license-nonce`, `license-activate`, `license-refresh`, `code-redeem`, `device-release`, `account-delete` and
    `business-profile`. Live's copies are still deployed from `main`, as always.
  - **Staging's secrets:**
    - the license is signed with the **test key** (`tools/license/test-keys.json`), which debug builds already trust
      (`LicenseKeys.TEST`) and release builds never do. So a staging license can never open a release build;
    - `LICENSE_APP_SIGNING_DIGESTS` is the debug certificate's digest.
  - **The owner turns on two switches in staging's dashboard** (steps in the part): anonymous sign-ins on, and
    e-mail confirmation off, as on live.
  - **Debug builds can target staging:** `PILOT_SERVER=staging` in `local.properties` makes a debug build use
    staging's address and publishable key. `tools/staging.sh app-config` writes both from the CLI login, without
    printing them.
    - A release build always uses live. Gradle refuses a release build when the property is set.
    - The debug card in Paramètres says « Serveur de test » when it is set, so no walk mixes up the two.
    - `Backend.DISTRIGO` keeps live's address, which `tools/supabase_target.sh` reads.
- **Files:**
  - `tools/staging.sh`: `deploy` takes the list of functions, and there is a new `app-config` command;
  - `tools/tools_test.sh`;
  - `app/build.gradle.kts`: the pilot block, beside `PILOT_BUILD`, outside `defaultConfig`'s version lines;
  - `data/auth/AuthSession.kt` (`Backend`);
  - `ui/settings/PilotDebugCard.kt`.
- **Tests:**
  - `tools_test.sh`: `deploy` and `app-config` refuse live's ref;
  - unit: a release configuration never takes the override.
- **Check:** on the emulator, the debug build signs up on staging, enters a code made by SQL on staging, and
  activates. Staging's Studio shows the account and the phone. A read-only query on live shows nothing.
- **Built 2026-12-31** (the walk waits for the owner's two switches and the emulator):
  - `tools/staging.sh`:
    - `deploy [name…]` sends only functions in its `STAGING_FUNCTIONS` list, always by name; with no name, all of them;
    - `secrets` sets the test key `test-a`, its kid, and this PC's debug certificate digest (read from the debug
      keystore). Checked against the hashes Supabase lists: the three values are exact;
    - `app-config [off]` writes `PILOT_SERVER`, `PILOT_STAGING_URL` and `PILOT_STAGING_KEY`, and touches no other line
      of `local.properties`;
    - `check` also reads the two Auth switches from staging's public settings.
  - **Staging now runs** `sync-push` and the seven license functions. A throwaway account got a nonce from
    `license-nonce` (so the test key loads) and was deleted.
  - **Gradle:** only the debug build type gets staging's values (`BuildConfig.PILOT_STAGING_URL`/`_KEY`, empty
    elsewhere). While `PILOT_SERVER` is set, `assemble`, `bundle`, `package` and `install` of release, benchmark and
    tracing are refused (checked: `assembleRelease`, `assembleBenchmark` and `bundleRelease` stop; debug builds and
    tests run). The debug APK carries staging's address.
  - **App:** `Backend.APP` (`Backend.forBuild`): staging only for a debug build given both values, never under live's
    address. `AccountModule`'s three clients use it; `Backend.DISTRIGO` is unchanged.
  - **« Serveur de test »** shows in the debug card (with the project's id), and also as a badge on the welcome
    screen, so the walk sees which server it is on before making an account there. The debug card says « Serveur
    réel, celui de Solo » otherwise. French and Arabic.
  - A session or license from one server means nothing to the other: clear the app's data after switching
    (`supabase/pilot/README.md`).
  - **Tests:** `tools_test.sh` (secrets and app-config refuse live; deploy refuses a function outside the list;
    app-config with a stand-in CLI writes its three lines once, prints no key, and `off` removes `PILOT_SERVER` only);
    unit `TestServerTest` (5), `AuthTest` (26) and `HardcodedTextGuardTest` pass.

### P3.2 The Business plan, one phone per member, and the role in the license (SQL)

- **Does:**
  - **A `business` plan** in `public.plans`, « DISTRONIQ Business »:
    - 5 phones (Q2), the same offline window, grace and reboots as Solo, and the feature `team`;
    - a business is put on it with a code of plan `business` (`private.create_codes`), or with
      `private.extend_subscription(…, 'business', …)` for a business that already exists (Q6).
  - **The role in the license:** `issue_license` adds `role` (the member's `owner`, `manager` or `rep`) only when the
    plan has `team`.
    - A Solo or trial license keeps exactly today's claims, with no `role`. The phone already reads the claim (P1.1).
    - A role change reaches the phone at its next check-in.
  - **One phone per member,** for a `team` plan only (`activate_device`). Today seats, transfers and the « same
    phone » rule count the whole business, so one rep's new phone could take the manager's seat. Now:
    - a member's new phone can replace only that member's own phone, and the transfer list shows only their phones;
    - a member with no phone takes a free seat, or gets `seats_full` when there is none;
    - transfers are counted per member: 3 per 30 days each (Q2).

    Every other plan works exactly as today: its single member's phones are the business's.
  - **`join_with_code`:** today, when an owner reopens the business with its key on a new phone, the business's
    anonymous members with no phone are removed. Now only anonymous *owners* are removed, never a rep or a manager.
  - **`redeem_code`:** a join code typed as an activation code answers `join_code`, not `bad_code`. The app then tells
    the user to use « J'ai un code vendeur » (P3.6).
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_members_plan.sql`;
  - `supabase/tests/pilot/license_role_test.sql` and `seats_test.sql`.
- **Tests (SQL, local; main's 129 SQL checks and the functions' tests run on top of the drafts, as since P2.1):**
  - **Solo unchanged:** a Solo license's claims are the same before and after the draft, key by key. Main's seat,
    transfer and same-phone tests still pass.
  - **The role:** the owner gets `role: owner` and a rep gets `rep`; on a Solo or trial plan, no `role` key.
  - **Seats:**
    - a rep's new phone replaces the rep's old phone, never the manager's;
    - with 5 seats, a sixth member's phone gets `seats_full`;
    - a rep's 4th transfer in 30 days is refused, while the manager's first one still passes.
  - **Membership:** a removed member's check-in answers `not_member`, as today. Reopening with the key keeps every rep.
- **You check:** I paste the `ok:` lines. You read a Solo license and a Business license side by side.

### P3.3 Join codes and the rep's account (server)

- **Does:**
  - **The invitations:** `private.member_invites` holds:
    - the business, and the vendeur's name (and phone, optional);
    - the code's fingerprint only. A join code has the same 12-character format and check character as an activation
      code;
    - who made it, its expiry (7 days unused, Q7), when it was used and by which account, and when it was revoked.
  - **`members`,** an Edge Function for the owner or manager of a `team` business. It checks the role on the server.
    Its actions:
    - `list`: each vendeur's name, status (code pending, active, removed), phone model and last check-in, and camion;
    - `invite {name, phone?}`: the code, given back once. Refused when members plus pending codes already fill the
      seats;
    - `new_code {user_id}`: for a vendeur's new phone (Q1). It revokes their pending code and makes another one for
      the same account;
    - `revoke_code`;
    - `remove {user_id}`: the membership is removed and their phones are revoked. Their next check-in answers
      `not_member`. Their camion and their documents stay, so the manager can unload the camion.
  - **`member-join`,** an Edge Function called with no account: the code is the credential. Failed attempts are
    limited, by phone and by connection, by `private.code_attempts_gate`, as for activation codes.
    - **`peek {code, installation_id}`** answers `ok {business_name, vendeur_name}`, or `bad_code`, `code_used`,
      `code_expired`, `not_a_join_code` or `too_many_attempts`. It uses up nothing, so the phone asks for the
      location only after a valid code, and never for a mistyped one.
    - **`join {code, installation_id}`** does this in one transaction:
      - the vendeur's account: created at the first join (Q1), with their name and an e-mail address that receives
        no mail. It is not anonymous, so the nightly cleanup of anonymous accounts never removes it;
      - the `rep` membership and the profile name;
      - **the camion** (`private.camion_of`, P2.4): « Camion <name> »;
      - the code marked used.

      Then it hands the phone a session for that account, as a sign-in would. The account's password is random, set
      by the function at each join, never kept by it and never sent.
    - **A new code for an existing vendeur** gives the same account a new session and ends the old phone's sessions.
      The activation that follows replaces the old phone (P3.2), counted as one transfer.
  - **Smoke:** `pilot_staging.mjs` stops inserting memberships through the database. Its reps join through
    `member-join`, as a phone will.
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_join.sql`;
  - `supabase/functions/members/` and `supabase/functions/member-join/` (the Deno shell, the work, `protocol.ts`).
    They don't edit `_shared` (`docs/branching.md` §4);
  - `supabase/config.toml` (`verify_jwt = false`, as the others);
  - tests: `supabase/functions/tests/members.test.ts` and `supabase/tests/pilot/join_test.sql`;
  - `tools/staging.sh` (the deploy list), `supabase/tests/smoke/pilot_staging.mjs`.
- **Tests:**
  - **SQL:**
    - invite, then join, gives a `rep` member and « Camion Karim » in one transaction;
    - the same code a second time answers `code_used`;
    - two phones racing for one code give one account;
    - an expired code is refused, and so is an invite when the seats are full;
    - `remove` revokes the phones and keeps the camion and documents;
    - only the owner or manager of a `team` business can invite. A rep, a Solo owner and another business's member
      get `not_allowed`;
    - `peek` uses up nothing, and its failures are counted.
  - **Node:** the protocol; a session only after `join`, never after `peek`; the attempt limits.
  - **Staging smoke:** the owner invites and two reps join over HTTP. Activation itself needs a real phone's key, so
    the walks test it (P3.6).
- **You check:** in staging's Studio, the vendeur's membership, their camion, and the code's fingerprint, never the
  code itself. You read the list of answers, the words a manager or rep could see.

### P3.4 `RolePolicy`: the rep's app (app, no server)

- **Does:** `data/pilot/RolePolicy.kt` is pure. From the role and the PD4 switches, it gives the sections and actions
  each role has. Like `LicensePolicy`, it only shapes the app; the rule is the server's. A test lists every
  destination, so a new section must say which roles have it.
  - **Rep** (Q4):
    - **Has:** Tournées (their home), Clients (with encaissements and returns, from the client and the sale, as
      today), Stock camion, Paramètres › Imprimante and Langue, and Compte.
    - **Doesn't have:** the Dashboard, Dépôt vente, the Produits tab, Achats, Fournisseurs, Charges, Pertes,
      Inventaire, Rapports, the other Paramètres, Sauvegarde and Restauration, Corbeille, import/export and
      Administration.
    - **In the forms:** no purchase price, cost or margin anywhere. A line's price can't be changed and no remise can be
      given (PD4). Creating a client and selling on credit stay (PD4). The sale's product picker stays, with prices
      and no costs.
    - **Drill-downs** to a record a rep may not open (supplier, bon, inventaire, supplier returns, the product page)
      are not offered.
    - **Compte:** their name, their business, and the license's status. There is no « Saisir un code », no
      subscription offer, and no editing of « Informations de l'entreprise ». « Consultation seule » and an expired
      subscription tell the rep to contact their manager, not to pay.
    - The horizontal swipe between the tabs the rep has stays (CLAUDE.md).
  - **Manager** (owner or manager on a `team` plan): everything, as today, plus « Vendeurs » (P3.5). Compte names
    the plan « DISTRONIQ Business », where today every plan other than the trial shows « DISTRONIQ Solo ».
  - **No role:** every section, exactly as today.
  - The rule « on a rep's phone `DepotStockGuard` checks the camion only » (§12.4) comes with P5, when a rep's phone
    first holds stock.
- **Files:**
  - `data/pilot/RolePolicy.kt`, and `LocalRolePolicy` in `ui/common/`;
  - `MainActivity.kt` (the tabs and the Plus drawer), `ui/navigation/TabSwitch.kt` and `DrillDown.kt`;
  - `ParametresScreen`, `CompteScreen`, `AbonnementScreen`, `DsLicense.kt` (the rep's wording);
  - the screens that show a cost or let a price be edited, listed by a grep of `purchase_price`, `marge` and the
    price fields;
  - `strings_pilot.xml`.
- **Tests:**
  - unit: `RolePolicyTest` (role × section and role × action). No role gives every section, as today;
  - every tab and Plus destination is classified;
  - `HardcodedTextGuardTest`.
- **Check:** on the emulator, with no server, through the debug card:
  - « Vendeur test »: the rep's app, in French and Arabic;
  - « Gérant »: as today, plus « Vendeurs »;
  - « Aucun »: every menu as today.

### P3.5 « Vendeurs » on the manager's phone

- **Does:** Plus › « Vendeurs », shown only to an owner or manager on a `team` plan (`RolePolicy`).
  - **The list:** each vendeur's name; status « Code en attente », « Actif » or « Retiré »; their phone and last
    check-in; their camion. Seats appear as « 2 téléphones sur 5 ».
  - **« Ajouter un vendeur »:** a name (and phone, optional), then the code, shown once. It has « Copier » and
    « Partager » (the WhatsApp text stays in French, as the i18n rules say) and the date it expires.
  - **On a vendeur:**
    - « Nouveau code », for a new phone;
    - « Retirer », after a confirmation that says three things: their phone stops at its next check-in, what they
      recorded stays, and their camion stays to unload.
  - With no network, the screen says it needs one. Nothing is kept on the phone except what is shown.
- **Files:**
  - `ui/team/VendeursScreen.kt` and `VendeursViewModel.kt`;
  - `data/pilot/MembersClient.kt` (the `FunctionCalls` style);
  - `Screen.PlusVendeurs`, and the drawer entry in `MainActivity.kt`;
  - `strings_pilot.xml`.
- **Tests (unit, with a fake client):**
  - the list, and each answer shown in French and Arabic;
  - the code is shown once and gone after leaving the screen;
  - the WhatsApp text.
- **Check:** on the emulator against staging, as the test business's owner on the `business` plan:
  - add « Karim » and see the code;
  - « Nouveau code », then « Retirer »;
  - in French and in Arabic.

### P3.6 Joining as a rep, with the location permission

- **Does:** the welcome screen of a pilot build gains « J'ai un code vendeur », beside « J'ai un code d'activation ».
  It is on fresh installs only, as the whole onboarding is, so a phone holding another business's data never sees it.
  1. **The code:** the activation flow's code field, then `peek`. The screen says « Rejoindre <entreprise> comme
     vendeur : <nom> ».
  2. **The location notice:**
     - why: each bon saves where it was made, for the manager's map;
     - when: only when a bon is made, never in between and never in the background;
     - then Android's own prompt, for precise location (Q3).
  3. **Refused:** joining stops and says why. Nothing is sent, and the code stays unused. « Réessayer » asks again.
     Once Android no longer shows its prompt, « Ouvrir les paramètres » opens the app's settings instead.
  4. **Granted:**
     - `join`;
     - the session is saved, as a sign-in's is;
     - the phone activates in that business (`license-activate` with `business_id`, the existing call);
     - the license comes with `role: rep`, and the rep's app opens on Tournées.
  5. **If the activation fails** (no seat, the phone refused): the reason shows as activation shows it today. The
     account stays signed in, and Compte offers to try again.
  - A join code typed in « J'ai un code d'activation » answers `join_code`, and the screen points to « J'ai un code
    vendeur ».
  - A permission withdrawn after joining blocks nothing. Each bon records `no_permission` (PD6, P1.5), and P6 counts
    them.
- **Files:**
  - `ui/onboarding/WelcomeScreen.kt`, `OnboardingNavHost.kt`, and a new `ui/onboarding/JoinPages.kt` with its view
    model;
  - `data/pilot/MemberJoinClient.kt`;
  - `data/auth/AuthRepository.kt`: it takes the session `join` gives;
  - the permission request, shared with `BonLocationPrompt`;
  - `strings_pilot.xml`.
- **Tests (unit, with fakes):**
  - a bad code never asks for the location;
  - a refused permission never calls `join`;
  - after `join`, a failed activation stays signed in and can be retried;
  - `join_code` from the activation entry.
- **Check (two devices, staging):**
  - the manager adds « Karim »;
  - on the rep's phone, refuse the location: joining stops, and the code still works;
  - grant it: the rep's app, empty, with Karim's name in Compte;
  - in staging's Studio: the membership, « Camion Karim », the phone, and a license issued with `role: rep`;
  - in French and in Arabic.

### P3.7 Removing a rep, the Solo pass, and P3 closed

- **Does:** no new feature: the whole loop once, then the Solo checks of §3.
  - Invite, join, then the rep's check-in. Then « Retirer »: the rep's next check-in answers `not_member`, and the
    phone loses its license as a removed phone does today. Locking its data is P7's.
  - « Nouveau code » on a new phone: the same account and the same camion, and the old phone is revoked (Q1).
- **Files:** none, unless a check finds something.
- **Tests:**
  - all unit tests;
  - the pilot SQL and Node tests, with main's on top;
  - the `data` androidTest package on the emulator;
  - the staging smoke.
- **Check:**
  - the loop on two devices, in French and Arabic;
  - the Solo walk, as a Solo license (a `solo` code on staging): every menu as today, no « Vendeurs », no location
    request.

**P3 is closed when P3.7 passes.** Next in `docs/sync_plan.md` §12.7: P4.

---

## 2. The join, end to end

1. The manager taps « Ajouter un vendeur » and types « Karim ». `members` makes the invitation and returns its code
   once.
2. The manager sends the code by WhatsApp, or reads it out.
3. On Karim's new phone, he picks « J'ai un code vendeur » and types the code. `member-join peek` answers with the
   business and his name.
4. He reads the location notice and grants precise location. Refusing stops here, and the code stays unused.
5. `member-join join`, in one transaction: his account, the `rep` membership, « Camion Karim », the code used. Then
   his session.
6. `license-activate` with the business: one phone for him (P3.2), and a license with `role: rep`.
7. The phone shows the rep's app (P3.4), empty until P5.
8. Removal: `members remove`, then his phone's next check-in answers `not_member`.

## 3. What stays exactly the same in Solo

- **On the server:**
  - a Solo or trial license has the same claims as today, with no `role`;
  - seats, transfers and the same-phone rule work exactly as today for every plan without `team`;
  - main's Edge Functions keep their code;
  - checked by a claims comparison, and by main's 129 SQL checks and function tests run on top of the drafts.
- **On the phone, with no role:**
  - every menu, Compte and the Abonnement screen are as today;
  - no « Vendeurs »;
  - no location request.

  Only pilot builds have « J'ai un code vendeur ».
- **Moving a business to the Business plan** makes its owner's phone a « Gérant » at the next check-in. That brings
  P1's behaviour (who recorded each document, locks, deletes kept) and « Vendeurs ». Nothing is uploaded before P4.

## 4. Where we test

| What | Where | Touches live? |
|---|---|---|
| The SQL (P3.2, P3.3) | The throwaway PostgreSQL of `supabase/tests/pilot/run.sh`, with main's tests on top | No |
| The two functions' code | Node tests on this PC | No |
| The functions over HTTP, and the walks (P3.1, P3.3, P3.5–P3.7) | Staging, through `tools/staging.sh`, and debug builds pointed at it | No |
| Live | Nothing in P3. The drafts and the two functions reach it only when you say so (`supabase/pilot/README.md`) | — |

## 5. Already decided

| Decision | When | Where it lands |
|---|---|---|
| A rep joins only with the location permission granted: without it, joining stops and says why | Owner, 2026-12-11 (`docs/sync_plan.md` §12.7) | P3.6 |
| The server creates the rep's camion when they join, in the same transaction as the membership | Owner, 2026-12-13 (`docs/p2_plan.md`, P2.4) | P3.3 |
| The role comes from the signed license (`role` claim, `docs/sync_plan.md` §3.3). The phone reads it since P1.1; a change arrives at the next check-in | §3.3, P1 | P3.2 |
| Nothing touches live until the owner says so: drafts in `supabase/pilot/migrations/`, the new functions on staging only | Owner, P2 (Q2, Q8) | Every part |
| No supervisors and no rep codes in numbers. Every client is visible to every rep (PD3). The PD4 switches stay fixed. The plan comes from a code, with no Play product | §12.3, §12.8 | P3.2–P3.4 |

## 6. Decisions (owner, 2026-12-31)

Q1–Q7: as recommended. Q8: answered below.

| | Question | Answer |
|---|---|---|
| **Q1** | A rep's new phone (lost, broken, replaced) | **The same account:** the manager taps « Nouveau code », and the code reopens the vendeur's own account on the new phone. They keep the same camion, the same documents and the same name. Otherwise each phone is a new account and a new camion: the old camion must be unloaded, and the rep's history splits in two. |
| **Q2** | Seats on the `business` plan | **5 phones by default** (you and 4 reps), changed per business from Studio (`subscriptions.max_devices`). **3 phone changes per 30 days per member**, not per business, so one rep's changes never use up another's. |
| **Q3** | A rep who grants only « approximative » location (Android 12 and later) | **Ask for precise location:** an approximate position (about 2 km) puts no useful pin on the map. Approximate location stops the join, like a refusal, and says so. |
| **Q4** | The rep's sections (P3.4) | **As listed:** Tournées (their home), Clients (with encaissements and returns), Stock camion, Imprimante, Langue, Compte. Their own bons are reached from the tournée, as today. |
| **Q5** | Where « Vendeurs » is | **In Plus**, shown only to you (and a manager) on the Business plan. |
| **Q6** | How the pilot business gets the Business plan | **One SQL line from Studio,** which I write for you then (`create_codes` or `extend_subscription` with plan `business`). Administration stays as it is: changing it is `main`'s code, on your Solo phone. |
| **Q7** | How long an unused join code lasts | **7 days**, and « Nouveau code » makes another one at any time. |
| **Q8** | The rep's device for the walks | **Your second phone** (P1, decision 5), with a debug build. Running two emulators and Gradle at once doesn't fit this PC's memory. **The phone is not ready yet:** P3.1–P3.5 are walked on the emulator alone, and P3.6 (then P3.7) waits for it. |

## 7. Risks

- **`activate_device` and `issue_license` are on Solo's busiest server path.** The drafts change them only for plans
  with `team`. Every part runs main's SQL and function tests on top of the drafts, plus a key-by-key comparison of a
  Solo license.
- **`issue_license`'s newest version belongs to main's play-billing migration (`20261118140000`), which is not on
  live yet.** P3.2's draft is written over that version. So P3 going live needs play billing live first, or in the same
  push. The README will say so, and I will ask you then.
- **The code is the rep's credential** (Q1). It is kept as a fingerprint only, attempts are limited as for activation
  codes, it expires, and « Nouveau code » revokes the old one. Creating the rep's account and handing over its session
  uses Supabase Auth's admin API from the function. `account-delete` already uses that API.
- **Hiding a section protects nothing by itself.** What a rep must not see is never sent (P5, `docs/sync_plan.md` §5
  rule 1). In P3 a rep's phone holds no business data at all.
- **A rep deleting their account** from Compte: their documents and camion name no account row (P2.2, P2.3), so they
  stay. P3.3 tests it.
- **Staging's free project pauses** after a week without use. I wake it before each walk; nothing is lost.
- **Memory on this PC:** Gradle daemons stop before an emulator starts, and the other worktree's daemons stop before
  a build here (OOM seen in P1).
