package com.distrigo.app.ui.ventes

import com.distrigo.app.core.format.MoneyFormat
import com.distrigo.app.core.format.MoneyFormatter
import com.distrigo.app.data.model.Vente
import com.distrigo.app.data.model.VenteItem
import com.distrigo.app.testing.FrenchText
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the edit confirmation says saving an edited sale changes. */
class VenteEditEffectsTest {

    private val money = MoneyFormatter.plain(MoneyFormat.SPACES)

    private fun item(id: Int, productId: Int, name: String, qty: Double, unit: String = "carton") =
        VenteItem(id, productId, name, unit, qty, 100.0, qty * 100.0)

    private val original = Vente(
        id = 5, client_id = 1, client_name = "Ahmed", tournee_id = null, source = "depot", total = 800.0,
        montant_paye = 500.0, status = "delivered", note = null, created_at = null,
        items = listOf(item(1, 10, "Lait", 3.0), item(2, 20, "Huile", 5.0))
    )

    private fun line(productId: Int, name: String, qty: Double, unit: String = "carton") = EditedLine(productId, name, unit, qty)

    @Test fun nothingChangedAsksNothing() = assertEquals(
        emptyList<String>(),
        FrenchText.write(venteEditEffects(original, listOf(line(10, "Lait", 3.0), line(20, "Huile", 5.0)), 800.0, 500.0, 0.0, money))
    )

    @Test fun moreLessAddedRemovedAndThePaymentLowered() = assertEquals(
        listOf(
            "« Lait » : 3 → 5, 2 cartons de plus sortiront du stock dépôt.",
            "« Huile » retiré : 5 cartons seront remis dans le stock dépôt.",
            "« Sucre » ajouté : 1 pièce sortira du stock dépôt.",
            "Total : 800,00 DA → 600,00 DA.",
            "Paiement : 500,00 DA → 200,00 DA — 300,00 DA encaissés seront effacés.",
            "Solde : ce que doit le client « Ahmed » augmentera de 100,00 DA."
        ),
        FrenchText.write(venteEditEffects(original, listOf(line(10, "Lait", 5.0), line(30, "Sucre", 1.0, "pièce")), 600.0, 200.0, 0.0, money))
    )

    @Test fun onlyThePaymentRaised() = assertEquals(
        listOf(
            "Paiement : 500,00 DA → 800,00 DA encaissés.",
            "Solde : ce que doit le client « Ahmed » baissera de 300,00 DA."
        ),
        FrenchText.write(venteEditEffects(original, listOf(line(10, "Lait", 3.0), line(20, "Huile", 5.0)), 800.0, 800.0, 0.0, money))
    )

    @Test fun fewerSoldGoesBack() = assertEquals(
        "« Huile » : 5 → 4.5, 0.5 carton sera remis dans le stock dépôt.",
        FrenchText.write(venteEditEffects(original, listOf(line(10, "Lait", 3.0), line(20, "Huile", 4.5)), 750.0, 500.0, 0.0, money))[0]
    )

    /** The amounts follow the business's format. */
    @Test fun inTheChosenFormat() = assertEquals(
        "Total : 1.800,00 DA → 1.600,00 DA.",
        FrenchText.write(venteEditEffects(
            original.copy(total = 1800.0), listOf(line(10, "Lait", 3.0), line(20, "Huile", 5.0)), 1600.0, 500.0, 0.0,
            MoneyFormatter.plain(MoneyFormat.DOTS)
        ))[0]
    )

    /** 10 % off the same lines: the remise, the total to pay and the solde all say so (docs/remise_plan.md). */
    @Test fun aRemiseAddedOnAnEdit() = assertEquals(
        listOf(
            "Remise : 0,00 DA → 80,00 DA.",
            "Total : 800,00 DA → 720,00 DA.",
            "Solde : ce que doit le client « Ahmed » baissera de 80,00 DA."
        ),
        FrenchText.write(venteEditEffects(original, listOf(line(10, "Lait", 3.0), line(20, "Huile", 5.0)), 720.0, 500.0, 80.0, money))
    )

    /** The same remise, kept: nothing to ask. */
    @Test fun anUnchangedRemiseAsksNothing() = assertEquals(
        emptyList<String>(),
        FrenchText.write(venteEditEffects(
            original.copy(total = 720.0, remise = 80.0, remise_pct = 10.0), listOf(line(10, "Lait", 3.0), line(20, "Huile", 5.0)), 720.0, 500.0, 80.0, money
        ))
    )
}
