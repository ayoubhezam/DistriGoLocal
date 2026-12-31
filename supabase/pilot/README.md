# The pilot's server drafts

`migrations/` holds the Business pilot's server schema (docs/p2_plan.md, P2.1 to P2.6), as drafts. They live on
`business/s1` only, out of `supabase/migrations/`, so that a `supabase db push` from `main` for a Solo fix can never
carry them to the live project (docs/p2_plan.md §2, Q2). Nothing here is on live.

## Where they run today

| Where | How | Touches live? |
|---|---|---|
| A throwaway PostgreSQL on this PC | `supabase/tests/pilot/run.sh`: main's migrations, then these drafts, then main's SQL tests, the pilot's SQL tests and the Edge Function's Node tests | No |
| The staging project (« distroniq-staging ») | `tools/staging.sh push`, `deploy`, `secrets`, `smoke` | No: each command stops if its ref is live's |
| Debug builds pointed at staging (P3.1) | `tools/staging.sh app-config` | No: only the debug build type gets staging's address; release builds are on live and refused while `PILOT_SERVER` is set |

`tools/staging.sh push` applies main's migrations, then these drafts, each once, in its own transaction. It records
each file in `supabase_migrations.schema_migrations` with its SHA-256, so it refuses a file that changed after staging
applied it.

**A draft that staging holds is frozen:** a correction is a new draft file, numbered after the last one, as for a
migration on `main` (docs/branching.md §3.3). A draft not yet on staging can still be reshaped.

## How they reach `main`, then live: only on the owner's word

The owner approves going live after P2 (Q8). Until then, none of these steps is taken. Each step is its own commit and
push, so each can be checked before the next.

1. **Move to `main`** (docs/branching.md §4). In the main worktree:
   - Each draft goes into `supabase/migrations/` under the timestamp of the day it lands, after main's newest, in the
     same order. Their content does not change: what staging ran is what live runs.
   - Their SQL tests (`supabase/tests/pilot/*_test.sql`, with `as_user.sql` and `cost_columns.sql`) go into
     `supabase/tests/local/`, run by its `run.sh`.
   - `sync-push` goes too, with its Node tests (`supabase/functions/tests/sync_push.test.ts`) and its
     `[functions.sync-push]` block in `config.toml`. Only Business uses it, but Edge Functions are deployed from
     `main`.
   - One commit, the server's schema only (`schema(server): … (unused by Solo; Business P2)`), then the tests pass
     there: `supabase/tests/local/run.sh` and `npm test` in `supabase/functions/tests`. Push.
   - At once, merge `main` into `business/s1` (docs/branching.md §5). There, delete `supabase/pilot/migrations/` and
     point `supabase/tests/pilot/run.sh` at main's copies. Commit and push.
2. **Live's database** (`supabase db push`, from the main worktree, which is linked to live):
   - `npx supabase@2.120.0 db push --dry-run` lists exactly the moved files, and nothing else;
   - then `npx supabase@2.120.0 db push`.

   What this changes for Solo: new tables, all locked by RLS, and new private functions. Solo reads none of them. The
   trigger on `public.clients` is a server table's trigger, not the app's.
3. **Live's Edge Function:** `npx supabase@2.120.0 functions deploy sync-push --project-ref nwzriieoptyrdttyxdlx
   --use-api`, from the main worktree, as for every function.
4. **The kill switch stays off for everyone** until the pilot's first phone: `private.set_sync_paused(null, true,
   'not_started')` right after step 2, in the same session. Turning it on, business by business, is P6's
   decision, on the owner's word.
5. **A check on live** with its own test business, its accounts and devices, deleted at the end. It is written then:
   `pilot_staging.mjs` refuses live on purpose.

## Staging, for reference

- `tools/staging.sh check`: which project and which PostgreSQL, never the password; and the two Auth switches the
  license flow needs (anonymous sign-ins on, e-mail confirmation off), which the owner sets in staging's dashboard.
- `tools/staging.sh push`: apply what staging lacks. `smoke`: the end-to-end script,
  `supabase/tests/smoke/pilot_staging.mjs`.
- `tools/staging.sh deploy [name…]`: Edge Functions, always by name. With no name, every function staging runs:
  `sync-push` and main's license functions (`license-nonce`, `license-activate`, `license-refresh`, `code-redeem`,
  `device-release`, `account-delete`, `business-profile`), main's code as it is in this worktree. Live's copies are
  deployed from `main` only.
- `tools/staging.sh secrets` (P3.1): staging signs licenses with the **test** key `test-a` of
  `tools/license/test-keys.json`, which debug builds trust and release builds never do, and accepts apps signed with
  this PC's debug certificate (`LICENSE_APP_SIGNING_DIGESTS`). No release key ever goes to staging.
- `tools/staging.sh app-config` (P3.1) writes `PILOT_SERVER=staging`, staging's address and its publishable key into
  `local.properties`, unprinted: debug builds then talk to staging, and say so (« Serveur de test » on the welcome
  screen and in Paramètres' debug card). `app-config off` takes `PILOT_SERVER` out: debug builds are on live again.
  A phone's session and license belong to the server that gave them: clear the app's data after switching.
- The smoke leaves its business « Pilote Smoke » and three accounts (`pilot-smoke-owner@example.com`,
  `pilot-smoke-rep-a@example.com`, `pilot-smoke-rep-b@example.com`) in place, for browsing in Studio. Their
  passwords are random and never kept; the next run deletes and recreates them.
- A free project pauses after a week without use: « Restore » in its dashboard wakes it, nothing is lost.
