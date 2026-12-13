#!/usr/bin/env bash
# The branch check of docs/branching.md §7, steps 1–2. Run it on business/s1 before every pilot build (again after
# the build, with --after-build) and before pushing.
#
#   tools/branch_guard.sh                 the latest Solo release is merged, and this branch changed nothing main owns,
#                                         neither in its commits nor in the working tree (a schema draft, §3.2, may
#                                         not go into a pilot build)
#   tools/branch_guard.sh --commits       the same, commits only: for a push while a draft is open in the working tree
#   tools/branch_guard.sh --after-build   also checks that the build left app/schemas as committed, which proves the
#                                         code compiles to main's schema
#
# Every mode also checks that this worktree is not linked to the live Supabase project (docs/p2_plan.md §2).
#
# Exit 0 when every check passes, 1 when one fails; each failure says what to do.
set -u
cd "$(git rev-parse --show-toplevel)" || exit 1

mode=all
case "${1:-}" in
    "") ;;
    --commits) mode=commits ;;
    --after-build) mode=after-build ;;
    *) echo "usage: tools/branch_guard.sh [--commits | --after-build]"; exit 2 ;;
esac

failed=0
fail() { printf 'FAIL  %s\n' "$1"; [ -n "${2:-}" ] && printf '%s\n' "$2" | sed 's/^/        /'; failed=1; }
pass() { printf 'ok    %s\n' "$1"; }

branch=$(git rev-parse --abbrev-ref HEAD)
[ "$branch" = "business/s1" ] || echo "note: on '$branch', not business/s1"

git fetch -q origin main 2>/dev/null || fail "could not fetch origin/main: the checks below use the last fetched copy"

DB=app/src/main/java/com/distrigo/app/data/local/database
BACKUP=app/src/main/java/com/distrigo/app/data/backup

# 1. The latest Solo release is merged.
latest=$(git tag -l 'solo-v*' --sort=-v:refname | head -1)
if [ -z "$latest" ]; then
    fail "no solo-v* tag found" "fetch the tags: git fetch --tags origin"
elif git merge-base --is-ancestor "$latest" HEAD; then
    pass "$latest is merged"
else
    fail "$latest is not merged into $branch" "merge it: git merge --no-ff origin/main (docs/branching.md §5)"
fi

# 2. Nothing main owns (docs/branching.md §2) changed on this branch since it last met main.
base=$(git merge-base HEAD origin/main)

# The Edge Functions main has are main's; a function only this branch has is free.
functions=$(git ls-tree -d --name-only "$base" supabase/functions/ | grep -v '^supabase/functions/tests$')
owned=(
    app/schemas
    "$DB/Migrations.kt"
    app/src/main/java/com/distrigo/app/data/local/entity
    supabase/migrations
    "$BACKUP/BackupFormat.kt"
    "$BACKUP/BackupManifest.kt"
    "$BACKUP/cloud/EncryptedBackupFile.kt"
    "$BACKUP/cloud/BackupKeyRing.kt"
    "$BACKUP/cloud/GoogleDriveProvider.kt"
    $functions
)

changed=$(git diff --name-only "$base" HEAD -- "${owned[@]}")
if [ -z "$changed" ]; then
    pass "no owned file changed in this branch's commits"
else
    fail "owned files changed in this branch's commits (since main at ${base:0:7}):" \
        "$changed
make these changes on main and merge them in (docs/branching.md §3.2)"
fi

# Pieces of shared files: the @Database annotation (version and entity list) and Solo's two version lines.
database_block() { git show "$1:$DB/AppDatabase.kt" | sed -n '/^@Database(/,/^)/p'; }
version_lines() { git show "$1:app/build.gradle.kts" | grep -E '^[[:space:]]+version(Code|Name) = '; }
if [ "$(database_block "$base")" = "$(database_block HEAD)" ]; then
    pass "the @Database annotation (entity list) as on main"
else
    fail "the @Database annotation in AppDatabase.kt differs from main's" "entities are added on main (docs/branching.md §3.2)"
fi
db_version() { git show "$1:$DB/AppDatabase.kt" | grep -E '^const val DATABASE_VERSION = '; }
if [ "$(db_version "$base")" = "$(db_version HEAD)" ]; then
    pass "$(db_version HEAD | sed 's/const val //') as on main"
else
    fail "DATABASE_VERSION differs from main's" "$(db_version "$base") on main, $(db_version HEAD) here"
fi
if [ "$(version_lines "$base")" = "$(version_lines HEAD)" ]; then
    pass "defaultConfig's versionCode / versionName lines as on main"
else
    fail "defaultConfig's versionCode / versionName lines differ from main's" \
        "leave them to main; the pilot's numbers come from pilot.properties (docs/branching.md §6)"
fi

# The working tree: no draft may go into a pilot build.
if [ "$mode" != commits ]; then
    dirty=$( { git diff --name-only HEAD -- "${owned[@]}"; \
               git ls-files --others --exclude-standard -- "${owned[@]}"; } | sort -u)
    # AppDatabase.kt also holds the DAOs, which this branch may add: only its version and @Database count.
    working_database() { sed -n '/^@Database(/,/^)/p; /^const val DATABASE_VERSION = /p' "$DB/AppDatabase.kt"; }
    committed_database() { git show "HEAD:$DB/AppDatabase.kt" | sed -n '/^@Database(/,/^)/p; /^const val DATABASE_VERSION = /p'; }
    [ "$(working_database)" = "$(committed_database)" ] || dirty=$(printf '%s\n%s' "$dirty" "$DB/AppDatabase.kt (DATABASE_VERSION or @Database)" | sed '/^$/d')
    if [ -z "$dirty" ]; then
        if [ "$mode" = after-build ]; then
            pass "the build left app/schemas as committed: the code compiles to main's schema"
        else
            pass "no uncommitted change to an owned file"
        fi
    else
        fail "uncommitted changes to owned files (a schema draft cannot go into a pilot build):" \
            "$dirty
move the draft to main (docs/branching.md §3.2) or put it aside: git stash push -- <files>"
    fi
fi

# 3. This worktree is not linked to the live Supabase project: its `supabase db push` or `functions deploy` would
#    write to live (docs/p2_plan.md §2). Staging is reached through tools/staging.sh, which never links.
#    GUARD_SUPABASE_DIR stands in for supabase/ in the guard's own test (supabase/tests/pilot/tools_test.sh).
. tools/supabase_target.sh
live=$(live_project_ref .)
linked=$(linked_project_ref "${GUARD_SUPABASE_DIR:-supabase}")
if [ -z "$live" ]; then
    fail "cannot read the live project from AuthSession.kt" "the link check below needs it: see tools/supabase_target.sh"
elif [ "$linked" = "$live" ]; then
    fail "this worktree is linked to the live Supabase project ($live)" \
        "unlink it: delete supabase/.temp/project-ref, linked-project.json and pooler-url (not \`supabase unlink\`,
which may also forget the saved database password main's worktree uses); staging goes through tools/staging.sh"
elif [ -n "$linked" ]; then
    pass "not linked to the live Supabase project (linked to $linked)"
else
    pass "not linked to any Supabase project"
fi

echo
if [ "$failed" = 0 ]; then echo "branch check passed"; else echo "branch check FAILED"; fi
exit "$failed"
