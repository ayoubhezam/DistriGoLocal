// sync-push (supabase/functions/sync-push, docs/p2_plan.md P2.5): first its size limits and its protocol, with no
// database; then the whole function against the pilot's drafts on a local PostgreSQL. supabase/tests/pilot/run.sh
// loads the drafts and sets DISTRIGO_TEST_DB_URL. main's run.sh has no pilot tables: there the database tests skip.
import assert from "node:assert/strict";
import { test } from "node:test";
import postgres from "postgres";
import { MAX_BODY_BYTES, MAX_DOCUMENTS, MAX_DRAINED_BYTES, readCapped } from "../sync-push/limits.ts";
import { type Deps, handle } from "../sync-push/push.ts";

const url = process.env.DISTRIGO_TEST_DB_URL;
const ENDPOINT = "http://localhost/functions/v1/sync-push";

/** In these tests the bearer token is the user's id, and userOf believes it, as Supabase Auth would a real token. */
const userOf = async (request: Request) => request.headers.get("authorization")?.replace(/^Bearer /, "") || null;

interface Person {
    user: string;
    device: string;
}

/** The phone's clock in these calls: up 13 h 53 min since its 7th boot. */
const CLOCK = { elapsed_ms: 50_000_000, boot_count: 7 };

/** A call from this person's phone. */
const upload = (person: Person, documents: unknown[], build = 1004, clock: unknown = CLOCK) =>
    new Request(ENDPOINT, {
        method: "POST",
        headers: { authorization: `Bearer ${person.user}`, "content-type": "application/json" },
        body: JSON.stringify({ device_id: person.device, build, clock, documents }),
    });

/** A stand-in for the database: answers sync_admit with `gate`, and notes what it was asked. */
function fakeDatabase(gate: Record<string, unknown>) {
    const asked: string[] = [];
    const sql = Object.assign(async (strings: TemplateStringsArray) => {
        asked.push(strings.join("?"));
        return [{ gate }];
    }, { json: (value: unknown) => value });
    return { sql: sql as unknown as Deps["sql"], asked };
}

const someone: Person = { user: "6a000000-0000-4000-8000-000000000001", device: "6a0000de-0000-4000-8000-000000000001" };
const nothing = (n: number) => Array.from({ length: n }, () => ({ kind: "nothing", doc: { row: { id: crypto.randomUUID() } } }));

// ───────────────────────────── The size, before anything else ─────────────────────────────

test("a body over 512 KB is refused (413): read to its end and dropped, so that the answer reaches the phone", async () => {
    // Supabase's runtime answers only once the body has been read: one cancelled half way got the platform's 503
    // after 150 s instead of this 413 (staging, P2.7)
    const chunk = new Uint8Array(64 * 1024).fill(0x20);
    let pulled = 0;
    let cancelled = false;
    const oneMegabyte = new ReadableStream<Uint8Array>({
        pull(controller) {
            if (pulled >= 1024 * 1024) return controller.close();
            pulled += chunk.byteLength;
            controller.enqueue(chunk);
        },
        cancel() {
            cancelled = true;
        },
    }, { highWaterMark: 0 });
    const { sql, asked } = fakeDatabase({ status: "ok" });
    const request = new Request(ENDPOINT, {
        method: "POST", body: oneMegabyte, headers: { authorization: `Bearer ${someone.user}` }, duplex: "half",
    } as RequestInit);
    const response = await handle(request, { sql, userOf });
    assert.equal(response.status, 413);
    assert.deepEqual(await response.json(), { status: "too_large", limit: "body", max: MAX_BODY_BYTES });
    assert.equal(pulled, 1024 * 1024, "the body was not read to its end");
    assert.ok(!cancelled, "the body was cancelled");
    assert.equal(asked.length, 0, "the database was asked");
});

test("past 4 MB, a body is let go: cancelled after 4 MB, or at once when it says it is longer", async () => {
    const chunk = new Uint8Array(64 * 1024).fill(0x20);
    let pulled = 0;
    let cancelled = false;
    // 64 MB on offer: a function that read it all would take every byte
    const endless = new ReadableStream<Uint8Array>({
        pull(controller) {
            if (pulled >= 64 * 1024 * 1024) return controller.close();
            pulled += chunk.byteLength;
            controller.enqueue(chunk);
        },
        cancel() {
            cancelled = true;
        },
    }, { highWaterMark: 0 });
    assert.equal(await readCapped(new Request(ENDPOINT, { method: "POST", body: endless, duplex: "half" } as RequestInit)), null);
    assert.ok(cancelled, "the body was not let go");
    assert.ok(pulled <= MAX_DRAINED_BYTES + 2 * chunk.byteLength, `${pulled} bytes were read`);

    let touched = 0;
    const announced = new Request(ENDPOINT, {
        method: "POST",
        headers: { "content-length": String(MAX_DRAINED_BYTES + 1) },
        body: new ReadableStream({ pull(controller) { touched++; controller.enqueue(new Uint8Array(1)); } }, { highWaterMark: 0 }),
        duplex: "half",
    } as RequestInit);
    assert.equal(await readCapped(announced), null);
    assert.equal(touched, 0);
});

test("a body that says it is over 512 KB is refused even when it is not; exactly the cap is read whole", async () => {
    const announced = new Request(ENDPOINT, {
        method: "POST",
        headers: { "content-length": String(MAX_BODY_BYTES + 1) },
        body: new Uint8Array(10),
    });
    assert.equal(await readCapped(announced), null);

    const exact = new Uint8Array(1000).fill(0x61);
    assert.equal((await readCapped(new Request(ENDPOINT, { method: "POST", body: exact }), 1000))?.byteLength, 1000);
    assert.equal(await readCapped(new Request(ENDPOINT, { method: "POST", body: new Uint8Array(1001) }), 1000), null);
});

test("50 documents go on to the database; a 51st refuses the call (413) before it is asked", async () => {
    const tooMany = fakeDatabase({ status: "not_member" });
    const refused = await handle(upload(someone, nothing(MAX_DOCUMENTS + 1)), { sql: tooMany.sql, userOf });
    assert.equal(refused.status, 413);
    assert.deepEqual(await refused.json(), { status: "too_large", limit: "documents", max: MAX_DOCUMENTS });
    assert.equal(tooMany.asked.length, 0);

    const enough = fakeDatabase({ status: "not_member" });
    const answered = await handle(upload(someone, nothing(MAX_DOCUMENTS)), { sql: enough.sql, userOf });
    assert.equal(answered.status, 403);
    assert.equal(enough.asked.length, 1);
    assert.match(enough.asked[0], /private\.sync_admit/);
});

test("a malformed call is refused (400) with the field named; no token 401; not a POST 405", async () => {
    const { sql, asked } = fakeDatabase({ status: "ok" });
    const send = (body: string, token: string | null = someone.user, method = "POST") =>
        handle(new Request(ENDPOINT, {
            method,
            headers: token ? { authorization: `Bearer ${token}` } : {},
            body: method === "POST" ? body : undefined,
        }), { sql, userOf });
    const valid = { device_id: someone.device, build: 1004, clock: CLOCK, documents: nothing(1) };
    const cases: [string, string][] = [
        ["not json", "body"],
        ["[1, 2]", "body"],
        [JSON.stringify({ ...valid, device_id: "phone-1" }), "device_id"],
        [JSON.stringify({ ...valid, device_id: undefined }), "device_id"],
        [JSON.stringify({ ...valid, build: 0 }), "build"],
        [JSON.stringify({ ...valid, build: 10.5 }), "build"],
        [JSON.stringify({ ...valid, build: "1004" }), "build"],
        [JSON.stringify({ ...valid, clock: undefined }), "clock"],
        [JSON.stringify({ ...valid, clock: { boot_count: 7 } }), "clock.elapsed_ms"],
        [JSON.stringify({ ...valid, clock: { elapsed_ms: -1, boot_count: 7 } }), "clock.elapsed_ms"],
        [JSON.stringify({ ...valid, clock: { elapsed_ms: 1.5, boot_count: 7 } }), "clock.elapsed_ms"],
        [JSON.stringify({ ...valid, clock: { elapsed_ms: 1000, boot_count: "7" } }), "clock.boot_count"],
        [JSON.stringify({ ...valid, documents: [] }), "documents"],
        [JSON.stringify({ ...valid, documents: { kind: "vente" } }), "documents"],
    ];
    for (const [body, field] of cases) {
        const response = await send(body);
        assert.equal(response.status, 400, body);
        assert.deepEqual(await response.json(), { status: "bad_request", field }, body);
    }
    assert.equal((await send(JSON.stringify(valid), null)).status, 401);
    assert.equal((await send("", someone.user, "GET")).status, 405);
    assert.equal(asked.length, 0);
});

test("the switch and the rates answer with their HTTP status, and a Retry-After the phone obeys", async () => {
    const cases: [Record<string, unknown>, number, string | null][] = [
        [{ status: "paused", scope: "server", reason: "maintenance", retry_after: 900 }, 503, "900"],
        [{ status: "rate_limited", scope: "device", retry_after: 12 }, 429, "12"],
        [{ status: "update_required", min_build: 1010 }, 426, null],
        [{ status: "not_member" }, 403, null],
    ];
    for (const [gate, status, retryAfter] of cases) {
        const { sql, asked } = fakeDatabase(gate);
        const response = await handle(upload(someone, nothing(3)), { sql, userOf });
        assert.equal(response.status, status);
        assert.equal(response.headers.get("retry-after"), retryAfter);
        assert.deepEqual(await response.json(), gate);
        assert.equal(asked.length, 1, "a document was sent although the call was not admitted");
    }
});

// ───────────────────────────── Against the pilot's drafts ─────────────────────────────

interface Team {
    business: string;
    owner: Person;
    rep: Person;
    repB: Person;
}

/** A business with an owner and two reps, each with an active phone. */
async function team(sql: postgres.Sql): Promise<Team> {
    const person = () => ({ user: crypto.randomUUID(), device: crypto.randomUUID() });
    const t: Team = { business: crypto.randomUUID(), owner: person(), rep: person(), repB: person() };
    const people: [Person, string][] = [[t.owner, "owner"], [t.rep, "rep"], [t.repB, "rep"]];
    await sql`insert into public.businesses (id, name) values (${t.business}, 'Distribution Node')`;
    for (const [p, role] of people) {
        await sql`insert into auth.users (id) values (${p.user})`;
        await sql`insert into public.memberships (business_id, user_id, role, status)
                  values (${t.business}, ${p.user}, ${role}, 'active')`;
        await sql`insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki)
                  values (${p.device}, ${t.business}, ${p.user}, ${crypto.randomUUID()}, ${"key-" + p.user}, '\\x00')`;
    }
    return t;
}

async function disband(sql: postgres.Sql, t: Team): Promise<void> {
    await sql`delete from public.businesses where id = ${t.business}`;
    await sql`delete from auth.users where id in ${sql([t.owner.user, t.rep.user, t.repB.user])}`;
}

/** count calls of `documents` each, made `secondsAgo` ago from this phone, as if admitted then. */
const made = (sql: postgres.Sql, t: Team, p: Person, count: number, secondsAgo: number, documents = 1) =>
    sql`insert into private.sync_calls (business_id, device_id, at, documents)
        select ${t.business}, ${p.device}, now() - make_interval(secs => ${secondsAgo}), ${documents}
        from generate_series(1, ${count})`;

/**
 * The database and a new business in it, both gone when the test ends; null, and the test skipped, when the pilot's
 * drafts are not loaded (main's run.sh).
 */
async function pilotDatabase(t: { skip: (why: string) => void; after: (fn: () => Promise<void>) => void }) {
    const sql = postgres(url!, { max: 4, onnotice: () => {} });
    const [{ ready }] = await sql`select to_regprocedure('private.sync_admit(uuid, uuid, int, int)') is not null as ready`;
    if (!ready) {
        await sql.end();
        t.skip("the pilot's drafts are not loaded: supabase/tests/pilot/run.sh runs this test");
        return null;
    }
    const crew = await team(sql);
    // One hook: hooks run in the order they were added, and the business must go before the connection does
    t.after(async () => {
        await disband(sql, crew);
        await sql.end();
    });
    return { sql, crew };
}

const noDatabase = !url && "no DISTRIGO_TEST_DB_URL";

test("each document is answered in the order sent; one that fails holds back no other; the log keeps counts, never content", { skip: noDatabase }, async (t) => {
    const database = await pilotDatabase(t);
    if (!database) return;
    const { sql, crew } = database;
    const deps = { sql, userOf };
    const [product, client, v1, v1Line, v2, v3] = Array.from({ length: 6 }, () => crypto.randomUUID());

    // The owner's phone: a product and a client
    const master = await handle(upload(crew.owner, [
        { kind: "product", doc: { row: { id: product, name: "Jus orange 1L", selling_price: 120, unit_type: "pièce", version: 1 } } },
        { kind: "client", doc: { row: { id: client, name: "Supérette Nour", version: 1 } } },
    ]), deps);
    assert.equal(master.status, 200);
    assert.deepEqual((await master.json()).results.map((r: { status: string }) => r.status), ["accepted", "accepted"]);

    // The rep's phone: a bon, a malformed document, the same bon again, a bon for a client not sent yet, and a bon
    // the server fails on
    const vente = (id: string, clientId: string) => ({
        kind: "vente",
        doc: {
            row: { id, client_id: clientId, source: "camion", total: 240, status: "pending", created_at: "2026-12-13T09:00:00Z", version: 1 },
            items: [{ id: id === v1 ? v1Line : crypto.randomUUID(), product_id: product, product_name: "Jus orange 1L",
                      unit_type: "pièce", quantity: 2, unit_price: 120, total_price: 240 }],
        },
    });
    const failing = Object.assign(
        (strings: TemplateStringsArray, ...values: unknown[]) =>
            values.some((v) => JSON.stringify(v ?? null).includes(v3))
                ? Promise.reject(Object.assign(new Error(`lost while writing ${v3} for Supérette Nour`), { code: "08006" }))
                : sql(strings, ...(values as never[])),
        { json: sql.json.bind(sql) },
    ) as unknown as Deps["sql"];
    const logged: string[] = [];
    const consoleError = console.error;
    console.error = (...parts: unknown[]) => void logged.push(parts.join(" "));
    let response: Response;
    try {
        response = await handle(upload(crew.rep, [
            vente(v1, client),
            { kind: "vente" },
            vente(v1, client),
            vente(v2, crypto.randomUUID()),
            vente(v3, client),
        ]), { sql: failing, userOf });
    } finally {
        console.error = consoleError;
    }
    assert.equal(response.status, 200);
    const { results } = await response.json();
    assert.deepEqual(results.map((r: { status: string; reason?: string; id?: string }) => [r.status, r.reason ?? null, r.id]), [
        ["accepted", null, v1],
        ["refused", "invalid_document", undefined],
        ["duplicate", null, v1],
        ["retry_later", "unknown_reference", v2],
        ["retry_later", "server_error", v3],
    ]);
    const written = await sql`select id, created_by from public.ventes where business_id = ${crew.business} order by created_at`;
    assert.deepEqual(written.map((r) => [r.id, r.created_by]), [[v1, crew.rep.user]]);
    assert.deepEqual(logged, ["sync-push: a vente was not written: Error 08006"]);

    const [call] = await sql`select documents, answers, duration_ms from private.sync_calls where device_id = ${crew.rep.device}`;
    assert.equal(call.documents, 5);
    assert.deepEqual(call.answers, { accepted: 1, refused: 1, duplicate: 1, retry_later: 2 });
    assert.ok(call.duration_ms >= 0 && call.duration_ms < 30_000, String(call.duration_ms));
});

test("the rates at their edges: the 30th call of a minute passes, the 31st waits as long as it must", { skip: noDatabase }, async (t) => {
    const database = await pilotDatabase(t);
    if (!database) return;
    const { sql, crew } = database;
    const deps = { sql, userOf };
    const rateOf = async (response: Response) => [response.status, response.headers.get("retry-after"), await response.json()];

    // 29 calls 30 s ago: the 30th passes; the 31st waits until those 29 are a minute old, in 30 s
    await made(sql, crew, crew.rep, 29, 30);
    assert.equal((await handle(upload(crew.rep, nothing(1)), deps)).status, 200);
    assert.deepEqual(await rateOf(await handle(upload(crew.rep, nothing(1)), deps)),
                     [429, "30", { status: "rate_limited", scope: "device", retry_after: 30 }]);

    // 4 950 documents this day, the oldest 23 h ago: 50 more reach 5 000 and pass; one more waits an hour
    await sql`delete from private.sync_calls where business_id = ${crew.business}`;
    await made(sql, crew, crew.rep, 1, 23 * 3600, 50);
    await made(sql, crew, crew.rep, 98, 2 * 3600, 50);
    assert.equal((await handle(upload(crew.rep, nothing(50)), deps)).status, 200);
    assert.deepEqual(await rateOf(await handle(upload(crew.rep, nothing(1)), deps)),
                     [429, "3600", { status: "rate_limited", scope: "device_day", retry_after: 3600 }]);

    // The business's 300 calls a minute: the 300th passes, from any phone; the next waits until the oldest leave
    await sql`delete from private.sync_calls where business_id = ${crew.business}`;
    await made(sql, crew, crew.owner, 299, 15);
    assert.equal((await handle(upload(crew.repB, nothing(1)), deps)).status, 200);
    assert.deepEqual(await rateOf(await handle(upload(crew.rep, nothing(1)), deps)),
                     [429, "45", { status: "rate_limited", scope: "business", retry_after: 45 }]);

    // Two calls at once for the last place: one passes, the other waits. So that they truly meet, the calls' table is
    // held until both are inside: each has counted, or waits to count, before either can write
    await sql`delete from private.sync_calls where business_id = ${crew.business}`;
    await made(sql, crew, crew.rep, 29, 10);
    const door = await sql.reserve();
    await door`begin`;
    await door`lock table private.sync_calls in exclusive mode`;
    const racing = Promise.all([handle(upload(crew.rep, nothing(1)), deps), handle(upload(crew.rep, nothing(1)), deps)]);
    let inside = 0;
    for (let i = 0; i < 200 && inside < 2; i++) {
        await new Promise((resolve) => setTimeout(resolve, 25));
        [{ inside }] = await sql`select count(*)::int as inside from pg_stat_activity
                                 where wait_event_type = 'Lock' and query like '%private.sync_admit(%'`;
    }
    await door`commit`;
    door.release();
    assert.equal(inside, 2, "the two calls did not meet");
    const both = await racing;
    assert.deepEqual(both.map((r) => r.status).sort(), [200, 429]);
    const [{ count }] = await sql`select count(*)::int from private.sync_calls where device_id = ${crew.rep.device}`;
    assert.equal(count, 30);
});

test("paused (503), an old build (426) and a removed member (403) send nothing and are not counted", { skip: noDatabase }, async (t) => {
    const database = await pilotDatabase(t);
    if (!database) return;
    const { sql, crew } = database;
    const deps = { sql, userOf };
    const client = crypto.randomUUID();
    const aClient = [{ kind: "client", doc: { row: { id: client, name: "Alimentation Amine", version: 1 } } }];

    await sql`select private.set_sync_paused(${crew.business}::uuid, true, 'inventaire', 'push', 600)`;
    const paused = await handle(upload(crew.rep, aClient), deps);
    assert.equal(paused.status, 503);
    assert.equal(paused.headers.get("retry-after"), "600");
    assert.deepEqual(await paused.json(), { status: "paused", scope: "business", reason: "inventaire", retry_after: 600 });
    await sql`select private.set_sync_paused(${crew.business}::uuid, false)`;

    await sql`select private.set_sync_min_build(${crew.business}::uuid, 1010)`;
    const old = await handle(upload(crew.rep, aClient, 1004), deps);
    assert.equal(old.status, 426);
    assert.deepEqual(await old.json(), { status: "update_required", min_build: 1010 });
    await sql`select private.set_sync_min_build(${crew.business}::uuid, null)`;

    await sql`update public.memberships set status = 'removed' where business_id = ${crew.business} and user_id = ${crew.rep.user}`;
    const removed = await handle(upload(crew.rep, aClient), deps);
    assert.equal(removed.status, 403);
    assert.deepEqual(await removed.json(), { status: "not_member" });

    const [{ calls }] = await sql`select count(*)::int as calls from private.sync_calls where business_id = ${crew.business}`;
    const [{ clients }] = await sql`select count(*)::int as clients from public.clients where business_id = ${crew.business}`;
    assert.deepEqual([calls, clients], [0, 0]);
});

test("each new stamp gets the server's time: the call's arrival minus the uptime since; a reboot gives the floor", { skip: noDatabase }, async (t) => {
    const database = await pilotDatabase(t);
    if (!database) return;
    const { sql, crew } = database;
    const deps = { sql, userOf };
    const client = crypto.randomUUID();
    assert.equal((await handle(upload(crew.owner, [{ kind: "client", doc: { row: { id: client, name: "Supérette Nour", version: 1 } } }]), deps)).status, 200);

    // Two encaissements by the rep: one 2 h before the call in this boot, one before the phone last rebooted
    const twoHours = 7_200_000;
    const before = Date.now();
    const iso = (ms: number) => new Date(ms).toISOString();
    const payment = (id: string, stamp: Record<string, unknown>) => ({
        kind: "client_payment",
        doc: {
            row: { id, client_id: client, amount: 500, created_at: iso(before - twoHours), version: 1 },
            stamps: [{ id: crypto.randomUUID(), kind: "encaissement", subject_uuid: id, auto_time: true, ...stamp }],
        },
    });
    const [sameBoot, earlierBoot] = [crypto.randomUUID(), crypto.randomUUID()];
    const response = await handle(upload(crew.rep, [
        payment(sameBoot, { wall_at: iso(before - twoHours), floor_at: iso(before - twoHours - 60_000),
                            elapsed_ms: CLOCK.elapsed_ms - twoHours, boot_count: CLOCK.boot_count,
                            server_at: "2020-01-01T00:00:00Z", time_quality: "exact", time_badge: false }),
        payment(earlierBoot, { wall_at: iso(before - 30 * 3_600_000), floor_at: iso(before - 31 * 3_600_000),
                               elapsed_ms: 900_000, boot_count: CLOCK.boot_count - 1 }),
    ]), deps);
    const after = Date.now();
    assert.equal(response.status, 200);
    assert.deepEqual((await response.json()).results.map((r: { status: string }) => r.status), ["accepted", "accepted"]);

    const stamps = await sql`select subject_uuid, server_at, time_quality, time_badge from public.trust_stamps
                             where business_id = ${crew.business}`;
    const of = (id: string) => stamps.find((s) => s.subject_uuid === id)!;
    const exact = of(sameBoot);
    assert.equal(exact.time_quality, "exact");
    assert.equal(exact.time_badge, false);
    // The call arrived between `before` and `after`: the stamp is 2 h earlier, whatever the phone sent as its time
    const at = new Date(exact.server_at).getTime();
    assert.ok(at >= before - twoHours - 1 && at <= after - twoHours + 1, `${exact.server_at}`);
    assert.deepEqual([of(earlierBoot).time_quality, new Date(of(earlierBoot).server_at).toISOString()],
                     ["floor", iso(before - 31 * 3_600_000)]);
});
