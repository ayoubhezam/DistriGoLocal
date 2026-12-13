// The size of one upload (docs/p2_plan.md §3.3). These are the app's contract: P4 splits its uploads so that none
// passes them, so they change only with a build. The rates (§3.4) are in private.sync_limits, which the owner changes
// from Studio; a document's lines (300) are counted by private.push_document.

/** A call's body, at most: 512 KB. */
export const MAX_BODY_BYTES = 512 * 1024;

/** Documents in one call, at most. */
export const MAX_DOCUMENTS = 50;

/**
 * The request's body, read up to `cap` bytes. Null as soon as it passes them, or says it will (Content-Length):
 * the rest is never read.
 */
export async function readCapped(request: Request, cap: number = MAX_BODY_BYTES): Promise<Uint8Array | null> {
    const declared = request.headers.get("content-length");
    if (declared !== null && Number(declared) > cap) {
        await request.body?.cancel().catch(() => {});
        return null;
    }
    if (request.body === null) return new Uint8Array(0);
    const reader = request.body.getReader();
    const chunks: Uint8Array[] = [];
    let size = 0;
    for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        size += value.byteLength;
        if (size > cap) {
            await reader.cancel().catch(() => {});
            return null;
        }
        chunks.push(value);
    }
    const body = new Uint8Array(size);
    let at = 0;
    for (const chunk of chunks) {
        body.set(chunk, at);
        at += chunk.byteLength;
    }
    return body;
}
