// POST sync-push: the Business pilot's one door for uploads (docs/p2_plan.md P2.5; the protocol in protocol.ts, the
// work in push.ts). A function only business/s1 has (docs/branching.md §4): deployed from there, to staging only
// during P2, and to the live project only on the owner's word.
//
// Provided by Supabase: SUPABASE_URL, SUPABASE_ANON_KEY, SUPABASE_DB_URL. No secret of its own.
import postgres from "npm:postgres@3.4.5";
import { handle } from "./push.ts";

function env(name: string): string {
    const value = Deno.env.get(name);
    if (!value) throw new Error(`${name} is not set`);
    return value;
}

// prepare: false — the transaction pooler does not keep prepared statements. One statement per document, each its
// own transaction.
let sql: ReturnType<typeof postgres> | null = null;
const database = () => (sql ??= postgres(env("SUPABASE_DB_URL"), { prepare: false, max: 3 }));

/** The signed-in user, as Supabase Auth vouches for the bearer token; null without a valid one. */
async function userOf(request: Request): Promise<string | null> {
    const authorization = request.headers.get("authorization");
    if (!authorization?.startsWith("Bearer ")) return null;
    const response = await fetch(`${env("SUPABASE_URL")}/auth/v1/user`, {
        headers: { authorization, apikey: env("SUPABASE_ANON_KEY") },
    });
    if (!response.ok) return null;
    const user = await response.json();
    return typeof user?.id === "string" ? user.id : null;
}

Deno.serve(async (request) => {
    try {
        return await handle(request, { sql: database(), userOf });
    } catch (error) {
        console.error(`sync-push: ${error instanceof Error ? error.name : typeof error}`);
        return new Response(JSON.stringify({ status: "error" }), {
            status: 500,
            headers: { "content-type": "application/json" },
        });
    }
});
