// sync-push's work, for one request (docs/p2_plan.md P2.5). The Deno shell (index.ts) gives it the database and the
// way to know who asks, so the Node tests run it against a local PostgreSQL exactly as Supabase runs it.
//
// For each call, in this order:
//   1. the account (Supabase Auth vouches for the bearer token);
//   2. the size: the body is read up to 512 KB and no further, then at most 50 documents;
//   3. private.sync_admit: the device, the kill switch, the rates; an admitted call is counted;
//   4. each document goes to private.push_document in its own transaction, so one that fails never holds back the
//      others. With it goes the phone's clock and the time the call arrived, from which each new stamp gets the
//      server's own time (P2.6);
//   5. private.sync_call_done logs how many got each answer and how long the call took. Never a document's content,
//      not even in the error log.
import type { JSONValue, Sql } from "npm:postgres@3.4.5";
import { MAX_BODY_BYTES, MAX_DOCUMENTS, readCapped } from "./limits.ts";
import { BadRequest, documentOf, idOf, parseUpload, TooManyDocuments, type Upload } from "./protocol.ts";

export interface Deps {
    sql: Sql;
    /** The signed-in user the bearer token names; null without a valid one. */
    userOf: (request: Request) => Promise<string | null>;
}

type Answer = Record<string, unknown> & { status: string };

const json = (body: Record<string, unknown>, status = 200, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", ...headers } });

/** What a failure is, for the log: its kind and SQL state, never its message, which may quote a value sent. */
function kindOf(error: unknown): string {
    const code = (error as { code?: unknown })?.code;
    const name = error instanceof Error ? error.name : typeof error;
    return typeof code === "string" ? `${name} ${code}` : name;
}

export async function handle(request: Request, deps: Deps): Promise<Response> {
    const started = performance.now();
    // When the call arrived: a stamp's exact time is this, minus the uptime the phone counted since the stamp
    const receivedAt = new Date().toISOString();
    if (request.method !== "POST") return json({ status: "method_not_allowed" }, 405);
    try {
        const user = await deps.userOf(request);
        if (!user) return json({ status: "unauthenticated" }, 401);

        const bytes = await readCapped(request, MAX_BODY_BYTES);
        if (bytes === null) return json({ status: "too_large", limit: "body", max: MAX_BODY_BYTES }, 413);
        let upload: Upload;
        try {
            upload = parseUpload(bytes);
        } catch (error) {
            if (error instanceof BadRequest) return json({ status: "bad_request", field: error.message }, 400);
            if (error instanceof TooManyDocuments) {
                return json({ status: "too_large", limit: "documents", max: MAX_DOCUMENTS }, 413);
            }
            throw error;
        }

        const { sql } = deps;
        const [{ gate }] = await sql`
            select private.sync_admit(${user}::uuid, ${upload.deviceId}::uuid, ${upload.build}::int,
                                      ${upload.documents.length}::int) as gate`;
        switch (gate.status) {
            case "ok":
                break;
            case "not_member":
                return json(gate, 403);
            case "update_required":
                return json(gate, 426);
            case "rate_limited":
                return json(gate, 429, { "retry-after": String(gate.retry_after) });
            case "paused":
                return json(gate, 503, { "retry-after": String(gate.retry_after) });
            default:
                throw new Error(`sync_admit answered ${gate.status}`);
        }

        const clock = sql.json({
            elapsed_ms: upload.clock.elapsedMs, boot_count: upload.clock.bootCount, received_at: receivedAt,
        });
        const results: Answer[] = [];
        const counts: Record<string, number> = {};
        for (const item of upload.documents) {
            const document = documentOf(item);
            let answer: Answer;
            if (document === null) {
                answer = { status: "refused", reason: "invalid_document", id: idOf(item) };
            } else {
                try {
                    const [row] = await sql`
                        select private.push_document(${user}::uuid, ${upload.deviceId}::uuid, ${document.kind},
                                                     ${sql.json(document.doc as JSONValue)}::jsonb,
                                                     ${clock}::jsonb) as answer`;
                    answer = row.answer;
                } catch (error) {
                    console.error(`sync-push: a ${document.kind} was not written: ${kindOf(error)}`);
                    answer = { status: "retry_later", reason: "server_error", id: idOf(item) };
                }
            }
            results.push(answer);
            counts[answer.status] = (counts[answer.status] ?? 0) + 1;
        }

        try {
            await sql`select private.sync_call_done(${gate.call}::bigint, ${sql.json(counts)}::jsonb,
                                                    ${Math.round(performance.now() - started)}::int)`;
        } catch (error) {
            // The documents are written: the phone gets their answers all the same
            console.error(`sync-push: the call was not logged: ${kindOf(error)}`);
        }
        return json({ status: "ok", results });
    } catch (error) {
        console.error(`sync-push: ${kindOf(error)}`);
        return json({ status: "error" }, 500);
    }
}
