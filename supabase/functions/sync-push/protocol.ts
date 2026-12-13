// What a phone sends to sync-push and what it gets back (docs/p2_plan.md P2.5, §3.2, §3.7). The app's side is P4;
// this file is the reference it follows.
//
// POST sync-push, with the account's bearer token:
//   {"device_id": "<the phone's public.devices id, from license-activate>",
//    "build": <the app's versionCode>,
//    "clock": {"elapsed_ms": <SystemClock.elapsedRealtime() as the call is sent>,
//              "boot_count": <Settings.Global.BOOT_COUNT, or null where the phone keeps none>},
//    "documents": [{"kind": "vente", "doc": {"row": {…}, "items": […], "stamps": […]}}, …]}      1 to 50 of them
// A document is as private.push_document takes it (supabase/pilot/migrations/20261213180000_pilot_push.sql). The clock
// gives each new stamp the server's own time (private.stamp_time, docs/sync_plan.md §12.5).
//
// The answer's body has a status, which the app switches on:
//   200 ok               {"results": […]}: one per document, in the order sent, as private.push_document answers
//                        (accepted, duplicate, conflict, retry_later, refused). Two more come from here:
//                        refused / invalid_document (not {"kind", "doc"}), retry_later / server_error (the server
//                        failed on that document: send it again later)
//   400 bad_request      {"field"}: the call is malformed. Not retried
//   401 unauthenticated  no valid token: sign in again
//   403 not_member       this phone or account is no longer the business's
//   413 too_large        {"limit": "body" | "documents", "max"}: split the upload, then send it again
//   426 update_required  {"min_build"}: this build may no longer sync
//   429 rate_limited     {"scope": "device" | "device_day" | "business", "retry_after"}, and Retry-After
//   503 paused           {"scope": "server" | "business", "reason", "retry_after"}, and Retry-After
//   500 error            retried with backoff (§3.2)

import { MAX_DOCUMENTS } from "./limits.ts";

/** A malformed call: the field is named in the answer. */
export class BadRequest extends Error {}

/** Too many documents in one call. */
export class TooManyDocuments extends Error {}

export interface Upload {
    deviceId: string;
    build: number;
    /** The phone's uptime counter and boot count as it sent the call. */
    clock: { elapsedMs: number; bootCount: number | null };
    /** As sent: each is checked on its own (documentOf), so one malformed document refuses only itself. */
    documents: unknown[];
}

export interface Document {
    kind: string;
    doc: Record<string, unknown>;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

const isObject = (value: unknown): value is Record<string, unknown> =>
    typeof value === "object" && value !== null && !Array.isArray(value);

/** The call, from its body's bytes; throws BadRequest or TooManyDocuments. */
export function parseUpload(bytes: Uint8Array): Upload {
    let body: unknown;
    try {
        body = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
    } catch (_) {
        throw new BadRequest("body");
    }
    if (!isObject(body)) throw new BadRequest("body");
    const deviceId = typeof body.device_id === "string" ? body.device_id.toLowerCase() : "";
    if (!UUID.test(deviceId)) throw new BadRequest("device_id");
    const build = body.build;
    if (typeof build !== "number" || !Number.isInteger(build) || build < 1 || build > 2_147_483_647) {
        throw new BadRequest("build");
    }
    const clock = body.clock;
    if (!isObject(clock)) throw new BadRequest("clock");
    const elapsedMs = clock.elapsed_ms;
    if (typeof elapsedMs !== "number" || !Number.isSafeInteger(elapsedMs) || elapsedMs < 0) {
        throw new BadRequest("clock.elapsed_ms");
    }
    const bootCount = clock.boot_count ?? null;
    if (bootCount !== null && (typeof bootCount !== "number" || !Number.isInteger(bootCount) || bootCount < 0 ||
                               bootCount > 2_147_483_647)) {
        throw new BadRequest("clock.boot_count");
    }
    const documents = body.documents;
    if (!Array.isArray(documents) || documents.length === 0) throw new BadRequest("documents");
    if (documents.length > MAX_DOCUMENTS) throw new TooManyDocuments();
    return { deviceId, build, clock: { elapsedMs, bootCount }, documents };
}

/** One document of the call, or null when it is not {"kind": <text>, "doc": {…}}. */
export function documentOf(item: unknown): Document | null {
    if (!isObject(item)) return null;
    const { kind, doc } = item;
    if (typeof kind !== "string" || kind.length === 0 || kind.length > 40 || !isObject(doc)) return null;
    return { kind, doc };
}

/** The document's uuid, as sent, when it has one: the answers that do not come from private.push_document carry it. */
export function idOf(item: unknown): string | undefined {
    const doc = isObject(item) ? item.doc : undefined;
    const row = isObject(doc) ? doc.row : undefined;
    const id = isObject(row) ? row.id : undefined;
    return typeof id === "string" && UUID.test(id.toLowerCase()) ? id.toLowerCase() : undefined;
}
