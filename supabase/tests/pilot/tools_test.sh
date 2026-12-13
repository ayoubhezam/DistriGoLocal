#!/usr/bin/env bash
# The scripts that keep live out of reach (docs/p2_plan.md §2): tools/staging.sh refuses the live project, and
# tools/branch_guard.sh fails on a worktree linked to it. Run by run.sh; prints "ok: …" per check, stops at the first
# failure. Connects to nothing: every staging.sh call here is `target`, and every env file is made up.
set -uo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
. "$root/tools/supabase_target.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

failed() { echo "FAILED: $1"; [ -n "${2:-}" ] && echo "$2" | sed 's/^/    /'; exit 1; }

live="$(live_project_ref "$root")"
[[ "$live" =~ ^[a-z]{20}$ ]] || failed "the live project could not be read from AuthSession.kt"
echo "ok: the live project is read from the app's own sign-in address (AuthSession.kt)"

# ── staging.sh ──
secret='s3cret-Pass_word'
staging() { STAGING_ENV="$work/env" "$root/tools/staging.sh" target 2>&1; }
env_file() { printf '%s\n' "$@" > "$work/env"; }

env_file "STAGING_PROJECT_REF=$live" "STAGING_DB_HOST=aws-0-eu-west-1.pooler.supabase.com" "STAGING_DB_PASSWORD=$secret"
out="$(staging)" && failed "staging.sh ran against the live project" "$out"
[[ "$out" == *"is the LIVE project"* ]] || failed "staging.sh refused the live project without saying why" "$out"
# The commands that write to a project, deploy to it or use its keys stop at the same check, before anything runs
for command in push deploy smoke; do
    out="$(STAGING_ENV="$work/env" "$root/tools/staging.sh" "$command" 2>&1)" && failed "staging.sh $command ran against the live project" "$out"
    [[ "$out" == *"is the LIVE project"* ]] || failed "staging.sh $command did not refuse the live project first" "$out"
done
echo "ok: staging.sh refuses the live project's ref, for push, deploy and smoke too"

env_file "STAGING_PROJECT_REF=abcdefghijklmnopqrst" "STAGING_DB_HOST=db.$live.supabase.co" "STAGING_DB_PASSWORD=$secret"
out="$(staging)" && failed "staging.sh ran against the live project's database host" "$out"
[[ "$out" == *"names the LIVE project"* ]] || failed "staging.sh refused the live host without saying why" "$out"
env_file "STAGING_PROJECT_REF=abcdefghijklmnopqrst" "STAGING_DB_HOST=db.zyxwvutsrqponmlkjihg.supabase.co" "STAGING_DB_PASSWORD=$secret"
out="$(staging)" && failed "staging.sh ran against another project's database host" "$out"
echo "ok: staging.sh refuses a database host that is live's, or another project's than staging's"

env_file "STAGING_PROJECT_REF=ABC" "STAGING_DB_HOST=aws-0-eu-west-1.pooler.supabase.com" "STAGING_DB_PASSWORD=$secret"
out="$(staging)" && failed "staging.sh took a malformed ref" "$out"
env_file "STAGING_PROJECT_REF=abcdefghijklmnopqrst" "STAGING_DB_HOST=aws-0-eu-west-1.pooler.supabase.com" "STAGING_DB_PASSWORD="
out="$(staging)" && failed "staging.sh ran without a password" "$out"
out="$(STAGING_ENV="$work/none" "$root/tools/staging.sh" target 2>&1)" && failed "staging.sh ran without an env file" "$out"
[[ "$out" == *"§2.1"* ]] || failed "staging.sh did not say how to make the env file" "$out"
echo "ok: staging.sh refuses a malformed ref, an empty password, and a missing env file (pointing to §2.1)"

# As Notepad saves it: a byte-order mark and CRLF line ends
printf '\xEF\xBB\xBFSTAGING_PROJECT_REF=abcdefghijklmnopqrst\r\nSTAGING_DB_HOST=aws-0-eu-west-1.pooler.supabase.com\r\nSTAGING_DB_PASSWORD=%s\r\n' "$secret" > "$work/env"
out="$(staging)" || failed "staging.sh refused a good env file saved by Notepad" "$out"
[[ "$out" == "staging: abcdefghijklmnopqrst at aws-0-eu-west-1.pooler.supabase.com, as postgres.abcdefghijklmnopqrst (not live: $live)" ]] \
    || failed "staging.sh named the wrong target" "$out"
[[ "$out" != *"$secret"* ]] || failed "staging.sh printed the password"
echo "ok: staging.sh reads an env file saved by Notepad (BOM, CRLF), names its target, and never prints the password"

# ── branch_guard.sh ──
guard() { (cd "$root" && GUARD_SUPABASE_DIR="$work/supabase" tools/branch_guard.sh --commits 2>&1); }
mkdir -p "$work/supabase/.temp"

echo "$live" > "$work/supabase/.temp/project-ref"
out="$(guard)" && failed "the guard passed a worktree linked to live" "$out"
[[ "$out" == *"FAIL  this worktree is linked to the live Supabase project ($live)"* ]] || failed "the guard missed the link to live" "$out"
echo "ok: the guard fails a worktree linked to the live project"

echo "abcdefghijklmnopqrst" > "$work/supabase/.temp/project-ref"
out="$(guard)"
[[ "$out" == *"ok    not linked to the live Supabase project (linked to abcdefghijklmnopqrst)"* ]] || failed "the guard misread a link to another project" "$out"
rm "$work/supabase/.temp/project-ref"
out="$(guard)"
[[ "$out" == *"ok    not linked to any Supabase project"* ]] || failed "the guard misread an unlinked worktree" "$out"
echo "ok: the guard passes a worktree linked to another project, or to none"

# The business worktree itself (main's worktree is linked to live on purpose: Solo's deploys go from there)
out="$(cd "$root" && tools/branch_guard.sh --commits 2>&1)"
[[ "$out" == *"ok    not linked to any Supabase project"* ]] || failed "this worktree is linked to a Supabase project" "$out"
echo "ok: this worktree is linked to no Supabase project"
