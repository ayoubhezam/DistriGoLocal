# P2: the server for the Business pilot — plan

Status: **draft, waiting for the owner's review** (2026-12-12). P2 of `docs/sync_plan.md` §12.7, on `business/s1`.
No code until the owner approves this plan and answers §5.

- P2 is server only: tables, access rules, upload functions, the client-debt function and the time check. **No app
  change, no Room change.** The app starts calling the server in P4 (upload) and P5 (download).
- **Nothing in P2 touches the live Supabase project** that Solo uses (§2). Live is reached only with the owner's word,
  at a moment of their choosing, after P2 (§5, Q8).
- One part per session: SQL or code, its tests, a check, commit and push `business/s1`, stop.
- The pilot's rules (`docs/sync_plan.md` §12.2) hold everywhere. The ones that shape this plan:
  - one writer per record;
  - costs and purchase prices never leave the manager's phone, **not even to the server**: no cost column, no cost side
    table;
  - the server never refuses a sale that physically happened: it flags what looks wrong, for the manager.

---

## 1. Parts

### P2.1 The test place, and the base every table uses

- **Does:**
  - **The test place** (§2): the pilot's SQL runs on a throwaway local PostgreSQL, as the existing tests already do;
    the end-to-end check runs on a separate staging project; the business worktree can no longer reach live by
    mistake.
  - **The base:**
    - `memberships.role` also accepts `rep` (D1). `agent` stays allowed and unused (§5, Q7).
    - One sequence and one trigger give every pilot row its `server_seq` and `updated_at`. This is the pull cursor
      (`docs/sync_plan.md` §4.2): device clocks are never used for ordering.
    - A delete becomes `deleted_at`: nothing is deleted on the server.
    - Helpers in the existing style (`private.has_role`):
      - `private.member_role(business)`;
      - `private.is_rep_of(business, rep_id)`.
  - **The kill switch** (§3.5): `private.sync_control`, one row for the whole server and one per business, read
    first by every sync function.
- **Files:**
  - New:
    - `supabase/pilot/migrations/<date>_pilot_base.sql`;
    - `supabase/tests/pilot/run.sh`: the local cluster, then main's migrations, then the pilot drafts, then the pilot
      tests;
    - `supabase/tests/pilot/base_test.sql`;
    - `supabase/tests/pilot/as_user.sql`: switches to `authenticated` with a given user's JWT claims, so each test
      reads as that user;
    - `tools/staging.sh`: every staging command goes through it. It refuses to run if the target is the live
      project.
  - Changed:
    - `.gitignore`: `supabase/.staging.env`;
    - `tools/branch_guard.sh`: fails if the business worktree is linked to the live project.
  - `supabase/migrations/` (main's) is not touched (§5, Q2).
- **Tests (SQL, local):**
  - a row gets a `server_seq` above every earlier row's, on insert and on update;
  - a delete leaves the row with `deleted_at` set;
  - `rep` is accepted, and an unknown role is still refused;
  - the switch, off for one business, answers `paused` for that business only;
  - the guard refuses a worktree linked to live, and `staging.sh` refuses the live ref.
- **You check:** I paste the list of `ok:` lines (one per rule). In the business worktree, `npx supabase db push`
  fails because no project is linked.

### P2.2 Catalogue, places, settings and camions, with their access rules

- **Does:** 10 tables. Each table has:
  - `business_id` and `id uuid` (the phone's `uuid`);
  - `server_seq`, `updated_at` and `deleted_at`;
  - `client_updated_at` (the phone's time, for information only);
  - `origin_device_id`, and `version` where Room has one;
  - an index on `(business_id, server_seq)`.

  The tables:
  - **Catalogue:** `products`, `categories`, `sous_categories`, `marques`, `product_barcodes`,
    `product_images`. `products` has **no** `purchase_price`, `supplier_id` or `supplier_name` column.
  - **Places:** `secteurs`, `quartiers`.
  - **Settings:** `business_settings_shared`, one row per business. It holds only what a rep's phone needs (§5, Q3).
  - **Camions:** `stock_locations`, one camion per rep (D3).
  - **Rules (RLS):**
    - members of the business read;
    - nobody, not even the owner, writes through PostgREST: every write goes through the upload functions (P2.4).
      The `authenticated` role gets `select` only, as on `memberships` today.
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_catalogue.sql`;
  - `supabase/tests/pilot/catalogue_rls_test.sql`.
- **Tests (SQL, local), for every table, read as six users:** the owner, a manager, rep A, rep B, a member of another
  business, and `anon`.
  - The three members of the business read all its rows. The other business's member and `anon` read none.
  - `insert`, `update` and `delete` are refused for all six.
  - No pilot table has a column named like a cost (`purchase_price`, `cost`, `marge`, `supplier`). The test reads
    `information_schema`, so a cost column added later fails it.
- **You check:** in the staging project's Studio (P2.7), open `products` as rep A (« impersonate »): there's no price
  you shouldn't see.

### P2.3 Sales documents, tournées, chargements and stamps, with their access rules

- **Does:** 13 tables, with the same columns as P2.2 plus `created_by` and `rep_id`:
  - **Sales:** `ventes`, `vente_items` (without `purchase_price_snapshot` or `cost_estimated`), `client_payments`,
    `retour_client`, `retour_client_items` (without `purchase_price_snapshot`).
  - **Tournées:** `tournees`, `tournee_clients`, `tournee_secteurs`.
  - **Chargements:** `chargement_sessions`, `chargements`, `chargement_items`, each naming its camion.
  - **Trust stamps:** `trust_stamps`, P1.4's fields plus the server's time (P2.6).
  - **Clients:** `clients` (here, not in P2.2, because reps create them).
  - **Rules:**
    - The owner and manager read everything.
    - A rep reads:
      - their own documents, tournées and stamps (`rep_id` is them);
      - the chargements of their camion;
      - every client of the business (PD3).
    - A rep never reads another rep's ventes, payments, returns, tournées, stamps or chargements.
    - Writes go through the functions only, as in P2.2.
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_documents.sql`;
  - `supabase/tests/pilot/documents_rls_test.sql`.
- **Tests (SQL, local), the six users of P2.2 on every table:**
  - rep A reads their own rows and none of rep B's, table by table, including lines and stamps reached through their
    parent;
  - the manager reads both reps';
  - a manager's own vente has `rep_id` null: no rep reads it;
  - the cost-column test of P2.2 covers these tables too.
- **You check:** as rep A in staging Studio, `ventes` lists only rep A's bons.

### P2.4 The upload functions

- **Does:**
  - `private.push_document(user, device, kind, doc)`, one transaction per document, for 5 rep documents:
    - `vente` with its lines and stamps;
    - `client_payment`;
    - `retour_client` with its lines;
    - `tournee` with its clients, secteurs, visits and stamps;
    - `client` (a client the rep created).
  - The same function takes the manager's data:
    - the catalogue rows, secteurs, quartiers, the shared settings;
    - clients (every field);
    - chargements (with their sessions and lines);
    - the manager's own ventes, payments and returns, which the debt needs (PD2).
  - **Idempotent** (§3.1): the document's uuid is its key.
    - Sending the same document twice answers `duplicate` and changes nothing.
    - The same uuid with different content answers `conflict`: the server keeps its copy, and the manager is shown
      both.
  - **The server stamps what the phone must not choose:**
    - `business_id` comes from the membership;
    - `created_by` is the signed-in user;
    - `rep_id` is the rep themselves.

    What the phone sends in those fields is checked against this; it never overrides it.
  - **Role rules:**
    - A rep sends only the 5 rep kinds. A chargement or a catalogue row from a rep is refused (`not_allowed`).
    - A rep's client edit touches only phone, address, GPS, photo and note (`docs/sync_plan.md` §5).
    - A sent document is locked (PD5): a second, different version of a rep's document is a `conflict`, never an
      update.
  - **Flags, not refusals** (§12.2 and Q5):
    - a rep's line price differs from the product's price;
    - a rep gave a remise;
    - two documents share a `numero`.

    The document is accepted and the flag is kept for P6's screens.
  - **Order:** a document that names a client or product the server doesn't hold yet answers `retry_later`
    (`unknown_reference`), never `refused`: the phone sends master data first and retries.
  - **Answer per document:**
    - `accepted`, with `server_seq` and `version`;
    - `duplicate`;
    - `conflict`;
    - `retry_later`, with a reason;
    - `refused`, with a reason the app can show in French and Arabic.
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_push.sql`;
  - `supabase/tests/pilot/push_test.sql`.
- **Tests (SQL, local):**
  - each kind accepted once;
  - the same document sent 3 times: one row, the same lines, `duplicate` twice;
  - a changed copy gives `conflict`, and the server's copy is unchanged;
  - a rep's chargement is refused;
  - a forged `created_by` or `rep_id` is replaced by the true one;
  - an unknown client answers `retry_later`, then `accepted` once the client is sent;
  - a price difference and a remise are flagged and accepted;
  - a document whose lines fail half-way leaves nothing behind.
- **You check:** I paste the `ok:` lines. You read the list of answers and reasons (§3.6), the words a rep could see.

### P2.5 The Edge Function `sync-push`: size, rate and the switch

- **Does:** the one HTTP door for uploads. It is new, lives on `business/s1`, and is deployed only to staging in P2.
  It doesn't edit `_shared` (`docs/branching.md` §4). For each call it checks, in this order:
  1. the JWT, and an active device of an active member (a removed member gets `not_member`, as license check-ins do);
  2. the kill switch, server-wide then per business (§3.5);
  3. the size (§3.3): the body is read with a cap. Too big answers `413`, without reading on;
  4. the rate (§3.4), per device then per business. Over the limit answers `429` with `Retry-After`.

  It then calls `private.push_document` once per document, each in its own transaction, so one bad document never
  blocks the others. It answers the list of results.

  A log row per call (device, counts per answer, duration, never the content) is kept 30 days.
- **Files:**
  - `supabase/functions/sync-push/index.ts`, `limits.ts`, `protocol.ts`;
  - `supabase/pilot/migrations/<date>_pilot_limits.sql` (`private.sync_calls` and the counting function);
  - `supabase/functions/tests/sync_push.test.ts` (the Node tests the functions already have).
- **Tests:**
  - **Node:** a body over the cap is refused before it is fully read; a 51st document is refused; the limits'
    arithmetic at the edges (the 30th call passes, the 31st waits, and the wait is right);
  - **SQL:** the counting is per device and per business; old counts are pruned.
- **You check:** the limits table of §3 (numbers you can change).

### P2.6 Client debt, and the time check

- **Does:**
  - **Client debt (PD2):** `public.client_debts(since_seq)`, an RPC the phone calls (P5).
    - Per client: the sum of all the client's ventes, payments and returns, the manager's included, with the formula
      the phone uses (`recomputeBalance` is already SQL).
    - A rep gets the figure for every client of the business (PD3), never the documents behind it.
    - The rep's own bons not yet sent are added on the phone (P5).
  - **The time check (§12.5):** with each upload the phone sends its uptime counter and boot count at that moment.
    For each stamp the server writes `server_at` and how sure it is:
    - **`exact`:** same boot. The server's time at upload minus the uptime passed since the stamp.
    - **`floor`:** a reboot in between, or no boot count. The `TrustedClock` floor; P6 shows it as « ≈ ».
    - **A badge:** the phone's date was more than 5 minutes off `server_at`, or the date was set by hand.
    - **`invalid`:** the counter is lower at upload than at the stamp with no reboot, which is impossible. The badge
      is shown and the floor is used.
- **Files:**
  - `supabase/pilot/migrations/<date>_pilot_debts_times.sql`;
  - `supabase/tests/pilot/debts_test.sql`, `times_test.sql`.
- **Tests (SQL, local):**
  - **Debt:**
    - fixtures with a sale on credit, a payment, a return, and a manager's sale give the same balance as the phone's
      formula, on the same data;
    - a rep reads the figure and no row of rep B's documents.
  - **Times:**
    - no reboot, and a stamp from 2 hours ago: exact, within a second;
    - a reboot: the floor;
    - the phone's date set 3 hours ahead: exact, with a badge;
    - a counter gone backwards: `invalid`;
    - no boot count: the floor.
- **You check:** the time cases as a short table, in words: what the manager would see in each.

### P2.7 End to end on staging

- **Does:**
  - Every pilot draft is applied to the staging project, and `sync-push` is deployed there, through
    `tools/staging.sh`.
  - Three test users (an owner, rep A and rep B) are created in staging, and a smoke script runs against them, over
    real HTTP and PostgREST:
    - every kind uploaded;
    - the same document twice;
    - a body too big (`413`);
    - a burst (`429` with `Retry-After`);
    - the kill switch on, then off;
    - rep A reading every table: no cost column, no rep B row;
    - the debts;
    - a stamp's time.
  - Nothing is deployed to live.
- **Files:**
  - `supabase/tests/smoke/pilot_staging.mjs`;
  - `docs/p2_plan.md` « As built »;
  - `supabase/pilot/README.md`: how the drafts reach main and live, when you say so.
- **Tests:** the smoke script, every line `ok`.
- **You check:**
  - in staging Studio, impersonate rep A and browse `ventes`, `vente_items` and `products`;
  - flip the switch for the test business and see the next push answer `paused`.

---

## 2. Where we test

| What | Where | Touches live? |
|---|---|---|
| Every SQL part (P2.1–P2.6) | A throwaway PostgreSQL 18 on this PC (`supabase/tests/pilot/run.sh`). Same approach as today's `supabase/tests/local/run.sh`: no Docker, deleted after each run | No |
| The Edge Function's code | Node tests on this PC | No |
| End to end: HTTP, JWT, PostgREST, Edge runtime (P2.7) | A **separate Supabase project**, « distroniq-staging », that you create (§5, Q1) | No |
| Live (Solo's project) | Nothing in P2. Only on your word, after P2 (Q8) | — |

**Guards so live cannot be reached by mistake:**
- **No link from the business worktree.** Today its `supabase/.temp` was copied from main's, so it is **linked to
  live**. P2.1 removes that link, and `tools/branch_guard.sh` fails if it comes back.
- **Staging through one script only.** Staging is reached only through `tools/staging.sh`. It reads staging's
  project ref from `supabase/.staging.env` (gitignored), and stops if that ref is live's.
- **Drafts stay off main.** Pilot migrations live in `supabase/pilot/migrations/` on `business/s1`. They stay out of
  main's `supabase/migrations/` until you approve going live. Main's next `supabase db push` for a Solo fix can then
  never carry them to live by accident (Q2).
- **Secrets.** Staging's keys and database password never pass through me: you paste them into
  `supabase/.staging.env`, and the scripts read them without printing them.

---

## 3. Robustness rules

These hold for every sync function, P2 and later (P4, P5).

### 3.1 Idempotent uploads

- Every document has the uuid the phone gave it, and that uuid is its primary key on the server. The insert is
  `insert … on conflict (id) do nothing`, then the stored digest of the document (header and lines) is compared:
  - same digest: `duplicate`, a success for the phone;
  - different digest: `conflict`. The server keeps its copy, and nothing is overwritten.
- A document is all or nothing: header, lines, movements and stamps go in one transaction.
- Lines are keyed by their own uuid, so a retry never doubles a line.

### 3.2 Retry with backoff (a contract; the phone side is built in P4)

| Answer | Retry? |
|---|---|
| Network error, `5xx` | Yes, with backoff |
| `429`, `paused` | Yes, not before `Retry-After` |
| `retry_later` (an unknown reference) | Yes, after the master data is sent |
| `accepted`, `duplicate` | Done |
| `conflict`, `refused` | No. Kept on the phone, shown in the sync status screen, never dropped |

- **Backoff:** 30 s, doubling, capped at 1 h, ± 20 % jitter. WorkManager runs it, with no foreground service.
- A document still at `retry_later` after 24 h is shown in the status screen.

### 3.3 Request size limits

| Limit | Value |
|---|---|
| Body | 512 KB, read with a cap (`413` past it) |
| Documents per call | 50 |
| Lines per document | 300 |
| Text fields | Names 200 characters, notes 1 000 |
| Numbers | Quantities 0 < q ≤ 1 000 000 (3 decimals); amounts 0 ≤ a ≤ 1 000 000 000 (2 decimals) |

Photos are not in these calls (P4, Storage, with their own limit).

### 3.4 Rate limits

| Who | Limit |
|---|---|
| Per device | 30 calls a minute; 5 000 documents a day |
| Per business | 300 calls a minute |
| The manager's first upload (P4) | A higher ceiling, for the owner or manager only |

- Over a limit: `429` with `Retry-After`. Nothing is lost, the phone waits.
- Counted in `private.sync_calls`, as the activation codes' `code_attempts` already count attempts.
- The numbers are a start, to tune after the pilot's first week (Q4).

### 3.5 The kill switch

- **Where:** `private.sync_control`, with one server-wide row and one row per business:
  - `push_enabled`, `pull_enabled`;
  - `min_build`: older builds get `update_required`;
  - a reason key.
- **When it is off:** every sync call answers `paused` with a `Retry-After`. Phones keep selling offline, and their
  documents wait. Nothing is refused or dropped.
- **Who flips it:** you, from Studio, with one SQL call (`private.set_sync_paused(...)`), as `codes-admin` calls are
  made today.

### 3.6 Access rules (RLS) tested per role

- **Every table is tested, read and write**, as six users: owner, manager, rep A, rep B, another business's member,
  and `anon`.
- **A rep never reads costs.** Pilot tables have no cost column at all. A test reads `information_schema` and fails if
  one appears.
- **A rep never reads another rep's data:** ventes, lines, payments, returns, tournées, stamps and chargements.
- **No direct writes.** No table is writable through PostgREST by anyone. Writes go through the functions, which take
  the user from the JWT, never from the body.
- **Functions are fenced.** Private functions are `security definer` with `set search_path = ''`. Executing them is
  revoked from `anon` and `authenticated`, in the existing style.

### 3.7 Answers the app can show

Every `refused` and `retry_later` carries a reason key. The P4 status screen shows it in French and in Arabic. The
server never sends a sentence.

---

## 4. Risks

- **Drafts kept off main for weeks** may drift from main's migrations. Each part runs the pilot tests on top of main's
  latest migrations, and a draft gets its final date the day it moves to main.
- **Price flags on offline sales:** a rep whose catalogue is a day old will sell at yesterday's price. The flag
  would then fire often. P6 shows it with the price the rep's phone had, so the manager sees why.
- **Uptime-based exact times** trust the phone's uptime counter. A rooted phone could fake it. That is a sign for the
  manager, not a proof, like the fake-location flag.
- **Rate counting costs one write per call.** That is fine for a pilot of a few reps; it would be revisited before a
  large customer.
- **A free staging project pauses after a week without use.** P2.7 wakes it before the walk; nothing is lost.
- **The debt formula must stay the phone's.** If the phone's `recomputeBalance` changes on main, the server's must
  change with it. The P2.6 fixtures are written so one test runs both on the same data.
- **`memberships.role` is a live table** that Solo uses. The change only widens its check: nothing Solo has stored can
  fail it.

## 5. Open questions for you

1. **Staging:** a second Supabase project, which you create (recommended)? Or a local Supabase in Docker? Docker
   isn't installed, and with the emulator running it would leave this PC short of memory. Inside your Pro
   organization a second project adds its own compute cost; in a separate free organization it costs nothing but
   pauses after a week without use.
2. **Drafts:** keep the pilot migrations committed on `business/s1` in `supabase/pilot/migrations/`, and move them to
   main only when you approve going live (recommended)? `docs/branching.md` §4 asks for drafts to move to main once
   they hold. With P2, that would put them one Solo `db push` away from live.
3. **Settings on a rep's phone:** business name, logo, and the receipt header and footer; the D6/PD4 switches; the
   strict-stock rule (camion only). Nothing else (not the cost method, the commission or the remise maximum). Is
   that right?
4. **Limits:** the numbers of §3.3 and §3.4, to start with, then tune after the first week?
5. **A rep's line price that differs from the product's price, or a remise:** flag and accept (recommended, « never
   refuse a sale that happened »), or refuse?
6. **The same document sent again with different content:** keep the server's copy and show you both (recommended)?
7. **`agent`:** add `rep` beside it and leave `agent` unused (recommended)? Or rename it? Renaming touches rows Solo
   has stored.
8. **Going live:** only after P2.7, at a moment you choose, probably at the start of P4 when the first real phone
   uploads? It would be one step: the drafts move to main, then `db push` and the function deploy.
