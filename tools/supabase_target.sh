# Which Supabase project is live, and which one a folder is linked to. Sourced by tools/branch_guard.sh and
# tools/staging.sh (docs/p2_plan.md §2); defines functions only.

# The live project's ref: the one the app signs in to (AuthSession.kt), so there is no second copy to keep in step.
# Empty when it cannot be read: callers then refuse to go on.
live_project_ref() {
    local root="$1"
    grep -o 'https://[a-z]\{20\}\.supabase\.co' "$root/app/src/main/java/com/distrigo/app/data/auth/AuthSession.kt" 2>/dev/null \
        | head -1 | sed 's#^https://##; s#\.supabase\.co$##'
}

# The ref `supabase link` left in <supabase dir>/.temp/project-ref, which `supabase db push` and `functions deploy`
# use when given no target. Empty when the folder is linked to nothing.
linked_project_ref() {
    local file="$1/.temp/project-ref"
    if [ -f "$file" ]; then tr -d '[:space:]' < "$file"; fi
}
