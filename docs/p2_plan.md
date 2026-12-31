# P2: the server for the Business pilot — plan

Status: **closed 2026-12-31** (P2.7, with the owner's Studio check). Built and tested 2026-12-13. Approved by the owner
2026-12-13, with the answers of §5, Q9 included. P2 of `docs/sync_plan.md` §12.7, on `business/s1`.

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
    - `supabase/.gitignore`: `.staging.env`;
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
- **As built (2026-12-13):**
  - `supabase/pilot/migrations/20261213120000_pilot_base.sql`:
    - `rep` added to `memberships.role` (`agent` kept);
    - `private.server_seq` and `private.stamp_row()`: the server's number and time on every insert and update;
    - `private.keep_deleted_row()`: a delete becomes `deleted_at`, except in a business's own deletion (account
      deletion, Administration, retention), whose cascade really removes its pilot rows. Without that exception,
      deleting an account that has pilot rows would fail: the test proves it;
    - `private.track_table(table)`, run by each P2.2/P2.3 table's migration: it checks the five base columns and
      the key, adds the two triggers and the pull index `(business_id, server_seq)`, turns row-level security on, and
      revokes every privilege from `anon` and `authenticated`;
    - **every pilot table is keyed by `(business_id, id)`**, not `id` alone: the settings row has the same uuid in
      every business (`BUSINESS_SETTINGS_UUID`), and one business can never take a uuid another will send. §3.1's
      idempotency holds per business;
    - `private.member_role(business)` and `private.is_rep_of(business, rep)`, executable by `authenticated` for the
      policies, as `private.has_role` is;
    - the kill switch: `private.sync_control`, `private.sync_gate(business, 'push' | 'pull', build)`,
      `private.set_sync_paused(business or null, paused, reason, direction, retry_after)`,
      `private.set_sync_min_build(business or null, build)`. The default wait is 900 s.
  - `supabase/tests/pilot/run.sh` also runs main's SQL tests on top of the drafts, so a draft that breaks Solo's
    server fails. `tools_test.sh` tests the two scripts; `tools/supabase_target.sh` reads live's ref from the app's
    sign-in address (`AuthSession.kt`), so there is no second copy to keep in step.
  - The business worktree was unlinked by deleting the three link files of `supabase/.temp`, not with
    `supabase unlink`, which may also forget the saved password main's worktree uses.
  - Results: 31 pilot checks and main's 129, in 34 s. `npx supabase db push --dry-run` in the business worktree:
    « Cannot find project ref ».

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
  - **Settings:** `business_settings_shared`, one row per business. It holds only what a rep's phone needs to sell and
    to print a correct bon, checked against the printing code (§5, Q3).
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
- **As built (2026-12-13):**
  - `supabase/pilot/migrations/20261213140000_pilot_catalogue.sql`: the 10 tables, each made through
    `private.track_table`. `authenticated` gets `select` only, and each table has one policy: active members read
    (`private.is_member`, the existing style), the deleted rows included, since a phone learns of a delete by pulling
    it.
  - **Room's column names are kept** (`nom`, `image_uri`, `sort_order`…), so the phone maps a row without renaming.
    An Int reference becomes the parent's uuid, with a key on `(business_id, …_id)`: a row can name only a row of its
    own business. The copied names (`category_name`…) go as the phone holds them.
  - **Not on the server:** `purchase_price`, `supplier_id`, `supplier_name` (costs); `stock`, `camion_stock` and
    `packages` (derived; today's form always saves `packages` as 0).
  - **`business_settings_shared`:** one row per business, with the fields of Q3 and the PD4 switches as four columns
    holding the owner's values (create clients, sell on credit: yes; change a price, give a remise: no).
  - **`stock_locations`** (`docs/sync_plan.md` §4.4): the dépôt and the camions. A camion has a rep, the dépôt has
    none; one dépôt per business and one camion per rep, among the rows not deleted. `rep_id` names no `auth.users`
    row, so a camion and what was sold from it outlive the rep's account. Who creates a rep's camion is settled in
    P2.4, with P3's join.
  - **Checks beside the access rules:** names 200 characters, notes 1 000, prices and quantities in §3.3's ranges; a
    unit is `carton`, `pièce` or `kg`; a photo or a logo is an `img:<sha256>` reference, never its bytes. P4 maps
    what a phone holds outside these (a legacy unit, a photo not yet moved to the image store).
  - **Results:** 44 pilot checks (13 new) and main's 129 pass. Three deliberate breaks were each caught:
    - a policy open to everyone: the owner read the other business's product;
    - a `purchase_price` column: the cost check names it;
    - reps left out of a policy: rep A read 0 of 2 products.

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
- **As built (2026-12-13):**
  - `supabase/pilot/migrations/20261213160000_pilot_documents.sql`: the 13 tables, made as P2.2's (keyed by
    `(business_id, id)`, Room's column names, references by uuid inside the business). Every table has `created_by`;
    every one but two has `rep_id`:
    - `clients` is the whole business's (PD3): every member reads it;
    - `chargement_sessions` is the day's, for every camion: a rep reads a session that holds a chargement of their
      camion (its date and note, nothing of another rep's chargement).
  - **One check per row:** `private.sees_rep_row(business, rep)`, one lookup in `memberships`: an active owner or
    manager reads every row, an active rep only the rows whose `rep_id` is them. A row with no `rep_id` (the manager's
    own vente, a payment taken at the dépôt) is no rep's.
  - **Whose a row is comes from the server, never the phone.** Triggers copy it on every write, whatever was sent:
    - a line takes its document's `rep_id` and `created_by` (vente, return, tournée and chargement lines);
    - a stamp takes its subject's, the subject's table following from its kind. A stamp whose subject the server
      does not hold is refused: it travels with its subject;
    - a chargement takes its camion's rep. `camion_id` is new (P2.2's `stock_locations`); it never names the dépôt.
      A chargement with no camion, from before the pilot, is no rep's.

    So the one-check policy can never show a rep a line of a document they cannot read, whatever P2.4 sends.
  - **Once recorded, never changed:** a document's rep and author, a chargement's camion, a stamp's kind and subject,
    a camion's rep, a client's author. Q9's edits and every delete keep them.
  - **Not on the server:** `purchase_price_snapshot` and `cost_estimated` (costs); `reste` and `balance` (derived,
    P2.6). The stamps hold P1.4's and P1.5's fields; their server time comes with P2.6.
  - **Not enforced on the server**, because it never refuses what happened: one open tournée per rep (P1.3 holds it
    on the phone, P6 shows it), and a client once per tournée (a client removed and added again arrives as a delete
    and an insert, in either order).
  - `supabase/tests/pilot/cost_columns.sql`: the cost-column check, now shared by the P2.2 and P2.3 tests.
  - **Results:** 60 pilot checks (16 new) and main's 129 pass. Four deliberate breaks were each caught:
    - sale lines readable by any member: rep A read 3 lines, not their 1;
    - the line trigger removed: rep A read 0 of their 1 line;
    - sessions readable by any member: rep A read 2, not 1;
    - reps reading every rep's rows: rep A read 3 tournées, not 1.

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
    - **The manager's own ventes, encaissements and client returns stay editable (Q9).** A version from its own
      author, an owner or manager, above the server's replaces the header and the lines in one transaction
      (`accepted`, with a new `server_seq`). The replaced copy goes to a private history table no app reads. A delete
      arrives as `deleted_at`.
    - **Chargements are locked once sent (Q9),** like a rep's documents: a changed copy is a `conflict`. A mistake
      is corrected by a new chargement or a déchargement.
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
  - the manager's own vente, edited, is accepted as a new version, and the old one is in the history; the same for a
    payment and a return; a sent chargement, changed, gives `conflict`;
  - a rep's chargement is refused;
  - a forged `created_by` or `rep_id` is replaced by the true one;
  - an unknown client answers `retry_later`, then `accepted` once the client is sent;
  - a price difference and a remise are flagged and accepted;
  - a document whose lines fail half-way leaves nothing behind.
- **You check:** I paste the `ok:` lines. You read the list of answers and reasons (§3.6), the words a rep could see.
- **As built (2026-12-13):**
  - `supabase/pilot/migrations/20261213180000_pilot_push.sql`: `private.push_document(user, device, kind, doc)`, 13
    kinds. The business is the device's (`public.devices`): an active device of an active member, or `not_member`.
    The Edge Function (P2.5) calls it over its own connection, as the license functions call `private.*` today; no
    signed-in user can run it.
  - **The document** (P4 sends it so): `{"row": {header}, "<lines>": […], "stamps": […]}`, each row with the server's
    column names and types. A delete is the header alone with `deleted_at`. A column the row leaves out keeps the
    server's value. Line keys: `items` (vente, return, chargement), `clients` and `secteurs` (tournée), `barcodes`
    and `images` (product); a chargement also carries its `session`.
  - **The server's word:** `business_id`, `created_by`, `rep_id`, `camion_id`, `server_seq` and `updated_at` are
    replaced, whatever was sent; a line always goes under the document it came with; a stamp only names its own
    document (a visit, one of its tournée's clients). A line uuid that is another document's is refused, and nothing
    is written.
  - **A second copy, by class:**

    | Class | Kinds | Same copy | Changed copy |
    |---|---|---|---|
    | Rep's document | a rep's vente, encaissement, return | `duplicate` | `conflict` (`locked`), delete too |
    | Manager's own document (Q9) | the manager's vente, encaissement, return | `duplicate` | its author, version above the server's: replaced, old copy in `private.document_history`; otherwise `stale_version` or `not_author` |
    | Tournée | any | `duplicate` | its rep (author), version above: replaced, new stamps added |
    | Chargement (Q9) | manager only | `duplicate` | `conflict` (`locked`), delete too |
    | Master data | catalogue, places, settings, clients | `duplicate` | the last write wins, unless its version is below the server's (`stale_version`: an old backup) |

    Room already raises a document's `version` when one of its lines changes (`ChangeTracking.kt`), so a visit makes
    a tournée a new version.
  - **A rep and clients:** a rep sends a new client, or changes only its phone, address, GPS, photo and note; any
    other field they send is ignored. A rep never deletes a client.
  - **Flags** in `public.document_flags` (owner and managers read it, reps do not): `price_differs` (with the price
    the phone had beside the product's), `remise`, `duplicate_numero`, `client_not_allowed`. The answer lists them.
  - **Conflicts** in `public.sync_conflicts` (owner and managers read it): the copy the server did not take, beside
    the one it kept (Q6), once per distinct copy.
  - **The settings' PD4 switches** are not the phone's to set: an upload leaves them as they are.
  - **Speed** on this PC: a 5-line bon in about 4 ms, 300 lines in 170 ms: the manager's 80 000 sales in about
    5 minutes of server time.
  - **Results:** 84 pilot checks (24 new) and main's 129 pass. Four deliberate breaks were each caught: a rep's sent
    bon no longer locked; the server trusting the phone's `rep_id`; an unknown reference refused instead of retried;
    the price flag never raised.
  - **Fixed on the way:**
    - `run.sh` and `tools/staging.sh` now run psql in UTF-8. On Windows, psql writing to a console (or to `NUL`)
      reads files in the console's code page: « pièce » in a migration reached the database as « piÃ¨ce ». In P2.7
      that would have put the wrong unit check on staging.
    - P2.3's policy on `chargement_sessions` had a name over PostgreSQL's 63 characters; it is shorter now.
- **Who creates a rep's camion: decided 2026-12-13 (owner: approved).** **The server**, never a phone:
  - **When:** in P3's join, as soon as a rep joins, in the same transaction as their membership; and, until P3
    exists, on the first chargement for that rep (`private.camion_of`).
  - **Why:**
    - the manager's phone has no camion to name: Room has no `stock_locations` table, only the chargement's `rep_id`
      (v73). The server maps that rep to their camion, so **no Room change** and no new screen;
    - a camion is the rep (D3): one per rep, created once, for good. On a phone two managers, or a manager offline,
      could each create one, and the server would have to merge them;
    - a rep's phone needs no camion id to sell: its sales name the rep.
  - **What it gives:** named « Camion <the rep's name> »; it stays the rep's after they leave, so the manager can
    unload it; a chargement made before the pilot has no camion and is no rep's.
  - **The other way** (the manager's phone creates it) would need a Room table and a schema version on main, for no
    gain in the pilot.

#### The answers and reasons a phone can get (§3.6, §3.7)

The app shows each in French and Arabic (P4). The French below is a draft for you to read; the Arabic follows the
glossary in P4.

| Answer | Reason | What it means | Draft French for the status screen |
|---|---|---|---|
| `accepted` | | On the server | « Envoyé » |
| `duplicate` | | Already on the server, the same | « Envoyé » |
| `retry_later` | `unknown_reference` | Names a client, product or tournée not sent yet; retried after | « En attente : un client ou un produit n'est pas encore envoyé » |
| `conflict` | `locked` | A sent document was changed or deleted | « Déjà envoyé : il ne se modifie plus. Corrigez par un retour et un nouveau bon » (a chargement: « …par un nouveau chargement ou un déchargement ») |
| `conflict` | `not_author` | Someone else's document | « Ce document a été créé par un autre utilisateur » |
| `conflict` | `stale_version` | The server holds a newer copy | « Une version plus récente est déjà sur le serveur » |
| `conflict` | `stamp_changed` | A stamp's recorded time was changed | « L'heure enregistrée d'un document envoyé ne peut pas changer » |
| `refused` | `not_member` | This phone or account is no longer the business's | « Ce téléphone n'est plus relié à l'entreprise » |
| `refused` | `not_allowed` | The role may not send it | « Votre rôle ne permet pas d'envoyer ce document » |
| `refused` | `unknown_kind` | An app newer or older than the server | « Mettez l'application à jour » |
| `refused` | `invalid_document` | Malformed (no uuid, a foreign line or stamp) | « Document incomplet : il reste sur ce téléphone » |
| `refused` | `too_many_lines` | Over 300 lines | « Plus de 300 lignes : document trop long pour l'envoi » |
| `refused` | `unknown_rep` | A chargement for someone who is not a rep | « Le vendeur de ce chargement n'est pas dans l'entreprise » |
| `refused` | `invalid_value` | A value the tables refuse (too long, out of range, not a date) | « Une valeur est refusée (texte trop long, montant ou date invalide) » |

A `conflict` or `refused` document stays on the phone and is shown, never dropped (§3.2).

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
- **As built (2026-12-13):**
  - **Files:**
    - `supabase/functions/sync-push/`: `index.ts` (the Deno shell: the database, and asking Supabase Auth who
      calls), `push.ts` (the work, which the Node tests run as Supabase does), `limits.ts` (the size), `protocol.ts`
      (what a phone sends and gets back: the reference P4 follows);
    - `supabase/pilot/migrations/20261213200000_pilot_limits.sql`: `private.sync_limits`, `private.sync_calls`,
      `private.sync_admit`, `private.sync_call_done`;
    - tests: `supabase/tests/pilot/limits_test.sql` and `supabase/functions/tests/sync_push.test.ts`;
    - `supabase/config.toml`: `[functions.sync-push] verify_jwt = false`, as the other functions (they ask Supabase
      Auth themselves). It is not deployed anywhere yet: staging in P2.7.
  - **The call:** `{"device_id", "build", "documents": [{"kind", "doc"}, …]}`; `device_id` is the id the phone already
    keeps from `license-activate` (`LicenseClient.kt`). The order of the checks:
    1. the account (`401`);
    2. **the size, before the device:** the device is named in the body, so the body is read first, up to 512 KB and
       no further (`413`), then at most 50 documents (`413`). Nothing reaches the database before both pass;
    3. `private.sync_admit`, one call to the database: the device and its member (`403 not_member`), the switch
       (`503 paused`, `426 update_required`), the rates (`429`). An admitted call is counted;
    4. each document goes to `private.push_document` in its own transaction. A document the server fails on (a lost
       connection) answers `retry_later` / `server_error` and the others go on;
    5. the log: the answers counted and the duration.
  - **HTTP statuses:** `200` with one answer per document, in the order sent; `400` malformed (the field named);
    `401`; `403 not_member`; `413 too_large` (`body` or `documents`, and the maximum); `426 update_required`;
    `429 rate_limited` (`device`, `device_day` or `business`); `503 paused`. `429` and `503` carry `Retry-After`, the
    exact wait. `protocol.ts` has the list.
  - **The rates are a table, not code:** `private.sync_limits`, one row, changed from Studio
    (`update private.sync_limits set device_calls_per_minute = 40, updated_at = now();`), holding from the next call.
    The sizes stay in code: they are the app's contract (P4 splits its uploads by them).
  - **The owner's and the managers' phones** get their own ceiling (§3.4), by role and always, not only for the first
    upload: it caps a runaway phone, and a manager's normal day stays far below it.
  - **Counted exactly:** sliding windows (the last minute, the last day), one call of a business at a time, so two
    calls at once never both take the last place. `Retry-After` is when enough counted calls have left their
    window. A refused call is not counted: a phone waiting out a `429` is not kept waiting longer by its own tries.
  - **The log** (`private.sync_calls`): one row per admitted call (phone, time, documents counted, answers counted,
    duration), kept 30 days; never a document, and the error log never quotes one either.
  - **Speed** on this PC: a call of 50 bons of 5 lines (57 KB) in about 265 ms. At 60 calls a minute, the manager's
    80 000 sales take about 27 minutes of calls.
  - **Results:** 100 pilot checks (16 new: 8 SQL, 8 Node) and, on top of the drafts, main's 129 SQL checks and 62
    function tests. Eight deliberate breaks were each caught: the body read past the cap; a 51st document let in;
    a failed document stopping the call; `Retry-After` missing; the minute counted one call short; the per-business
    lock removed; the day's limit ignoring the call's own documents; the managers' ceiling ignored.
  - **Two runners, both green:** `supabase/tests/pilot/run.sh` now also runs the Edge Functions' Node tests on the
    drafts: main's, then sync-push's, and fails if one of sync-push's is skipped. main's `run.sh` on this branch
    skips sync-push's three database tests (no pilot tables there) and runs the five others.
  - **Found on the way, in main:** `play.test.ts`'s Pub/Sub token test fails one run in four (107 of 400 tries): its
    forged signature changes the last base64url character, and when that character is « A », the « B » that
    replaces it is padding and decodes to the same bytes. Fixed on `main` (a6ea4e8: a character in the middle
    changes; 0 failures in 40 runs), merged, and the pilot runner runs it again.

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
- **As built (2026-12-13):**
  - `supabase/pilot/migrations/20261213220000_pilot_debts_times.sql`; tests `supabase/tests/pilot/debts_test.sql` and
    `times_test.sql`, and one more Node test of `sync-push`.
  - **Client debt:**
    - `public.client_debts(business, since_seq, limit)`. **The business is named**: one account may belong to more
      than one (memberships are keyed by business and user). Any active member gets every client's figure (PD3) and
      nothing else; another business's member is refused (42501). Pages of up to 5 000, oldest first.
    - **A stored figure, not a sum at each call:** `private.client_balances`, recomputed with the phone's formula by
      triggers on ventes, payments and returns (a deleted one no longer counts), and created at 0 with each client.
      A sale moved to another client changes both figures. A phone asking with the last number it got receives
      only the debts that changed; an edit that leaves the debt as it was sends nothing.
    - **Two uploads at once:** one business's debts are written one transaction at a time. Without that, a phone
      asking between two uploads that commit in the other order than their numbers would get the larger number and
      never see the smaller; and two payments of one client at once could count only one. The test holds the first
      upload open in a second session (`dblink`) and checks both.
  - **Trusted times:**
    - The call to `sync-push` now carries the phone's clock: `"clock": {"elapsed_ms", "boot_count"}`, read as it
      sends. `sync-push` adds the time the call arrived; `private.push_document` passes both to
      `private.stamp_time` for each new stamp.
    - `trust_stamps` gets `server_at`, `time_quality` (`exact`, `floor`, `invalid`, `unknown`) and `time_badge`. The
      server writes them; a value a phone sends for them is replaced. A stamp sent again keeps its first time.
    - Beyond the plan's cases: a boot count gone back, or an exact time more than 5 minutes before the floor the
      phone proved, is `invalid` too; with no exact time and no floor, `unknown`.
  - **Results:** 118 pilot checks (18 new) and, on top of the drafts, main's 129 SQL checks and 63 function tests.
    Eight deliberate breaks were each caught: the lock removed (the phone missed a debt), the lock taken after the
    sum (one of two payments lost), a moved sale's old client not recomputed, a deleted return still counted, the
    member check removed, an exact time trusted before the floor, a date set by hand without its badge, stamps
    written without the server's time. A 50-bon call still takes about 250 ms.

  **What the manager sees** (the stamp at 10:00, the upload at 12:00, the floor at 09:59):

  | The phone | Time | Badge |
  |---|---|---|
  | No reboot since the stamp | 10:00, exact | No |
  | Rebooted since the stamp | ≈ 09:59, the earliest time it can prove | No |
  | Its date set 3 hours ahead by hand | 10:00, exact | Yes |
  | Its date automatic, but 3 hours off | 10:00, exact | Yes |
  | Its date 4 minutes off | 10:00, exact | No |
  | No boot count (some phones) | ≈ 09:59 | No |
  | Rebooted, and its date before the floor by more than 5 minutes | ≈ 09:59 | Yes |
  | Its counters cannot be true (uptime or boot count gone back, or a time before the floor) | ≈ 09:59 | Yes |
  | Rebooted, and no floor (its anchor was lost) | No server time: P6 shows the phone's own, marked | Yes |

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
- **As built (2026-12-13):**
  - **`tools/staging.sh`** gains three commands. Each one first refuses live's ref, as `target` does
    (`tools_test.sh` checks all three).
    - **`push`:** main's 14 migrations, then the 6 drafts, each in its own transaction. Each file is recorded in
      `supabase_migrations.schema_migrations` with its SHA-256. A second push applies nothing, and a file changed
      after staging applied it is refused: a correction is a new draft (`supabase/pilot/README.md`). All 20 applied
      cleanly on staging, vault and `pg_cron` included.
    - **`deploy`:** `sync-push` only, by name, to staging's ref (`--use-api`, no Docker), never through a link.
    - **`smoke`:** pipes the project's API keys from the CLI login into the script, unprinted. The database password
      goes by environment, unprinted too.
  - **`supabase/tests/smoke/pilot_staging.mjs`**, 26 checks:
    - Setup:
      - creates the business « Pilote Smoke » and its three accounts. Passwords are random and never kept; the next
        run deletes and recreates them;
      - adds their memberships and phones through the database, as P3's join will;
      - everything a phone does then goes over HTTP.
    - Checked:
      - all 13 kinds accepted (the manager's 14 documents, rep A's 5 stamped ones, rep B's bon);
      - a bon sent twice is a `duplicate`, and a changed copy is a `conflict` (`locked`) that the manager reads;
      - the server made « Camion Karim » for rep A's chargement;
      - `413` for 600 KB and for 51 documents; `401` with no account;
      - the switch: `503 paused` with `Retry-After: 60`; then, resumed, the same document `accepted`, not a
        duplicate, so the paused call wrote nothing;
      - rep A through PostgREST: all 25 pilot tables readable; no cost column in any of them; no row of rep B's
        (their bon, its line and its stamp, which the manager does read); every client; their own bon with its two
        lines;
      - the debts: C1 760, C2 400 and C3 0. Asked again from the last number, nothing has changed. Anonymous callers
        are refused;
      - rep A's bon stamp: `exact` and no badge, at the bon's real moment plus 61–120 ms, the upload's travel. The
        check allows for this PC's clock, measured against the database at 1.1 s ahead;
      - a burst from rep B's phone: 30 calls pass, then `429` with `Retry-After` ≤ 60 s;
      - every admitted call is in `private.sync_calls`, with counts and duration, never content.
    - It leaves « Pilote Smoke » in place, for your Studio check. `smoke --once` sends one upload from its rep A and
      prints the answer, to test the switch.
  - **Found on staging, and fixed:** Supabase's runtime answers only once a request's body has been read to its end.
    A body cancelled at the 512 KB cap got no `413`, only the platform's `503`, after about 160 s, both with a
    declared size and streamed.
    - Now, up to 4 MB: the body is read to its end and dropped, nothing past 512 KB is kept, and the `413` arrives in
      under a second.
    - Past 4 MB, or declared as more: the body is cancelled, and the platform answers `503` after about 160 s. No phone
      sends that (P4 splits its uploads under 512 KB), and a `503` is retried with backoff.
    - The function's Node tests check both cases. A deliberate break, cancelling at the cap again, was caught.
  - **`supabase/pilot/README.md`:** where the drafts run today. When you say so, how they reach main, then live:
    - drafts, tests and `sync-push` move to main, renamed with that day's dates;
    - `db push --dry-run`, then `db push`, from the main worktree;
    - the function is deployed by name;
    - the switch is paused for everyone at once, until P6;
    - a check on live with its own test business, deleted at the end.
  - **Results:**
    - locally: 119 pilot checks (1 new function test), main's 129 SQL checks and 63 function tests;
    - on staging: 26 of 26, in three runs on the same project.
  - **What rep A should see in Studio:**
    - `ventes`: only V-SMOKE-0002 (600), not the manager's V-SMOKE-0001 or rep B's V-SMOKE-0003;
    - `vente_items`: its two lines;
    - `products`: two, with no purchase price or supplier column.
  - **Your check (2026-12-31):**
    - **As rep A in Studio:** the tables matched. `ventes` held only V-SMOKE-0002 (600), `vente_items` its two
      lines, `products` two, with no purchase price or supplier column. As rep A, `private.set_sync_paused` was refused
      (« permission denied »).
    - **The switch:** paused for « Pilote Smoke » from the SQL Editor. Rep A's next upload (`smoke --once`) got
      `503`, `Retry-After: 60` and `{"scope":"business","reason":"maintenance","status":"paused"}`, and wrote nothing.
      Then resumed: push and pull on, no reason left.

**P2 is closed (2026-12-31).** Nothing of it is on live: going live waits for your word (`supabase/pilot/README.md`).
Next in `docs/sync_plan.md` §12.7: P3.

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

### 2.1 Creating staging (owner)

A separate free organization (Q1), so staging costs nothing and its limits never touch live's Pro organization.

1. In the Supabase dashboard, the organization menu (top left) › **New organization**:
   - Name: `DISTRONIQ staging`;
   - Type: Personal;
   - Plan: **Free**.
2. In that organization, **New project**:
   - Name: `distroniq-staging`;
   - Database password: **Generate a password**, and copy it before leaving the page;
   - Region: **West EU (Ireland)**, live's region (`eu-west-1`);
   - Postgres version: the default, as live (17);
   - if the form offers « Enable automatic RLS », tick it: live was created with it (migration
     `20261010233000_revoke_rls_auto_enable.sql`).
3. When the project is ready, three values:
   - **Project ID:** Project Settings › General › Project ID (20 lowercase letters);
   - **Pooler host:** the **Connect** button (top) › Connection string › Method « Session pooler »: the host between
     `@` and `:5432`, for example `aws-0-eu-west-1.pooler.supabase.com`;
   - **Database password:** from step 2 (Project Settings › Database › Reset database password if it was lost).
4. Create `C:/dev/DistriGoBusiness/supabase/.staging.env` in Notepad, with no quotes and no spaces around `=`:

   ```
   STAGING_PROJECT_REF=<Project ID>
   STAGING_DB_HOST=<pooler host>
   STAGING_DB_PASSWORD=<database password>
   ```

5. Say « staging ready »: I run `tools/staging.sh check`, which prints the project ID and the server's version, never
   the password.

Nothing else is pasted. The API keys are read in P2.7 by your Supabase CLI login, which covers every organization of
your account, and piped straight into the smoke script, as `supabase/tests/smoke/live.mjs` does on live today. No
Auth setting changes for P2: P2.7 creates its test users with the service key. A free project pauses after a week
without use; « Restore » in its dashboard wakes it, nothing is lost.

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
| Body | 512 KB (`413` past it). A longer body is read to its end and dropped, up to 4 MB, so the `413` reaches the phone (P2.7) |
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
| The owner's and managers' phones (their first upload, P4) | 60 calls a minute; 200 000 documents a day |

- Over a limit: `429` with `Retry-After`. Nothing is lost, the phone waits.
- Counted in `private.sync_calls`, as the activation codes' `code_attempts` already count attempts.
- The numbers are a start, to tune after the pilot's first week (Q4). They are a row of `private.sync_limits`,
  changed from Studio without a deploy (P2.5).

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
- **The pull cursor and commits out of order (P5).** `server_seq` is taken when a row is written, not when its
  transaction commits. Two uploads of one business can commit in the other order, and a phone pulling between them
  would skip the earlier one for good. P2.6 closes it for client debts (one business's debts written one
  transaction at a time). P5's pull of the other tables must close it too, the same way in `private.stamp_row` or
  otherwise, with the same two-session test.
- **`memberships.role` is a live table** that Solo uses. The change only widens its check: nothing Solo has stored can
  fail it.

## 5. Decisions (owner, 2026-12-13)

| | Question | Decision |
|---|---|---|
| **Q1** | Where staging runs | A separate Supabase project, « distroniq-staging », in a **separate free organization** that you create (§2.1). Not Docker. |
| **Q2** | Where the drafts live | Committed on `business/s1` in `supabase/pilot/migrations/`, until you approve going live. They stay out of main's `supabase/migrations/` until then. |
| **Q3** | Settings on a rep's phone | Yes, plus whatever a rep's phone needs to print a correct bon, checked against the printing code (below). |
| **Q4** | Limits | The numbers of §3.3 and §3.4, to start with; tuned after the pilot's first week. |
| **Q5** | A rep's line price that differs from the product's, or a remise | Flagged and accepted, never refused. |
| **Q6** | The same document sent again with different content | The server keeps its copy (`conflict`) and you are shown both. |
| **Q7** | `agent` | `rep` is added beside it; `agent` stays allowed and unused. |
| **Q8** | Going live | After P2.7, at the start of P4, on your word: the drafts move to main, then `db push` and the function deploy. |
| **Q9** | After upload, may the manager still edit his own documents? | **Yes** for his own ventes, encaissements and client returns: an edit is sent as a new version, a delete as `deleted_at` (P2.4, P4). **No** for chargements: locked once sent, corrected by a new chargement or a déchargement. |

### Q3: what `business_settings_shared` holds

Read from the printing code: `ThermalLayout` (the thermal bon), `ReceiptPdfGenerator` (the PDF), `ReceiptData`,
`BusinessSettingsEntity`, `DocumentNumber.kt`.

- **The header of every bon:**
  - `business_name` (« DISTRONIQ » when blank, as today), `business_phone`;
  - `logo_ref`, the `img:<sha256>` reference. The logo file itself goes up with the photos, to Storage, in P4.
- **How amounts print:** `money_format` (spaces, commas or dots).
- **Selling rules:** `allow_negative_stock` (the strict rule, checked on the camion only on a rep's phone); the PD4
  switches (create clients yes, credit yes, change a price no, remise no), stored with PD4's values. Room has no
  column for them yet: if you want to change them from your phone during the pilot, that is a schema version on main
  first.
- **What a bon also prints, from other tables:** the client's name, type and secteur (P2.3's `clients`, P2.2's
  `secteurs`), the products' names and units (P2.2), the document's own lines, remise, payment and note.
- **Numbering needs no setting.** Each phone numbers its own bons with its four device characters
  (`V-6DED-000124`, `DocumentNumbers.kt`), so a rep's numbers never meet the manager's or another rep's. The server
  only flags a duplicate `numero` (P2.4). A rep code in the number waits (§12.8, S3).
- **Not in the app today, so nothing to send:**
  - **timbre:** not built; it is in the backlog after the remise (`docs/remise_plan.md`);
  - **tax display (TVA):** no bon shows a tax;
  - **a receipt header or footer text:** the footer is fixed (« Merci pour votre confiance ! »), and there is no RC,
    NIF or address setting.

  When one of them is built on main, its setting joins this row in the same change, so a rep's bon prints it too.
- **Left out on purpose:** `cost_method` (costs never leave your phone), `remise_max_pct` (reps give no remise).

### Q9: the manager's own documents after upload (decided 2026-12-13)

- **Ventes, encaissements, client returns: editable.** As in Solo today. Each edit goes up as a new version that
  replaces the server's copy; the replaced copy is kept in a private history table, which explains a debt that moved.
  A delete goes up as `deleted_at`. Only the manager's phone writes these (rule 1), so nothing can conflict, and the
  debt reps see (PD2) stays right.
- **Chargements: locked once sent,** like a rep's documents (PD5). A mistake is corrected by a new chargement or a
  déchargement, so a rep's camion stock never changes under them after they sold from a load.
- **A rep's sent documents: locked** (PD5), unchanged.
- **Unchanged either way:** purchases, pertes, inventaire and charges never leave the manager's phone in the pilot
  (§12.8), so they stay editable as today.
- **Cost:** about half a day in P2.4; in P4 the manager's phone also sends his edits and deletes.
