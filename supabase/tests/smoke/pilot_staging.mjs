// The pilot's server end to end on staging (docs/p2_plan.md P2.7): Supabase Auth, PostgREST and the sync-push Edge
// Function, over real HTTP. Run it through tools/staging.sh, which refuses the live project:
//
//   tools/staging.sh smoke
//   tools/staging.sh smoke --once    one upload from rep A's phone, and the server's answer (the owner's switch check)
//
// The project's API keys arrive on stdin (from the Supabase CLI); the database's address in STAGING_DB_HOST,
// STAGING_DB_USER and STAGING_DB_PASSWORD. None is printed. The database sets the test up (a business, its members
// and their phones, as P3's join will) and flips the kill switch, as the owner does from Studio; everything a phone
// does goes over HTTP.
//
// It leaves the test business « Pilote Smoke » and its three accounts in place, for the owner to browse in Studio
// (impersonating rep A); the next run deletes them first.

import { randomBytes, randomUUID } from "node:crypto";
import { readFileSync } from "node:fs";
import postgres from "../../functions/tests/node_modules/postgres/src/index.js";

const ref = process.argv[2];
if (!/^[a-z]{20}$/.test(ref ?? "")) throw new Error("usage: tools/staging.sh smoke");
const live = /https:\/\/([a-z]{20})\.supabase\.co/.exec(readFileSync(
    new URL("../../../app/src/main/java/com/distrigo/app/data/auth/AuthSession.kt", import.meta.url), "utf8"))?.[1];
if (!live || ref === live) throw new Error("refused: this is the live project, or the live project could not be read");
const base = `https://${ref}.supabase.co`;

const apiKeys = JSON.parse(readFileSync(0, "utf8"));
const keyList = Array.isArray(apiKeys) ? apiKeys : apiKeys.keys ?? apiKeys.api_keys ?? [];
const pick = (...names) => keyList.find((k) => names.includes(k.name) || names.includes(k.type))?.api_key;
const anonKey = pick("anon", "publishable");
const serviceKey = pick("service_role", "secret");
if (!anonKey || !serviceKey) throw new Error("staging's anon and service keys were not on stdin");

const sql = postgres({
    host: process.env.STAGING_DB_HOST, port: 5432, user: process.env.STAGING_DB_USER,
    password: process.env.STAGING_DB_PASSWORD, database: "postgres", ssl: "require", prepare: false, max: 2,
    onnotice: () => {},
});

let failures = 0;
let checks = 0;
const check = (label, ok, detail = "") => {
    checks++;
    console.log(`${ok ? "ok  " : "FAIL"} ${label}${ok || !detail ? "" : `: ${detail}`}`);
    if (!ok) failures++;
};
const show = (value) => JSON.stringify(value)?.slice(0, 300);

async function http(path, { method = "POST", token, body, key = anonKey, raw, headers = {} } = {}) {
    const response = await fetch(`${base}${path}`, {
        method,
        headers: {
            apikey: key,
            authorization: `Bearer ${token ?? key}`,
            ...(body !== undefined || raw !== undefined ? { "content-type": "application/json" } : {}),
            ...headers,
        },
        body: raw ?? (body !== undefined ? JSON.stringify(body) : undefined),
    });
    const text = await response.text();
    let json = null;
    try {
        json = JSON.parse(text);
    } catch (_) { /* not JSON */ }
    return { status: response.status, headers: response.headers, json, text };
}

// ───────────────────────────── The test business ─────────────────────────────

const BUSINESS = "5a0e0000-0000-4000-8000-00000000b001";
const people = {
    owner: { email: "pilot-smoke-owner@example.com", name: "Patron Smoke", role: "owner" },
    repA: { email: "pilot-smoke-rep-a@example.com", name: "Karim", role: "rep" },
    repB: { email: "pilot-smoke-rep-b@example.com", name: "Yacine", role: "rep" },
};
const everyone = Object.values(people);

if (process.argv[3] === "--once") {
    // One upload from rep A's phone of « Pilote Smoke », as the smoke left it: for the owner, who flips the switch in
    // Studio and sees what the next push answers (P2.7). Rep A's password is set anew, unprinted.
    const [rep] = await sql`select u.id, u.email, d.id as device from auth.users u
                            join public.devices d on d.user_id = u.id and d.business_id = ${BUSINESS}
                            where u.email = ${people.repA.email}`;
    if (!rep) throw new Error("there is no « Pilote Smoke » on staging: run tools/staging.sh smoke first");
    const password = randomBytes(18).toString("base64url");
    const reset = await http(`/auth/v1/admin/users/${rep.id}`, { method: "PUT", key: serviceKey, body: { password } });
    if (reset.status >= 300) throw new Error(`could not sign rep A in: ${reset.status}`);
    const signedIn = await http("/auth/v1/token?grant_type=password", { body: { email: rep.email, password } });
    const answer = await http("/functions/v1/sync-push", {
        token: signedIn.json?.access_token,
        raw: JSON.stringify({
            device_id: rep.device, build: 1004, clock: { elapsed_ms: 60_000, boot_count: 1 },
            documents: [{ kind: "client", doc: { row: { id: randomUUID(), name: "Client de l'essai", version: 1 } } }],
        }),
    });
    const wait = answer.headers.get("retry-after");
    console.log(`rep A's upload: HTTP ${answer.status}${wait ? `, Retry-After ${wait} s` : ""}: ${answer.text}`);
    await sql.end();
    process.exit(0);
}

// The last run's business and accounts go first
await sql`delete from public.businesses where id = ${BUSINESS}`;
for (const { id } of await sql`select id from auth.users where email in ${sql(everyone.map((p) => p.email))}`) {
    const gone = await http(`/auth/v1/admin/users/${id}`, { method: "DELETE", key: serviceKey });
    if (gone.status >= 300) throw new Error(`could not delete the last run's account: ${gone.status} ${gone.text}`);
}

for (const person of everyone) {
    const password = randomBytes(18).toString("base64url");
    const made = await http("/auth/v1/admin/users", {
        key: serviceKey, body: { email: person.email, password, email_confirm: true },
    });
    if (made.status >= 300 || !made.json?.id) throw new Error(`could not create ${person.email}: ${made.status} ${made.text}`);
    person.id = made.json.id;
    person.device = randomUUID();
    await sql`update public.profiles set display_name = ${person.name} where id = ${person.id}`;
    const signedIn = await http("/auth/v1/token?grant_type=password", { body: { email: person.email, password } });
    if (!signedIn.json?.access_token) throw new Error(`could not sign in ${person.email}: ${signedIn.status}`);
    person.token = signedIn.json.access_token;
}
await sql`insert into public.businesses (id, name) values (${BUSINESS}, 'Pilote Smoke')`;
for (const person of everyone) {
    await sql`insert into public.memberships (business_id, user_id, role, status)
              values (${BUSINESS}, ${person.id}, ${person.role}, 'active')`;
    await sql`insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki)
              values (${person.device}, ${BUSINESS}, ${person.id}, ${randomUUID()}, ${"smoke-" + person.id}, '\\x00')`;
}
const { owner, repA, repB } = people;
console.log(`staging ${ref}: business « Pilote Smoke » with ${everyone.map((p) => p.email).join(", ")}`);

// ───────────────────────────── The phones ─────────────────────────────

// Each phone booted 10 hours ago, its 5th boot: its uptime counter at any moment
const bootedAt = Date.now() - 10 * 3_600_000;
const uptime = (at) => at - bootedAt;
const iso = (ms) => new Date(ms).toISOString();

async function push(person, documents, { raw, clock } = {}) {
    const sentAt = Date.now();
    const answer = await http("/functions/v1/sync-push", {
        token: person.token,
        raw: raw ?? JSON.stringify({
            device_id: person.device, build: 1004, clock: clock ?? { elapsed_ms: uptime(sentAt), boot_count: 5 }, documents,
        }),
    });
    return { ...answer, sentAt, doneAt: Date.now() };
}
const statuses = (answer) => answer.json?.results?.map((r) => r.status + (r.reason ? ` ${r.reason}` : "")) ?? [answer.status, answer.text];

// A stamp taken at `at`, as TrustStamper writes one
const stamp = (kind, subject, at, extra = {}) => ({
    id: randomUUID(), kind, subject_uuid: subject, wall_at: iso(at), auto_time: true, floor_at: iso(at - 60_000),
    elapsed_ms: uptime(at), boot_count: 5, ...extra,
});

const id = new Proxy({}, { get: (ids, name) => (ids[name] ??= randomUUID()) });
const now = Date.now();
const line = (lineId, product, name, unit, quantity, price, extra = {}) => ({
    id: lineId, product_id: product, product_name: name, unit_type: unit, quantity, unit_price: price,
    total_price: quantity * price, ...extra,
});

// ── The owner's phone: the catalogue, places, settings, clients, rep A's chargement, and its own sale, payment and
// return (PD2). The product carries a purchase price and a supplier, which never leave the server's door.
const ownerDocuments = [
    { kind: "category", doc: { row: { id: id.category, name: "Boissons", sort_order: 1, version: 1 } } },
    { kind: "sous_categorie", doc: { row: { id: id.sous, category_id: id.category, name: "Jus", version: 1 } } },
    { kind: "marque", doc: { row: { id: id.marque, name: "Ifri", version: 1 } } },
    { kind: "product", doc: {
        row: { id: id.jus, name: "Jus orange 1L", selling_price: 120, unit_type: "pièce", category_id: id.category,
               marque_id: id.marque, version: 1, purchase_price: 95, supplier_name: "Ifri SPA" },
        barcodes: [{ id: id.barcode, code: "6130000000017", position: 0 }] } },
    { kind: "product", doc: { row: { id: id.eau, name: "Eau 1.5L", selling_price: 40, unit_type: "carton", version: 1 } } },
    { kind: "secteur", doc: { row: { id: id.secteur, nom: "Centre", commune_name: "Sétif", version: 1 } } },
    { kind: "quartier", doc: { row: { id: id.quartier, nom: "El Hidhab", secteur_id: id.secteur, version: 1 } } },
    { kind: "settings", doc: { row: { id: id.settings, business_name: "Pilote Smoke", money_format: "spaces", version: 1 } } },
    { kind: "client", doc: { row: { id: id.c1, name: "Supérette Nour", phone: "0550 11 22 33", secteur_id: id.secteur,
                                    customer_type: "retail", version: 1 } } },
    { kind: "client", doc: { row: { id: id.c2, name: "Alimentation Amine", version: 1 } } },
    { kind: "chargement", doc: {
        session: { id: id.session, session_date: iso(now).slice(0, 10), created_at: iso(now - 4 * 3_600_000), version: 1 },
        row: { id: id.chargement, session_id: id.session, rep_id: repA.id, created_at: iso(now - 4 * 3_600_000), version: 1 },
        items: [{ id: id.chargementLine, product_id: id.jus, quantity: 50, direction: "vers_camion",
                  product_name: "Jus orange 1L", unit_type: "pièce" }] } },
    { kind: "vente", doc: {
        row: { id: id.ownerVente, client_id: id.c1, source: "depot", numero: "V-SMOKE-0001", total: 1000, montant_paye: 200,
               status: "pending", created_at: iso(now - 5 * 3_600_000), version: 1 },
        items: [line(id.ownerVenteLine, id.jus, "Jus orange 1L", "pièce", 10, 100)] } },
    { kind: "client_payment", doc: { row: { id: id.ownerPayment, client_id: id.c1, amount: 100,
                                            created_at: iso(now - 5 * 3_600_000), version: 1 } } },
    { kind: "retour_client", doc: {
        row: { id: id.ownerReturn, client_id: id.c1, date: iso(now).slice(0, 10), total: 120, emplacement: "depot",
               created_at: iso(now - 5 * 3_600_000), version: 1 },
        items: [line(id.ownerReturnLine, id.jus, "Jus orange 1L", "pièce", 1, 120)] } },
];
const ownerUpload = await push(owner, ownerDocuments);
check("the owner's phone sends the catalogue, places, settings, two clients, rep A's chargement and its own sale, payment and return: 14 accepted",
      ownerUpload.status === 200 && statuses(ownerUpload).every((s) => s === "accepted") && statuses(ownerUpload).length === 14,
      show(statuses(ownerUpload)));

// ── Rep A's phone: a client of its own, its tournée, a bon (two hours ago), an encaissement and a return, each stamped
const bonAt = now - 2 * 3_600_000;
const venteA = {
    kind: "vente", doc: {
        row: { id: id.venteA, client_id: id.c1, tournee_id: id.tournee, source: "camion", numero: "V-SMOKE-0002",
               total: 600, montant_paye: 0, status: "pending", created_at: iso(bonAt), version: 1 },
        items: [line(id.venteALine1, id.jus, "Jus orange 1L", "pièce", 2, 120), line(id.venteALine2, id.eau, "Eau 1.5L", "carton", 9, 40)],
        stamps: [stamp("bon", id.venteA, bonAt, { lat: 36.19, lng: 5.41, accuracy_m: 12 })],
    },
};
const repADocuments = [
    { kind: "client", doc: { row: { id: id.c3, name: "Épicerie du Parc", secteur_id: id.secteur, version: 1 } } },
    { kind: "tournee", doc: {
        row: { id: id.tournee, nom: "Centre", status: "ouverte", date_debut: iso(now - 3 * 3_600_000),
               created_at: iso(now - 3 * 3_600_000), version: 1 },
        clients: [{ id: id.tourneeClient, client_id: id.c1, status: "a_visiter" }],
        secteurs: [{ id: id.tourneeSecteur, secteur_id: id.secteur, secteur_name: "Centre" }],
        stamps: [stamp("tournee_start", id.tournee, now - 3 * 3_600_000)] } },
    venteA,
    { kind: "client_payment", doc: {
        row: { id: id.paymentA, client_id: id.c1, amount: 300, created_at: iso(bonAt + 60_000), version: 1 },
        stamps: [stamp("encaissement", id.paymentA, bonAt + 60_000)] } },
    { kind: "retour_client", doc: {
        row: { id: id.returnA, client_id: id.c1, vente_id: id.venteA, date: iso(now).slice(0, 10), total: 120,
               emplacement: "camion", created_at: iso(bonAt + 120_000), version: 1 },
        items: [line(id.returnALine, id.jus, "Jus orange 1L", "pièce", 1, 120, { vente_item_id: id.venteALine1 })],
        stamps: [stamp("retour", id.returnA, bonAt + 120_000)] } },
];
const repAUpload = await push(repA, repADocuments);
check("rep A's phone sends a client, its tournée, a bon, an encaissement and a return, each stamped: 5 accepted",
      repAUpload.status === 200 && statuses(repAUpload).join() === Array(5).fill("accepted").join(),
      show(statuses(repAUpload)));

// ── Rep B's phone: one bon
const repBUpload = await push(repB, [{ kind: "vente", doc: {
    row: { id: id.venteB, client_id: id.c2, source: "camion", numero: "V-SMOKE-0003", total: 400, montant_paye: 0,
           status: "pending", created_at: iso(now - 3_600_000), version: 1 },
    items: [line(id.venteBLine, id.eau, "Eau 1.5L", "carton", 10, 40)],
    stamps: [stamp("bon", id.venteB, now - 3_600_000)] } }]);
check("rep B's phone sends a bon: accepted", statuses(repBUpload).join() === "accepted", show(statuses(repBUpload)));
const kinds = new Set([...ownerDocuments, ...repADocuments].map((d) => d.kind));
check("every kind went in: 13 of 13", kinds.size === 13, [...kinds].join(", "));

// ───────────────────────────── Twice, and what the server decides ─────────────────────────────

const again = await push(repA, [venteA]);
check("the same bon sent again is a duplicate", statuses(again).join() === "duplicate", show(statuses(again)));
const changed = structuredClone(venteA);
changed.doc.row.total = 650;
changed.doc.row.version = 2;
const refused = await push(repA, [changed]);
check("a changed copy of a sent bon is a conflict (locked); the server keeps its own",
      statuses(refused).join() === "conflict locked", show(statuses(refused)));

const camions = await http("/rest/v1/stock_locations?select=name,rep_id&kind=eq.camion", { method: "GET", token: repA.token });
check("the server made rep A's camion for the chargement, named after them; rep A sees it",
      camions.status === 200 && camions.json?.length === 1 && camions.json[0].name === "Camion Karim" && camions.json[0].rep_id === repA.id,
      show(camions.json));

// ───────────────────────────── The door's limits ─────────────────────────────

const big = await push(repA, null, {
    raw: JSON.stringify({ device_id: repA.device, build: 1004, clock: { elapsed_ms: uptime(Date.now()), boot_count: 5 },
                          documents: [{ kind: "client", doc: { row: { id: randomUUID(), note: "x".repeat(600 * 1024) } } }] }),
});
check("a body over 512 KB is refused (413)", big.status === 413, `${big.status} ${big.text.slice(0, 200)}`);
const many = await push(repA, Array.from({ length: 51 }, () => ({ kind: "client", doc: { row: { id: randomUUID() } } })));
check("51 documents in one call are refused (413)", many.status === 413 && many.json?.limit === "documents", `${many.status} ${many.text}`);
const nobody = await http("/functions/v1/sync-push", { raw: "{}" });
check("no account: 401", nobody.status === 401, `${nobody.status} ${nobody.text}`);

// The owner pauses the business's uploads from Studio, then resumes them
await sql`select private.set_sync_paused(${BUSINESS}::uuid, true, 'maintenance', 'push', 60)`;
const kiosque = [{ kind: "client", doc: { row: { id: id.kiosque, name: "Kiosque de la Gare", version: 1 } } }];
const paused = await push(repA, kiosque);
check("uploads paused for the business: 503 paused, Retry-After 60, nothing written",
      paused.status === 503 && paused.headers.get("retry-after") === "60" && paused.json?.status === "paused",
      `${paused.status} ${paused.headers.get("retry-after")} ${paused.text}`);
await sql`select private.set_sync_paused(${BUSINESS}::uuid, false)`;
const resumed = await push(repA, kiosque);
check("resumed: the same upload is accepted, not a duplicate: the paused one wrote nothing",
      statuses(resumed).join() === "accepted", show(statuses(resumed)));

// ───────────────────────────── What rep A reads ─────────────────────────────

const tables = (await sql`
    select c.table_name from information_schema.columns c
    where c.table_schema = 'public' and c.column_name = 'server_seq' order by 1`).map((r) => r.table_name);
const costColumns = await sql`
    select c.table_name || '.' || c.column_name as name from information_schema.columns c
    where c.table_schema = 'public' and c.table_name in ${sql(tables)}
      and c.column_name ~ '(purchase|cost|marge|margin|supplier|fournisseur|achat|cmup)'`;
check(`no pilot table has a cost column (${tables.length} tables)`, costColumns.length === 0, show(costColumns));

const seen = {};
const unreadable = [];
for (const table of tables) {
    const read = await http(`/rest/v1/${table}?select=*&limit=1000`, { method: "GET", token: repA.token });
    if (read.status !== 200) unreadable.push(`${table} ${read.status}`);
    seen[table] = read.json ?? [];
}
check("rep A reads every pilot table through the API", unreadable.length === 0, unreadable.join(", "));
const repBRows = Object.entries(seen).flatMap(([table, rows]) =>
    rows.filter((r) => r.rep_id === repB.id || r.created_by === repB.id).map(() => table));
check("rep A reads no row of rep B's: not their bon, its lines, its stamp",
      repBRows.length === 0 && !seen.ventes.some((r) => r.id === id.venteB) && !seen.vente_items.some((r) => r.id === id.venteBLine)
          && !seen.trust_stamps.some((r) => r.subject_uuid === id.venteB),
      repBRows.join(", "));
// The same reads as the owner: rep B's rows are there, so what hid them from rep A is the access rules
const ownerSees = await Promise.all(["ventes", "vente_items", "trust_stamps"].map((table) =>
    http(`/rest/v1/${table}?select=*&rep_id=eq.${repB.id}`, { method: "GET", token: owner.token })));
check("the owner reads rep B's bon, its line and its stamp",
      ownerSees.map((r) => r.json?.length).join() === "1,1,1", ownerSees.map((r) => `${r.status} ${r.json?.length}`).join(", "));
const costKeys = Object.entries(seen).flatMap(([table, rows]) => rows.flatMap((r) => Object.keys(r))
    .filter((k) => /(purchase|cost|marge|margin|supplier|fournisseur|achat|cmup)/.test(k)).map((k) => `${table}.${k}`));
check("rep A reads the catalogue, and no purchase price or supplier in it",
      seen.products.length === 2 && costKeys.length === 0, show(costKeys));
check("rep A reads their own bon with its two lines, all clients (PD3), and no flags or conflicts",
      seen.ventes.some((r) => r.id === id.venteA) && seen.vente_items.filter((r) => r.vente_id === id.venteA).length === 2
          && seen.clients.length === 4 && seen.document_flags.length === 0 && seen.sync_conflicts.length === 0,
      `ventes ${seen.ventes.length}, clients ${seen.clients.length}, flags ${seen.document_flags.length}`);
const outsider = await http("/rest/v1/ventes?select=*", { method: "GET" });
check("no one signed in reads no sale", outsider.status !== 200 || outsider.json?.length === 0, `${outsider.status}`);
const ownerConflicts = await http("/rest/v1/sync_conflicts?select=reason,subject_uuid", { method: "GET", token: owner.token });
check("the owner reads the conflict rep A's changed bon made",
      ownerConflicts.json?.some?.((r) => r.subject_uuid === id.venteA && r.reason === "locked"), show(ownerConflicts.json));

// ───────────────────────────── The debts ─────────────────────────────

const debts = await http("/rest/v1/rpc/client_debts", { token: repA.token, body: { p_business: BUSINESS } });
const debtOf = (client) => Number(debts.json?.find?.((d) => d.client_id === client)?.balance);
// C1: 800 on credit at the dépôt + 600 by rep A - 100 and 300 paid - 120 and 120 returned
check("rep A reads every client's debt: C1 760, C2 400 (rep B's bon), C3 0, the new client 0",
      debts.status === 200 && debts.json.length === 4 && debtOf(id.c1) === 760 && debtOf(id.c2) === 400 && debtOf(id.c3) === 0,
      `${debts.status} ${show(debts.json)}`);
const last = Math.max(...(debts.json ?? []).map((d) => Number(d.server_seq)));
const after = await http("/rest/v1/rpc/client_debts", { token: repA.token, body: { p_business: BUSINESS, p_since_seq: last } });
check("asked again from the last number, nothing has changed", after.status === 200 && after.json?.length === 0, show(after.json));
const anonDebts = await http("/rest/v1/rpc/client_debts", { body: { p_business: BUSINESS } });
check("no one signed in reads no debt", anonDebts.status !== 200, `${anonDebts.status}`);

// ───────────────────────────── A stamp's time ─────────────────────────────

const stamps = await http(`/rest/v1/trust_stamps?select=kind,server_at,time_quality,time_badge&subject_uuid=eq.${id.venteA}`,
                          { method: "GET", token: repA.token });
const bonStamp = stamps.json?.[0];
// This computer's clock is not the server's: measured against the database, keeping the quickest of five asks
let offset = 0;
let quickest = Infinity;
for (let i = 0; i < 5; i++) {
    const t0 = Date.now();
    const [{ at }] = await sql`select extract(epoch from clock_timestamp()) * 1000 as at`;
    const t1 = Date.now();
    if (t1 - t0 < quickest) [quickest, offset] = [t1 - t0, Number(at) - (t0 + t1) / 2];
}
// In the server's clock the bon was at bonAt + offset; the server's figure is that, plus the time the upload took to
// arrive (at most the whole call), within the measure's own uncertainty
const late = Date.parse(bonStamp?.server_at) - (bonAt + offset);
const margin = quickest / 2 + 250;
check("rep A's bon has the server's exact time, two hours of uptime before the upload arrived, no badge",
      bonStamp?.time_quality === "exact" && bonStamp?.time_badge === false
          && late >= -margin && late <= repAUpload.doneAt - repAUpload.sentAt + margin,
      `${show(bonStamp)}: ${Math.round(late)} ms after the bon (this computer ${Math.round(-offset)} ms off the server)`);
console.log(`     (the server's time for the bon: ${Math.round(late)} ms after it, the upload's travel; this computer's clock is ${Math.round(-offset)} ms off the server's)`);

// ───────────────────────────── A burst ─────────────────────────────

// Rep B's phone calls as fast as it can: its 30 calls of the minute pass, the next waits
let burst = null;
let calls = 0;
while (calls < 40) {
    const answer = await push(repB, [{ kind: "nothing", doc: { row: { id: randomUUID() } } }]);
    calls++;
    if (answer.status !== 200) {
        burst = answer;
        break;
    }
}
const [{ admitted }] = await sql`select count(*)::int as admitted from private.sync_calls
                                 where device_id = ${repB.device} and at > now() - interval '1 minute'`;
const wait = Number(burst?.headers.get("retry-after"));
check("a burst from rep B's phone: 30 calls in the minute pass, the next is 429 with a Retry-After of at most a minute",
      burst?.status === 429 && admitted === 30 && wait >= 1 && wait <= 60 && burst.json?.scope === "device",
      `${burst?.status} after ${calls} calls, ${admitted} admitted, Retry-After ${wait}`);

// ───────────────────────────── The log ─────────────────────────────

const log = await sql`select documents, answers, duration_ms from private.sync_calls where business_id = ${BUSINESS}`;
check("every admitted call is logged with its counts and duration, never its content",
      log.length >= 35 && log.every((r) => r.answers && r.duration_ms >= 0) && log.some((r) => r.answers.accepted === 14),
      `${log.length} calls`);

await sql.end();
console.log(failures === 0 ? `all ${checks} checks ok` : `${failures} of ${checks} checks FAILED`);
process.exit(failures === 0 ? 0 : 1);
