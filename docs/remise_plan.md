# Remise — a discount on the whole bon

**Status:** plan approved by the owner on 2026-12-04, with D1–D7 below. Built in phases R1–R5 (all five done); each phase stops for
the owner's OK before the next. Not built: the Timbre and the switch forbidding remises to reps (see §8).

Paths are relative to `app/src/main/java/com/distrigo/app/`.

## 1. What it is

A remise on the whole document, typed as an amount in DA or as a percentage:

1. Ventes (dépôt) and Tournée ventes first.
2. Then Achats, the remise spread over the lines' cost so the purchase price and the margin stay right.
3. A client return from a discounted vente refunds the discounted value.

## 2. Decisions (owner, 2026-12-04)

| # | Decision |
|---|---|
| D1 | The header `total` is the amount due **after** the remise (net). The remise is stored beside it; the gross is `total + remise`. |
| D2 | Arabic: Remise « تخفيض », Total après remise « المجموع بعد التخفيض », Net à payer « الصافي للدفع » (glossary). |
| D3 | Until the Timbre exists the block shows Total / − Remise / Net à payer; with no remise, the single « Total » row as today. |
| D4 | The switch forbidding remises to reps comes later, with roles. A maximum % is built now, for everyone. |
| D5 | Achats: the net cost goes to the CMUP / last price, the margin, the stock value and the price shown in « Historique des prix ». **Amended 2026-12-05:** the suggested purchase price (the next bon's line, the form's price chips, the `price_history` table) is the supplier's line price before the remise, so a remise the supplier gives again is not counted twice; « Historique des prix » shows « Avant remise : 110,00 DA » under a discounted purchase. |
| D6 | The « Lignes de vente » export gets a « Net (DA) » column: each line's share after the remise. |
| D7 | (2026-12-05) « Remise maximale » applies to sales only, « Sans limite » by default: a supplier's remise is not a rep's choice. |

## 3. Why `total` is the net (D1)

About 25 queries and screens read the header `total` and are right as they are once it is the amount due: client and
supplier balances, `reste` and the payment allocation (REP-02), debts by age, tournée totals, the Dashboard, the
sales and Bénéfice reports (sales from the header, cost from the lines: the margin is net), commissions, and deleting a
bon (there is no « annulation » status: a bon goes to the bin and the balance is recomputed). The work is where the
**lines** are read: per-product figures, returns, and the Achats cost.

## 4. Database

Two migrations, one per phase: version bumped before compiling, new columns last, a `MigrationTest` step each. Old rows
get a remise of 0: no figure changes.

| Table | New columns | Version |
|---|---|---|
| `ventes` | `remise` REAL NOT NULL DEFAULT 0 (the DA taken off), `remise_pct` REAL NULL (the % when typed as %) | 71 (R1) |
| `vente_drafts`, `tournee_vente_drafts` | `remise_input` TEXT NOT NULL DEFAULT '' (raw text, as `montant_paye`), `remise_is_pct` INTEGER NOT NULL DEFAULT 0 | 71 (R1) |
| `business_settings` | `remise_max_pct` REAL NULL (null: no maximum) | 71 (R1) |
| `purchase_orders` | `remise`, `remise_pct` | 72 (R5) |
| `purchase_drafts` | `remise_input`, `remise_is_pct` | 72 (R5) |

No column on the lines: a line's share of the remise is computed when needed, in proportion to its total, the last
centime placed so the shares add up exactly to the bon's remise (`Remise.spread`). Change tracking needs nothing: its
triggers cover new columns on their own (`ChangeTracking.kt`).

## 5. Rules (`data/model/Remise.kt`, JVM-tested)

- Typed in DA or in %. A % becomes an amount: gross × % rounded to the centime. Net = gross − remise.
- 0 ≤ remise ≤ gross; a % between 0 and 100; at most `remise_max_pct` when set. The form says so on the field (R2);
  the repository refuses again on save, as the stock rule's two layers (`StockPolicy` / `DepotStockGuard`).
- Editing a bon: a % remise follows the new lines; a DA remise stays, refused if more than the new gross.

## 6. Where it must count

| Where | What changes | Phase |
|---|---|---|
| `data/ProductRepository.kt` `createVente` / `updateVente` | Take the remise, check it, store `total` = net, `remise`, `remise_pct` | R1 |
| `data/local/dao/VenteDao.kt` `updateVenteFields` | Writes the remise too | R1 |
| `data/model` Vente | Carries the remise and the gross | R1 |
| Totals block (`ui/common`, shared) | Total / Remise field (DA \| %) / − Remise / Net à payer, under the product list, above « Montant payé »; « Tout réglé », reste and avance on the net; room for a Timbre line, not built | R2 |
| `ui/ventes/VenteFormScreen.kt`, `ui/tournees/TourneeVenteFormScreen.kt` and their session ViewModels | The block; edit mode loads the remise. The form graphs stay as they are (CLAUDE.md) | R2 |
| Drafts (`VenteDraftRepository`, `TourneeVenteDraftRepository`) and fingerprints (`VenteFingerprint`, `DraftFingerprint`) | Save and restore the remise; fingerprinted only when set, so older drafts keep their hash | R2 |
| `ui/components/ReceiptData.kt` → printer (`data/print`), PDF (`ReceiptPdfGenerator`), WhatsApp (`ShareOptionsSheet`) | Total, Remise (x %), Net à payer; amount in words on the net; the print settings' sample | R3 |
| Vente detail (dépôt and tournée) | The block | R3 |
| `data/repository/RetourClientRepository.kt`, `ui/retours/NewRetourViewModel.kt` | Refund = the sale line's net share × quantity returned ÷ quantity sold; returning everything refunds the net exactly | R4 |
| `data/local/dao/ReportDao.kt` Produits report | Line totals × net / gross: revenue and margin per product net | R4 |
| Ventes report | « Remises accordées » | R4 |
| `data/export/ExportDatasets.kt` | Ventes: « Total brut », « Remise », « Remise (%) » before « Total (DA) » (still the amount due); Lignes de vente: « Net (DA) » (D6) | R4 (Achats: R5) |
| Paramètres | « Remise maximale (%) », empty by default | R4 |
| Achats: `createPurchaseOrder` / `updatePurchaseOrder` / `receivePurchaseOrder`, form, drafts, bon detail, receipt, export | Lines keep the supplier's prices; each line's net cost (its net share ÷ quantity) goes to the price history (D5), CMUP / last price at receipt (FIN-04), `cost_before` / `cost_after` and the stock movement value | R5 |
| `data/local/dao/PriceMovementDao.kt` (the product's « Historique des prix ») | A purchase's unit price after the bon's remise, in proportion (D5) | R5 |

Unchanged: stock quantities and the dépôt guard. A sale's stock movement keeps the line price (the remise is on the
bon, not the product); purchase movements value the stock at its net cost (R5). Supplier returns take the product's
cost, so they follow the net cost without a change.

## 7. Order of work

1. **R1** — `Remise` model; database v71; vente repository (dépôt and tournée); JVM tests of the rules, `MigrationTest`
   70→71 on the emulator.
2. **R2** — the totals block in both vente forms, edit mode, drafts and fingerprints; French and Arabic strings;
   screenshots in both languages.
3. **R3** — receipt, PDF, WhatsApp; vente details.
4. **R4** — returns refund; Produits report; « Remises accordées »; Ventes and Lignes de vente export; « Remise
   maximale (%) » in Paramètres.
5. **R5** — Achats: database v72, repository (net-cost spread, price history, CMUP), form, drafts, bon detail, receipt,
   export.

## 8. Later

- **Timbre** (cash payments only, computed after the remise): a line between the remise and « Net à payer »; then
  « Total après remise » (« المجموع بعد التخفيض ») shows too (D3).
- **Reps:** a manager's switch forbidding remises to reps, with the roles of `docs/sync_plan.md`. It plugs into the same
  check as the maximum %.
