# Product grid in the pickers

**Status:** plan approved by the owner on 2026-12-05, with G-D1–G-D5 below. Built in phases G1–G3; each phase stops for the
owner's OK before the next. G1, G2 and G3 done 2026-12-05 (G2 also fixed the long press on Produits' grid cards; G3 made
the switch the « Filtres » chip's height wherever it is, owner's request). §5 settled 2026-12-05: on the four pickers the
switch sits in the search box beside the scanner (choice B); Produits and Stock Camion keep it beside « Filtres ». In 1.0.4.

Paths are relative to `app/src/main/java/com/distrigo/app/`.

## 1. What it is

The grid view Produits already has, in the product pickers of the forms: Ventes (dépôt), Tournée ventes, Achats and
Chargements. Each picker gets the list / grid switch; Paramètres › Préférences gets « Vue par défaut des produits »
(Liste or Grille), the view every product list opens in.

Reused, not rebuilt: the card is `ProductGridCard` and the switch is the one in Produits' controls row
(`ui/products/ProductsScreen.kt`).

## 2. Where the grid was before

- Produits: `ProductGridCard` in a two-column grid, switched in `ProductListControls`; `ProductViewModel.isGridView`,
  in memory only, so Produits always opened in list.
- Plus › Stock Camion (`ui/tournees/StockCamionScreen.kt`): the same switch and card, camion stock;
  `ProductViewModel.camionGridView`, also opening in list.
- The four pickers each drew their own row inline: `ui/navigation/VenteFormNavGraph.kt`,
  `TourneeVenteFormNavGraph.kt`, `PurchaseFormNavGraph.kt`, `ChargementNavHost.kt`.

## 3. Decisions (owner, 2026-12-05)

| # | Decision |
|---|---|
| G-D1 | Chargements gets the grid too. |
| G-D2 | « Vue par défaut des produits » is this phone's, like « Langue »: kept in the phone's preferences, not in the database, and not in a backup. |
| G-D3 | It covers the four pickers, Produits and Stock Camion. |
| G-D4 | A picker's switch changes the view for the current document only (kept when going to Ma sélection and back); the next sale, bon or chargement opens in the default again. On Produits and Stock Camion the switch holds until the setting changes, which applies at once. |
| G-D5 | Tapping a grid card adds the product, as its + does. Once it is in the cart only the ✓ removes it, so a stray tap never drops a line whose quantity was set. |

## 4. Phases

**G1 — shared pieces and the setting.**
- `ListGridToggle` (`ui/common/ProductFilterControls.kt`): the switch, out of `ProductListControls`, same look.
- `ProductGridCard` gains optional inputs, each defaulting to what Produits and Stock Camion show today: the price (or
  none), the stock lines, « in the cart » (blue border), an action on the photo's bottom corner, and whether a tap
  does anything.
- `data/display/ProductViewStore.kt`: the per-phone default. `ProductViewModel` opens Produits and Stock Camion in it
  and follows a change at once.
- Paramètres › Préférences › « Vue par défaut des produits », after « Langue »: a Liste / Grille dialog.

**G2 — Ventes (dépôt) and Tournée ventes.** The switch in the count row, `[N produits] … [≡|⊞] [Filtres]` (moved beside
the scanner by §5's choice B). The card:
the sale price; dépôt sale « Dépôt » and « Camion » stock as the list shows them, « Rupture » in red and a grey + when
strict stock leaves the dépôt none; tournée sale, camion stock. Adding follows the list's rules.

**G3 — Achats and Chargements.** Achats: the purchase price, the stock red below the minimum with the « ! », the line
priced at the supplier's last price as now. Chargements: « Dépôt » and « Camion », no price (with choice B, the switch
beside the scanner and no count row).

Each phase: screenshots in French and Arabic, the tests, commit and push. No database change.

## 5. Risk, and the owner's choice

On a 360 dp phone (the M34) the Achats row holds the count, « Filtres » and « Nouveau produit »; the switch squeezed it,
and in French the count shrank to « … » (G3's screenshots). The owner chose B (2026-12-05): on all four pickers the switch
is in the search box beside the scanner (`PickerViewSwitch`, the pickers' « Filtres » height), and the count row is as it
was before the grid. Produits and Stock Camion keep the switch beside « Filtres », at its height.
