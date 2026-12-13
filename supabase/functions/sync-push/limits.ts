// The size of one upload (docs/p2_plan.md §3.3). These are the app's contract: P4 splits its uploads so that none
// passes them, so they change only with a build. The rates (§3.4) are in private.sync_limits, which the owner changes
// from Studio; a document's lines (300) are counted by private.push_document.

/** A call's body, at most: 512 KB. */
export const MAX_BODY_BYTES = 512 * 1024;

/** Documents in one call, at most. */
export const MAX_DOCUMENTS = 50;

/**
 * How much of a body over the cap is read, and dropped, so that its 413 reaches the phone. Supabase's runtime sends
 * no answer until the request has been read to its end: a body cancelled half way got none, only the platform's 503
 * after 150 s (seen on staging, P2.7). Past this the body is cancelled all the same: that phone gets the 503, which it
 * retries with backoff, and a worker is not kept reading.
 */
export const MAX_DRAINED_BYTES = 4 * 1024 * 1024;

/**
 * The request's body, read up to `cap` bytes; null when it passes them, or says it will (Content-Length). Nothing past
 * the cap is kept: the rest is read and dropped, up to `drain` bytes in all, then cancelled (at once when it says it
 * is longer than that).
 */
export async function readCapped(
    request: Request,
    cap: number = MAX_BODY_BYTES,
    drain: number = MAX_DRAINED_BYTES,
): Promise<Uint8Array | null> {
    if (request.body === null) return new Uint8Array(0);
    const declared = request.headers.get("content-length");
    if (declared !== null && Number(declared) > drain) {
        void request.body.cancel().catch(() => {});
        return null;
    }
    let over = declared !== null && Number(declared) > cap;
    const reader = request.body.getReader();
    const chunks: Uint8Array[] = [];
    let size = 0;
    for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        size += value.byteLength;
        if (size > cap) over = true;
        if (size > drain) {
            void reader.cancel().catch(() => {});
            return null;
        }
        if (!over) chunks.push(value);
    }
    if (over) return null;
    const body = new Uint8Array(size);
    let at = 0;
    for (const chunk of chunks) {
        body.set(chunk, at);
        at += chunk.byteLength;
    }
    return body;
}
