# DistriGo: shared database on Supabase, offline-first with Room — plan

Status: **decisions taken 2026-11-13 (§2); no code written yet; implementation starts at S1 on the owner's word.**
**2026-12-09: the Business pilot (§12) comes first: a part of S1–S8 with its own decisions, built on `business/s1`.**
Written 2026-11-13 from a review of the Room entities, the trigger layer, the repositories, the auth and license code
and `supabase/`. This is the "architectural proposal agreed before any code" that Phase 4 was waiting for.

---

## 1. Context

### 1.1 Goal

A manager, supervisors and several sales reps work on **one business's data**, each on their own phone, in the same
app. Every phone keeps working with no network: **Room stays the database the screens read and write**; Supabase
(Postgres) is the shared copy the phones exchange changes through, and the place the rules about who sees what are
enforced.

DistriGo Solo stays a product. A Solo phone never syncs, and everything in S1 must work with no server at all. Sync is
a feature of a Business plan (the license's `feat` claim), not a new app.

### 1.2 What already helps (checked in the code)

| Area | Where | What it gives sync |
|---|---|---|
| Row identity | `uuid` column + unique index on every business table, `RowUuid.kt` | The same row is recognised on two phones. Built-in types and the settings row get the same UUID everywhere (`defaultTypeUuid`). |
| Change tracking | `ChangeTracking.kt`: `UpdatedAtTriggers`, `DocumentTriggers` | `updated_at` and `version` move only on a real edit and ignore derived columns. A change to any line or movement bumps its document's `version`: "is this document dirty" is one comparison. An explicit `updated_at` in a write is kept, which is what applying a remote row needs. |
| Deletes | `TombstoneTriggers`, `deleted_at` on master data | A hard delete leaves the row's uuid and the device; master data is only marked, so history keeps something to point at. |
| Ledgers | `StockLedger.kt`, `ClientDao.recomputeBalance`, `SupplierDao.recomputeBalance`, `PaymentAllocation` | `stock`, `camion_stock`, `balance` and `reste` are caches of sums. Sync carries the movements and the documents; each phone recomputes. |
| Device | `DeviceIdentity` (in `noBackupFilesDir`), `OriginTriggers`, `app_meta.device_id` / `database_id` / `business_id` | A cloned phone is a new device; each row says where it was made; a database belongs to one business. |
| Numbers | `DocumentNumbers.kt`, `DocumentCounterMarks` | Numbers are assigned offline, per phone, and a synced document keeps the number it was printed with. |
| Photos | `ImageStore` (`img:<sha256>`) | Content-addressed: the same photo is one object in storage, uploaded once. |
| Time | `docs/data/timestamps.md` | Instants are UTC; calendar dates are local days. |
| Snapshots on lines | `product_name`, `client_name`, `unit_type`, prices on the lines | A document reads on its own, even on a phone that does not hold the product's full row. |
| Drafts | the four `*_drafts` tables | Local by design: no `uuid`, never tracked. |
| Server | `supabase/migrations/20261010120000_accounts_and_licenses.sql` | Auth (e-mail, Google, anonymous by code), `businesses`, `memberships` with a role, `private.is_member` / `has_role` / `shares_business`, the `public` / `private` split, seats per business, a SQL test harness (`supabase/tests/local`). |
| License | `data/license/*`, `License.kt` | A signed token, verified offline, with the business (`org`), a `feat` list, a check-in that already answers `not_member` and revokes. |
| HTTP and jobs | `FunctionCalls.kt`, `AuthRepository`, WorkManager workers | Calls as the signed-in account with one token renewal; background jobs without a foreground service. |
| Two-layer rules | `LicensePolicy` + `LicenseWriteGate`, `StockPolicy` + `DepotStockGuard` | The pattern roles will follow: a policy shapes the screens, a lower layer is the rule. |
| "Moved underneath" | `VenteFingerprint`, `base_fingerprint` on drafts | An edit already knows when its document changed since it was opened. |

### 1.3 What assumes one phone holds everything

| # | Assumption | Where | Why it breaks with several phones |
|---|---|---|---|
| A1 | No user on any row; no role in the app | `user_name` is free text and the four form ViewModels pass `""`; `memberships.role` exists only on the server | Nothing can say whose sale it is, and nothing can be hidden by role. |
| A2 | One camion | `products.camion_stock`, chargements name no tournée or rep, `requireNoOtherOpenTournee` | Two reps would sell from the same figure. |
| A3 | The phone holds the full history | The guard trigger forces `stock = Σ local movements`; `recomputeBalance` sums local documents | A rep who receives part of the history computes wrong stock and wrong debt. |
| A4 | Documents are rewritten and deleted | `updateVente` deletes and re-inserts lines and movements, `deleteVente` hard-deletes, payments are edited and deleted | Two phones rewriting the same sale cannot be merged; a sale another phone already reported on disappears. |
| A5 | Costs live in shared rows | `products.purchase_price`, `vente_items.purchase_price_snapshot`, the snapshots on pertes, inventory and return lines | Row-level security filters rows, not columns. |
| A6 | Relations are local Int ids | every `*_id` column, and the polymorphic `source_type` / `source_id` on `stock_movements` and `pertes` | An id means nothing on another phone. |
| A7 | Housekeeping and gates know no sync | tombstones pruned at 90 days (`Housekeeping`), `LicenseWriteGate` refuses every write on a read-only phone, `commission_periods` unique on the period alone | A delete could be forgotten before it is sent; a pull would be refused; two reps cannot each have a September. |

---

## 2. Decisions (owner, 2026-11-13: "go with your recommendations")

| | Question | Decision |
|---|---|---|
| **D1** | Roles | `owner`, `manager`, `supervisor`, `rep`. `agent` is renamed `rep`. A supervisor leads a team of reps: sees the team's documents and clients, loads their trucks, sees no costs, no purchases, no settings. The owner is a manager who also holds the subscription and the account. |
| **D2** | What a rep sees of a client's debt | Their own sales in full, and the **headers** (date, number, total, paid) of the client's other sales, payments and returns, for the clients they serve. The balance and « reste par facture » then compute on the phone, offline, with today's code. |
| **D3** | Camions | One per rep. A rep's phone is the only one that sells from it. |
| **D4** | Corrections | Until a document has been sent, its author edits or deletes it as today. Once sent, a rep **voids** it (annulation) and records a new one; only an owner or manager edits a sent document. |
| **D5** | Numbers | Printed offline, prefixed with the rep's code: `V-R03-000124`. No business-wide sequence for now; if factures need one later, the server assigns it at sync, beside the printed number. |
| **D6** | What a rep may do | Three switches of the business, with these defaults: create clients **yes**, sell on credit **yes**, change a line's price **no**. Confirmed by the owner 2026-12-09, with a fourth: give a remise **no** (§12.3). Each is a switch the owner can flip. |

---

## 3. Accounts and roles

### 3.1 Members

`public.memberships` gains what a role needs to mean something:

| Column | For |
|---|---|
| `role` | check becomes `owner / manager / supervisor / rep` (D1) |
| `rep_code` | `R03`: unique in the business, allocated by the server, printed in numbers (D5) |
| `supervisor_id` | the supervisor a rep reports to; null for none |
| `scope_version` | bumped when the member's secteurs, team or role change: the phone pulls again from zero (§6.3) |

and a table `member_secteurs (business_id, user_id, secteur_id)`: the secteurs a rep serves. A rep's clients are the
clients of those secteurs, plus the ones they created.

### 3.2 How a rep gets an account

Reps often have no e-mail. The manager taps « Ajouter un vendeur », the server creates a **join code**, the rep types
it on the welcome screen. This is the activation-code flow already built (anonymous account, `code-redeem`): the code
now binds the new account to an existing business as a member, where an activation code creates a business. The rep
can give the account an e-mail later, as a code account already can.

`create_business` is still never called for them (license doc §6.2: "a trigger would give every future agent a
business").

### 3.3 The role on the phone

The license already travels to the phone signed, is checked offline and renewed at each check-in. It gains two claims:
`role` and `rep` (the code). So:

- the role is known with no network, and cannot be edited on the phone;
- a role change arrives at the next check-in; a removed member's check-in answers `not_member`, which already revokes;
- the offline window (14 days today) is the longest a removed rep keeps working. On `not_member` the phone locks the
  business's data (S8).

`RolePolicy`, beside `LicensePolicy`: pure, from the role and the three switches of D6, read by navigation and the
screens (which sections exist, which actions show). It only shapes the app. The rule is the server's (§5).

### 3.4 Seats

A `business` plan with N devices; one active device per member. `activate_device` already counts seats per business
and answers `choose_business` / `not_member`.

---

## 4. Server schema

### 4.1 Which tables

39 of the 45 Room tables are business data and go to Supabase; 6 stay on the phone.

| Group | Tables |
|---|---|
| Catalogue | `products`, `categories`, `sous_categories`, `marques`, `product_barcodes`, `product_images` |
| Parties and places | `clients`, `suppliers`, `secteurs`, `quartiers` |
| Sales | `ventes`, `vente_items`, `client_payments`, `retour_client`, `retour_client_items` |
| Purchases | `purchase_orders`, `purchase_order_items`, `supplier_payments`, `retour_fournisseur`, `retour_fournisseur_items`, `price_history` |
| Stock | `stock_movements`, `chargement_sessions`, `chargements`, `chargement_items`, `inventory_sessions`, `inventory_items`, `pertes`, `perte_types` |
| Tournées | `tournees`, `tournee_clients`, `tournee_secteurs` |
| Charges and commission | `charges`, `charge_types`, `charge_subtypes`, `target_policies`, `policy_tiers`, `commission_periods` |
| Settings | `business_settings` (one row per business) |
| **Phone only** | `vente_drafts`, `purchase_drafts`, `tournee_vente_drafts`, `chargement_drafts`, `app_meta`, `tombstones` (it becomes the outbox of deletes), and the new `sync_marks` (§6.1) |

Also phone only, as today: printer settings, language, the session and the license.

### 4.2 Mapping rules

| Room | Supabase | Note |
|---|---|---|
| `id` Int, autoincrement | not sent | Room keeps it: navigation, paging cursors and draft JSON use it. |
| `uuid` text | `id uuid primary key` | The row's identity. |
| `client_id`, `vente_id`, … Int | `client_id uuid references …` | Translated at the edge of the sync layer, both ways (A6). `source_type` / `source_id` are translated by type. |
| — | `business_id uuid not null` | On every row, even where a join would find it: each policy is one indexed check (license doc §6.2). |
| — | `created_by uuid`, `rep_id uuid` | New (A1). Null on rows made before: they are the business's. |
| `created_at` ISO text, UTC | `timestamptz` | |
| `updated_at`, `deleted_at` epoch ms | `timestamptz` | The device's `updated_at` is kept as `client_updated_at`, for information only. |
| `date`, `session_date`, `expiry_date` `yyyy-MM-dd` | `date` | Local days stay local days. |
| `version` | `version int` | Compared on an edit of a sent document (§6.5). |
| — | `server_seq bigint` | Set by a trigger on every insert and update, from one sequence: the pull cursor. Device clocks are never trusted for ordering. |
| `origin_device_id` | same | |
| `numero` | same, indexed, **not unique** | The uuid identifies a document (`DocumentNumbers.kt`). A duplicate number is flagged to the manager (§9). |
| `stock`, `camion_stock`, `balance`, `reste` | not sent | Derived. The server computes its own (§7.4). |
| `*_image_uri`, `image_ref`, `logo_ref` (`img:<sha256>`) | same text | The file is in Storage at `<business_id>/<sha256>.jpg`. |
| REAL money | `numeric(14,2)` | Rounded as `Amount.normalize` does. |
| REAL quantities | `numeric(14,3)` | As `Quantity`. |
| hard delete + tombstone | `deleted_at` set | Nothing is deleted on the server. |

`pertes.photo_path` is a file path on the phone today, not an `img:` reference: it moves to the image store in S1, or
a perte's photo would mean nothing elsewhere.

### 4.3 Costs apart (A5)

Every cost column moves to a side table only owners and managers can read:

| Side table | Holds |
|---|---|
| `product_costs` | `purchase_price`, `supplier_id`, `supplier_name` of a product |
| `vente_item_costs` | `purchase_price_snapshot`, `cost_estimated` |
| `retour_client_item_costs` | `purchase_price_snapshot` |
| `perte_costs` | `purchase_price_snapshot`, `valeur_totale` |
| `inventory_item_costs` | `purchase_price_snapshot`, `valeur_ecart` |

Room keeps its columns. On a rep's or supervisor's phone they hold 0, nothing that shows a cost or a margin exists
for that role, and the server fills the real cost of a rep's sale when it arrives (§7.5).

### 4.4 Stock locations (A2, D3)

`stock_locations (id, business_id, kind 'depot' | 'camion', rep_id, name)`: the dépôt, and one camion per rep.

- `stock_movements`, `chargements`, `pertes` and `retour_client` name a location beside `emplacement`.
- `tournees` gain `rep_id`; one open tournée **per rep**.
- On the server, stock is per (product, location).
- On a rep's phone, « le camion » stays one figure, theirs. On a manager's phone `camion_stock` is the total of all
  camions, and a new read gives the split by camion.

---

## 5. Row-level security

The style is the existing one: `private.has_role(business_id, array[…])` in a `(select …)`, security definer, one
indexed check a policy. New helpers: `private.serves_client(client_id)` (the client's secteur is one of mine, or I
created it), `private.leads(rep_id)` (I am that rep's supervisor).

| Data | Owner, manager | Supervisor | Rep |
|---|---|---|---|
| Catalogue (no costs) | read, write | read | read |
| Cost side tables, purchases, suppliers, supplier payments and returns, price history | read, write | nothing | nothing |
| Secteurs, quartiers | read, write | read | read |
| Clients | read, write | read, write: their team's secteurs | read: the clients they serve; create (D6); edit phone, address, GPS, photo, note |
| Ventes, client returns: full document | all | their team's | their own |
| Ventes, payments, returns: headers of the clients they serve (D2) | — | — | read |
| Client payments | all | their team's | insert and read their own |
| Tournées, tournée clients and secteurs | all | their team's | their own |
| Chargements | read, write | read, write: their team's camions | read: their camion |
| Stock movements | all | their team's camions | their camion |
| Pertes | read, write | read: their team's | insert and read: their camion |
| Inventaire | read, write | read | nothing |
| Charges | read, write | nothing | nothing (a rep's expenses: later, with the rep version) |
| Commission policies and periods | read, write | read: their team's | read: their own |
| Business settings | read, write | read | read |
| Members, devices | read, write (owner: roles) | read: their team | themselves |

Three rules stand above the table:

1. **What a role must not know is never sent.** A phone is in its holder's hands; hiding a field in a screen protects
   nothing. This is why costs have their own tables.
2. **Documents are written through functions, not tables** (§7.2). The app's role holds no insert, update or delete on
   document tables, as it holds none on the license tables today.
3. **Every policy has a SQL test per role**, in the existing harness, before the app uses the table.

---

## 6. Sync layer

A new `data/sync/` package. It talks PostgREST and RPC through the app's OkHttp client and Gson, as `FunctionCalls`
does: no SDK.

### 6.1 What the phone remembers

`sync_marks (table_name, row_uuid, pushed_version, server_seq)`, a local table, never sent.

- A standalone row (the 24 tables with a `version`) is **dirty** when it has no mark, or its `version` is above
  `pushed_version`. Lines and movements are sent with their document, so they need no mark.
- Because the triggers do the tracking, **no repository changes to make a write visible to sync**: every write path,
  present and future, is covered, as it is for `updated_at`.
- A tombstone is the pending delete of its row. It is removed once sent; pruning by age (90 days) applies only to
  phones that do not sync.
- One cursor per table in `app_meta` (`sync.cursor.<table>`), and `sync.scope_version`.

### 6.2 Up

One RPC call per document: the header, its lines and its movements as one JSON, applied in one transaction on the
server (§7.2). Idempotent on the uuid: sending the same sale twice changes nothing.

Order: master data the phone created (a new client) first, then documents oldest first, then deletes. The answer says,
per document: accepted (with its server version), or refused with a reason the user can read. A refused document stays
on the phone, marked, and is shown in the sync status screen; it is never silently dropped.

Photos go up separately, by hash, only when the server does not hold them.

### 6.3 Down

Per table: rows of the business with `server_seq` above the cursor, in order, by pages. RLS decides what comes back;
the phone asks the same question whatever its role.

- **Out-of-order commits.** A sequence value is taken before its transaction commits, so a row can appear behind the
  cursor. Each pull re-reads a short overlap behind its cursor; applying a row twice is harmless.
- **Scope changes.** When a rep is given a secteur, old rows become visible that the cursor has passed. The license
  check-in and each pull carry the member's `scope_version`; when it moves, the phone resets its cursors for the
  scoped tables and pulls again, and drops the rows it no longer serves.
- **Deletes** come down as rows with `deleted_at`: a document is deleted locally, master data is marked.

### 6.4 Applying what came down

In one Room transaction per page, with `app_meta.sync.applying` set, the same device as `stock.ledger_writing`:

- the document and tombstone triggers stay quiet, so a pulled row is not seen as a local change and sent back;
- `LicenseWriteGate` lets it through (a new `Allowance.SYNC_APPLY`): a phone in « Consultation seule » still reads;
- parents before children, uuids translated to local ids;
- `updated_at`, `origin_device_id` and `numero` are written explicitly, which the triggers already respect;
- the stock ledger triggers recompute stock by themselves; `recomputeBalance` runs once for each client and supplier
  touched;
- the row's mark is written with its server version.

### 6.5 Conflicts

| Kind of data | Rule |
|---|---|
| Sales, payments, returns, pertes, chargements, movements | **Append-only once sent** (D4). A new document is an insert under its own uuid: there is nothing to conflict with. |
| Voiding (D4) | `voided_at`, `voided_by`, `void_reason` on `ventes`, `client_payments`, `retour_client`. The document and its lines stay, marked; its stock movements are removed as a delete removes them today; balances and reports leave voided documents out. A void wins over a concurrent edit. Reversing movements were considered and left out: every total over movements would have to learn to pair them. |
| Edit of a sent document (owner, manager) | The whole document replaces the server's, **only if the version it was edited from is still the server's**. Otherwise the phone pulls, and the form says the document changed elsewhere, as a draft's fingerprint does today. |
| Master data (clients, products, lists) | The last write to reach the server wins, row by row, within the fields the role may write. |
| A reference to something deleted elsewhere | Holds: master data is only marked deleted. |
| Camion stock | Cannot conflict: one camion, one rep, one phone (D3). |
| Dépôt stock sold twice offline | The server accepts both sales and flags the product to the manager. **The server never refuses a sale that physically happened**; strict stock stays a rule of each phone. |
| Inventory | One session open at a time in the business, taken on the server when it starts (needs the network to start, not to count). |

### 6.6 Derived values by role (A3)

| | Owner, manager | Rep |
|---|---|---|
| History held | all of it | their camion's movements and chargements; full documents of their own; headers for their clients |
| `camion_stock` | sum of all camions, with a split by camion | their camion, from the ledger, exact offline |
| Dépôt stock | from the ledger, as today | a figure from the server (`depot_levels`, a local table filled by the pull), shown as information |
| `DepotStockGuard` | as today | the camion check only |
| Client balance, `reste` | as today | as today, from the headers (D2) |

How `products.stock` is held on a rep's phone (the ledger sums assume the full history) is settled in S6, with tests
on the trigger: it is the one piece of the ledger that changes.

A supervisor's phone holds what a manager's does for the team's camions and clients, without costs; it reads dépôt
stock from the server like a rep's.

### 6.7 When

After a save (debounced), when the app comes to the front, on a WorkManager periodic job with a network constraint,
and from « Synchroniser » in the status screen. No foreground service (Play Store plan). Realtime is not needed for
this; it can come later for the manager's Dashboard.

### 6.8 First upload, and restore

- **First upload.** The business's existing phone is the seed: everything goes up once, in resumable batches, on
  Wi-Fi. The owner's test data (80 186 sales, 472 783 movements) is the size to plan for. It ends with a
  reconciliation: stock per product and balance per client and supplier, phone against server, must match.
- **Restore.** A `.distrigo` restored on a syncing phone puts it back in time (`restore.last_at` records it). The
  server is then the truth: the phone warns, restores, and pulls everything again. Unsent documents in the backup are
  sent; nothing already on the server is overwritten by an older copy.
- **Backups.** Local and Drive backups stay as they are; for a syncing business the server is one more copy, not a
  replacement.

---

## 7. Server-side logic

| # | What | How |
|---|---|---|
| 7.1 | Members | Edge Functions `member-invite` (join code), `member-join`, `member-update` (role, secteurs, supervisor; bumps `scope_version`), `member-remove` (revokes the member's devices). Owner or manager only; roles by the owner. |
| 7.2 | Writing documents | `private.push_document(kind, doc jsonb)` and `private.void_document(...)`, security definer: check the member's role and business, stamp `created_by` from `auth.uid()` (never from the phone), refuse an edit or delete by a rep, apply D6's switches, compare the version on an edit, replace the lines. One transaction per document. |
| 7.3 | Bookkeeping triggers | `server_seq` and `updated_at` on every sync table; a delete becomes `deleted_at`. |
| 7.4 | Ledgers | Stock per (product, location) and client and supplier balances, kept by triggers from the same formulas the phone uses (`StockLedger.kt` and `recomputeBalance` are already SQL). Feeds `depot_levels`, the manager's alerts, and later a web view. |
| 7.5 | Costs of a rep's sale | When a sale arrives without costs, the server writes `vente_item_costs` from `product_costs`, and marks the cost estimated when the product's cost changed between the sale and its arrival. |
| 7.6 | Numbers | Allocates `rep_code`. At activation, gives the phone the highest counter it has seen for that code, so a replacement phone carries on (what `DocumentCounterMarks` does after a restore). Flags a duplicate `numero`. |
| 7.7 | Commission | A scheduled job (pg_cron) freezes each rep's ended period, in place of "the first time it is read on the phone". `commission_periods` is unique per (rep, period); `target_policies.distributor_id`, foreseen for this, becomes the rep. |
| 7.8 | License | `role` and `rep` claims; the `business` plan; `sync` in `feat`. |
| 7.9 | Photos | A private Storage bucket, path `<business_id>/<sha256>.jpg`, policies by membership. |

---

## 8. What changes in the app

| Area | Change | Phase |
|---|---|---|
| Entities | `created_by`, `rep_id`, void columns, location on movements and chargements, `rep_id` on tournées; `commission_periods` unique per rep. New columns last; version bumped before compiling (CLAUDE.md « Database »). | S1 |
| « Effectué par » | Filled from the signed-in profile; no longer `""`. | S1 |
| Tournées, chargements | One open tournée per rep; a chargement names its camion. On a Solo phone there is one rep and one camion, created by the migration: nothing changes on screen. | S1 |
| Ventes, payments, returns | « Annuler » beside edit and delete; balance, reports and receipts leave voided documents out. Edit and delete stay for documents not yet sent, and always in Solo. | S1 |
| Pertes | `photo_path` moves to the image store. | S1 |
| Housekeeping | Tombstones pruned by age only when the phone does not sync. | S1 |
| Numbers | The prefix is the rep's code when the license gives one; the device's four characters otherwise (Solo). Existing documents keep their numbers. | S3 |
| Roles | `RolePolicy`; navigation and screens by role; members screen for the owner and manager. | S3 |
| Welcome | « J'ai un code vendeur ». | S3 |
| `data/sync/` | Marks, push, pull, apply, photos, the worker, the status screen. | S4–S6 |
| Triggers | `sync.applying`; `Allowance.SYNC_APPLY`; the ledger on a rep's phone. | S5–S6 |
| Backup and restore | Restore on a syncing phone (§6.8). | S7 |

**What does not change:** Room as the database every screen reads; the Int ids; the form graphs; the drafts;
`ProductRepository`'s write paths (the triggers see them); French and Arabic resources for every new text.

---

## 9. Risks

| Risk | Answer |
|---|---|
| A long history on a rep's phone (headers for every client, the camion's whole ledger) | Measured in S5–S6 on the stress data. If needed, the server gives an opening balance at a cut-off date and only what follows. Not built first. |
| A replaced phone, still offline, prints numbers its successor also prints | `numero` is not unique on the server; the duplicate is flagged; the uuid keeps the documents apart. A revoked device's unsent sales are still accepted for a time: they happened. |
| A removed rep keeps data for up to the offline window | The window is per device and can be shortened for reps (`devices.offline_days` exists); the phone locks the data on `not_member`. |
| The first upload is large | Resumable, batched, on Wi-Fi, with the reconciliation at the end. |
| A rep's sale has an estimated cost | Marked `cost_estimated`, as the lines sold before v60 already are; the margin report already knows the mark. |
| RLS mistakes leak a cost | One SQL test per role and table before the app uses it; the security pass in S8 reads the server as a rep. |
| Two phones for a manager and an owner editing the same sale | The version check (§6.5); the second sees « modifiée ailleurs ». |
| Solo regressions from S1 | S1 ships to Solo alone first, behind no switch, with the migration tests and a restore of an old backup. |

---

## 10. Phases

Small, each one usable and checked on its own; stop after each for the owner's check.

| | What | Done when |
|---|---|---|
| **S1** | **Groundwork in the app, no server.** The S1 rows of §8. | Solo works as before on a migrated database and on a restored old backup; migration tests pass; a voided sale leaves stock and balance as if never made. |
| **S2** | **Server schema.** The 39 tables, side tables for costs, locations, triggers, RLS. No app change. | The SQL tests pass for each role and table, including "a rep reads no cost". |
| **S3** | **Members and roles.** Join codes, the role in the license, `RolePolicy`, the business plan, rep codes in numbers. Still no data sync. | A second phone joins by code as a rep and shows a rep's (empty) app; removing the member revokes it. |
| **S4** | **Upload only.** Marks, push, photos, the first upload, the status screen, on the manager's phone. Nothing is pulled. | The server mirrors the phone; the reconciliation matches on the stress data; the phone's data cannot be changed by this phase. |
| **S5** | **Master data down.** Catalogue, clients, secteurs, photos, settings on a rep's phone; `sync.applying`; scope changes. | A rep's phone shows its clients and the catalogue with no cost anywhere in its database. |
| **S6** | **A rep's day.** Chargement to their camion, tournée, sales, payments, returns, pertes up; the manager's phone pulls them; the ledger on a rep's phone; ledger headers (D2). | A day sold offline on two rep phones arrives whole; stock per camion and each client's balance agree on all three phones. |
| **S7** | **Corrections and edge cases.** Void and versioned edit across phones, dépôt oversell alert, inventory lock, restore on a syncing phone, the cost of a rep's sale. | Each case of §6.5 has a test and a walk on two phones. |
| **S8** | **Supervisor, commission per rep, hardening.** The supervisor's scope, the commission job, lock on removal, the security pass, sync in Diagnostic. | The server read as each role gives only §5's table. |

The rep version's screens and features are designed next, with the owner, and land from S3 on.

---

## 11. Working rules for the implementation (from the project)

- Bump `DATABASE_VERSION` before compiling an entity change; new columns last; drop triggers before rebuilding a table.
- Every stock write goes through the ledger and the guard; sync's apply is the one path that bypasses the guard, on
  purpose (§6.5).
- No user-facing text in code; French and Arabic together; Administration stays French.
- No foreground service, no permission that needs a Play declaration.
- Server changes are migrations in `supabase/migrations`, each with its SQL test; the app's role is given nothing it
  does not need.
- Debug builds while building, one benchmark at the end; two phones (or a phone and an emulator) for every sync walk.

---

## 12. Pilot

Status: **decided 2026-12-09** (owner: the 7 recommendations of 2026-12-08 approved). Built on `business/s1`; every
schema change is made on `main` first (`docs/branching.md` §3). No code written yet.

The first Business customer is a distributor whose reps do cash van sales. Everything runs on phones: one app with
roles, the manager on their phone, the reps joining with a code. The pilot is the smallest part of S1–S8 that covers
these needs, plus two new pieces (§12.5, §12.6). Where this section differs from §2–§10, it holds for the pilot; the
rest of the plan is unchanged and comes later.

### 12.1 What the customer needs

1. Each rep sells from their camion offline (the app already does).
2. On their phone, the manager sees each rep's sales, payments and camion stock, and where each bon was made.
3. A rep sees only what the manager allows: no purchase prices, margins, purchases, suppliers or settings.
4. The manager manages products, prices and clients, and they reach the reps' phones.
5. For each tournée, the manager sees when it started and closed, the first and last bon, clients visited against
   planned, the totals and each bon on a map, with times a rep cannot fake.

### 12.2 Rules

1. **One writer per record.** Two phones never edit the same record. A rep writes their own bons, encaissements,
   client returns and tournées, and only adds clients; the manager writes the catalogue, prices, clients and
   chargements. Merges and edits across phones (most of S7) are not needed.
2. **The manager's phone is the central device.** It keeps the complete books, as Solo does today. The server relays:
   the reps' documents up to it, the catalogue and the chargements down to the reps.
3. **Costs and purchase prices never leave the manager's phone**, not even to the server: no cost side tables (§4.3)
   in the pilot. A rep's line gets its cost on the manager's phone when it arrives, from the manager's product cost,
   marked estimated (`cost_estimated`).
4. **Times come from a trusted clock** (`TrustedClock`), never from the phone's editable time alone (§12.5).
5. **GPS is saved with every bon** a rep records (§12.6).
6. **A tournée's start and end times are recorded**, with trusted times.
7. **Each rep sees only what their role allows.** `RolePolicy` shapes the screens; what a role must not see is never
   sent to its phone (§5, rule 1).

### 12.3 Decisions (owner, 2026-12-09)

| | Question | Decision |
|---|---|---|
| **PD1** | Who records chargements and unloading | The manager's phone; they are sent down to the rep. A rep who declared their own load could under-declare it. |
| **PD2** | A client's debt on a rep's phone | The server's figure: the sum of all the client's documents, the manager's own ventes, encaissements and returns included, plus the rep's bons not yet sent. Replaces D2's headers for the pilot. |
| **PD3** | Which clients a rep sees | Every client of the business. Limiting reps to their secteurs (§3.1) waits. |
| **PD4** | What a rep may do (D6) | Confirmed: create clients **yes**, sell on credit **yes**, change a line's price **no**, give a remise **no**. |
| **PD5** | Corrections | Until a document is sent, its author edits or deletes it as today; once sent, it is locked. A bon is then corrected by a client return plus a new bon. Voiding (D4) waits. |
| **PD6** | A bon without a GPS fix | Saved and flagged, never refused. |
| **PD7** | Tournées | The rep starts one by picking secteurs. The planned clients are fixed at the start; the rep can add clients, not remove them. Tournées planned by the manager wait. |

### 12.4 What moves where

| From → to | What |
|---|---|
| Rep → server | their bons, encaissements, client returns, tournées (with their clients and visits), the clients they create |
| Server → rep | the catalogue without costs, clients, secteurs, the settings a rep needs, the chargements made for their camion, each client's debt (PD2) |
| Manager → server | the catalogue, prices, clients, secteurs, chargements, and the manager's own ventes, encaissements and returns (PD2 needs them) |
| Server → manager | everything the reps send |

The camion is the rep (D3): one camion per rep, and only that rep's phone sells from it. On a rep's phone the dépôt is
hidden and `DepotStockGuard` checks the camion only.

### 12.5 Trusted times

Each stamp (a tournée's start and close, a bon, an encaissement, a client visit) saves three things: the phone's time,
the `TrustedClock` floor (a time the phone has provably reached), and the phone's uptime counter (`elapsedRealtime`)
with its boot count. On upload the phone also sends its counter at that moment, and the server turns each stamp into
its own time:

| Case | What the manager sees |
|---|---|
| No reboot since the stamp | The exact time: the server's time at upload minus the uptime passed since the stamp. Changing the phone's date changes nothing. |
| A reboot in between | The earliest time the phone can prove (the floor), marked « ≈ ». |
| The phone's date off by more than 5 minutes, or set by hand | A badge on the stamp. |

### 12.6 GPS on bons

Location starts when the bon's client is picked. The bon saves the best fix it has: position, accuracy, age and a
fake-location flag. A missing fix never blocks a sale; the bon is flagged (PD6). On the manager's map each pin is
compared with the client's saved position. Only rep phones record a position; a Solo phone never asks for one. The app
already declares the location permission and has `play-services-location` and `TourneeMap`.

### 12.7 Phases

Each phase stops for the owner's check, as in §10.

| | What | From the plan | Days |
|---|---|---|---|
| **P1** | App groundwork, no server: who made each document and each tournée, one open tournée per rep, « Effectué par » from the signed-in profile, documents locked once sent or made on another phone, unsent deletes kept. **New:** the GPS and trusted-time columns, recorded on rep phones only | Part of S1 | 4–5 |
| **P2** | Server: about 22 tables (catalogue without costs, clients, secteurs, part of the settings, sales documents, tournées, chargements, camions); access rules for owner, manager and rep with SQL tests; upload functions for 5 document types; the client-debt function; the time check | Part of S2 | 5–6 |
| **P3** | Members: join code, the role in the license, « Vendeurs » screen, `RolePolicy` (a rep sees Tournée, Clients, Encaissements, Retours, Stock camion, the printer and the language), the location notice when joining. **A rep joins only with the location permission granted** (owner, 2026-12-11): without it, joining stops and says why | S3 without supervisors or rep codes | 5–6 |
| **P4** | Upload: sync marks, the background job, photos, the manager's first upload, the reps' documents, the sync status screen | Part of S4 | 5–6 |
| **P5** | Download: applying what comes down; a rep gets the catalogue, clients, their chargements and client debts; the manager gets the reps' documents and fills each line's cost (rule 3) | S5, and the manager's half of S6 | 6–7 |
| **P6** | The manager's screens: Vendeurs overview, a rep filter on lists, camion stock per rep, the tournée detail (start and close, first and last bon, planned against visited, totals, a pin per bon); the chargement form picks the camion. **A clear count of a rep's bons without GPS, and why** (`gps_issue`: no permission, location off, no fix; owner, 2026-12-11). **A forced close of a rep's tournée by the manager, with a reason, kept as its own record** beside the rep's (only the rep closes, reopens or changes the clients of their tournée, rule 1; owner, 2026-12-11) | New | 4–5 |
| **P7** | Locking a removed rep's phone, restore blocked on a Business phone, sync in Diagnostic, a light security check reading the server as a rep, a 3-phone walk in French and Arabic, a privacy-policy line, the customer's build | Parts of S8 | 3–4 |

About 33–39 working days (7–8 weeks), the owner's checks not counted. A rep phone can join after P3 (empty); a day
sold on two rep phones reaches the manager's after P5; the customer starts after P6.

### 12.8 What waits

- **S1:** voiding (PD5), perte photos in the image store, commission per rep.
- **S2:** purchases, suppliers, price history, inventaire, pertes, charges and commission on the server; the cost side
  tables (rule 3).
- **S3:** supervisors; rep codes in bon numbers (numbers already carry each phone's four characters, and the manager
  sees the rep's name beside them). No Business product on Play yet: the plan is granted by a code from Administration.
- **S4:** uploading the full history (purchases, dépôt movements, the stress data).
- **S5:** limiting reps to their secteurs (PD3).
- **S6:** D2's headers (PD2), dépôt stock on a rep's phone, the rework of stock counting on a rep's phone.
- **S7:** void and edits across phones, the dépôt oversell alert, the inventory lock, restore on a syncing phone
  (blocked in the pilot), costs filled on the server.
- **S8:** the supervisor's scope, the commission job, live updates.
- Pertes recorded by reps: the manager records them at unloading. Desktop and the KMP plan are not needed.

### 12.9 Solo stays unchanged

- Everything new depends on the role in the license. A Solo license has no role: no sync job, no join, no location
  prompt, every menu as today.
- Solo receives only the pilot's schema: nullable columns added last, landed on `main` (`docs/branching.md` §3).
  « One open tournée per rep » is today's rule when there is no rep.
- The server only gains tables and functions; Solo phones never call them.
- Checked with the migration tests, a restore of an old backup and a Solo walk on the benchmark build.
