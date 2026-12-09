package com.distrigo.app.data.local.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The migration policy the app ships with: every registered path migrates, only a pre-32 install
 * is recreated, and anything else fails without touching the file.
 *
 * These run on a real device, next to the app's own database. Every test works on [TEST_DB] and
 * nothing here opens `distrigo` or calls `AppDatabase.getDatabase`.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    @Before
    fun startClean() {
        assertNotEquals("distrigo", TEST_DB)
        deleteTestDatabase()
    }

    /** `deleteDatabase` removes the -wal, -shm and -journal files, but not the lock file Room adds. */
    @After
    fun deleteTestDatabase() {
        context.deleteDatabase(TEST_DB)
        File(context.getDatabasePath(TEST_DB).path + ".lck").delete()
    }

    /**
     * Each migration, run alone from its own version, produces exactly the schema Room exported for
     * the next one.
     *
     * 32 was never exported, so its database is rebuilt as 33 without `purchase_drafts`, the one
     * table MIGRATION_32_33 adds.
     */
    @Test
    fun eachMigrationProducesTheExportedSchema() {
        for (migration in ALL_MIGRATIONS) {
            if (migration.startVersion == 32) {
                helper.createDatabase(TEST_DB, 33).apply {
                    execSQL("DROP TABLE `purchase_drafts`")
                    version = 32
                    close()
                }
            } else {
                helper.createDatabase(TEST_DB, migration.startVersion).close()
            }
            helper.runMigrationsAndValidate(TEST_DB, migration.endVersion, true, migration).close()
        }
    }

    /**
     * The app's own builder takes a v33 database with a ledger in it to the latest version, keeps the
     * ledger, and leaves every row with its own UUID.
     */
    @Test
    fun appBuilderMigrates33ToLatestAndKeepsData() {
        helper.createDatabase(TEST_DB, 33).apply {
            insertLedgerAtVersion33()
            close()
        }

        val db = openWithAppPolicy()
        try {
            val sql = db.openHelper.writableDatabase
            assertEquals(LATEST_VERSION, sql.version)
            assertEquals(TEST_DEVICE, sql.text("SELECT value FROM app_meta WHERE key = 'device_id'"))
            // Rows from before device tracking keep an unknown origin.
            assertEquals(0, sql.count("clients", "origin_device_id IS NOT NULL"))
            // Documents from before numbering keep their id as their number; counting starts after it.
            assertEquals("1", sql.text("SELECT numero FROM ventes WHERE id = 1"))
            assertEquals("1", sql.text("SELECT value FROM app_meta WHERE key = 'numbering.ventes'"))

            for ((table, expected) in EXPECTED_ROW_COUNTS) {
                assertDistinctV4Uuids(sql, table, expected)
                assertEquals("unstamped rows in $table", 0, sql.count(table, "updated_at <= 0"))
                assertEquals("rows without created_at in $table", 0, sql.count(table, "created_at = ''"))
            }
            assertEquals(39, UpdatedAtTriggers.trackedTables(sql).size)  // 62 added commission_periods, 64 quartiers
            for (table in UpdatedAtTriggers.trackedTables(sql)) {
                assertTrue(table, storedTriggerSql(sql, UpdatedAtTriggers.triggerName(table)) != null)
            }
            assertEquals(12.5, sql.double("SELECT stock FROM products WHERE id = 1"), 0.0)

            // MIGRATION_40_41 recomputes both balances, so the wrong values stored at v33 are gone.
            // Client: sales 1000 - paid 400 - payment 100 - return 50.
            assertEquals(450.0, sql.double("SELECT balance FROM clients WHERE id = 1"), 0.001)
            // Supplier: opening 200 + orders 5000 - paid 1000 - payment 500 - return 300.
            assertEquals(3400.0, sql.double("SELECT balance FROM suppliers WHERE id = 1"), 0.001)
        } finally {
            db.close()
        }
    }

    /** A pre-32 install has no migration path, and is recreated empty as it always was. */
    @Test
    fun appBuilderRecreatesPre32Database() {
        context.openOrCreateDatabase(TEST_DB, Context.MODE_PRIVATE, null).apply {
            execSQL("CREATE TABLE clients (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL)")
            execSQL("INSERT INTO clients (name) VALUES ('Épicerie El Amel')")
            version = 31
            close()
        }

        val db = openWithAppPolicy()
        try {
            val sql = db.openHelper.writableDatabase
            assertEquals(LATEST_VERSION, sql.version)
            assertEquals(0, sql.count("clients"))
        } finally {
            db.close()
        }
    }

    /**
     * A version with no registered path now fails on open and keeps the file as it was. The old
     * unconditional fallback deleted the data here instead.
     *
     * A downgrade is the case that can be built without breaking the migration list: an older
     * build installed over a newer database.
     */
    @Test
    fun appBuilderRefusesUnknownVersionAndKeepsData() {
        helper.createDatabase(TEST_DB, LATEST_VERSION).apply {
            execSQL(
                "INSERT INTO clients (id, name, balance, customer_type) " +
                    "VALUES (1, 'Supérette Nour', 0.0, 'retail')"
            )
            version = LATEST_VERSION + 1
            close()
        }

        val db = openWithAppPolicy()
        try {
            db.openHelper.writableDatabase
            fail("Opening a database newer than the app should throw")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("was required but not found"))
        } finally {
            db.close()
        }

        SQLiteDatabase.openDatabase(
            context.getDatabasePath(TEST_DB).path, null, SQLiteDatabase.OPEN_READONLY
        ).use { raw ->
            assertEquals(LATEST_VERSION + 1, raw.version)
            raw.rawQuery("SELECT name FROM clients WHERE id = 1", null).use { c ->
                assertTrue("client row survived", c.moveToFirst())
                assertEquals("Supérette Nour", c.getString(0))
            }
        }
    }

    /**
     * 42 -> 43 gives each existing row of every business table its own well-formed v4 UUID, and
     * leaves the draft tables without one.
     */
    @Test
    fun migration42To43GivesEveryRowItsOwnUuid() {
        helper.createDatabase(TEST_DB, 42).apply {
            val now = "2026-09-01T09:30:00Z"
            for (i in 1..3) {
                execSQL("INSERT INTO clients (name, balance, customer_type) VALUES ('Client $i', 0.0, 'retail')")
                execSQL(
                    "INSERT INTO ventes (client_id, source, total, montant_paye, status, created_at) " +
                        "VALUES ($i, 'depot', 100.0, 0.0, 'delivered', '$now')"
                )
                execSQL("INSERT INTO policy_tiers (policy_id, min_threshold, tier_order) VALUES (1, ${i * 1000}, $i)")
            }
            for (i in 1..50) {
                execSQL(
                    "INSERT INTO stock_movements (product_id, product_name, type, direction, quantity, " +
                        "emplacement, source_label, source_type, source_id, total_value, created_at) " +
                        "VALUES (1, 'Lait Candia 1L', 'vente', 'sortie', 1.0, 'depot', 'Client', 'vente', $i, 100.0, '$now')"
                )
            }
            execSQL(
                "INSERT INTO vente_drafts (items_json, note, montant_paye, user_name, item_count, total, " +
                    "last_step, created_at, updated_at) VALUES ('[]', '', '', '', 0, 0.0, 'client', '$now', '$now')"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 43, true, MIGRATION_42_43)
        try {
            assertDistinctV4Uuids(sql, "clients", 3)
            assertDistinctV4Uuids(sql, "ventes", 3)
            assertDistinctV4Uuids(sql, "policy_tiers", 3)
            assertDistinctV4Uuids(sql, "stock_movements", 50)

            val uuidTables = sql.tablesWithColumn("uuid")
            assertEquals(35, uuidTables.size)
            for (draft in listOf("purchase_drafts", "vente_drafts", "tournee_vente_drafts", "chargement_drafts")) {
                assertTrue("$draft has no uuid", draft !in uuidTables)
            }
            // The other tables are empty here; this still catches a row left holding the '' default.
            for (table in uuidTables) {
                assertDistinctV4Uuids(sql, table, sql.count(table))
            }
        } finally {
            sql.close()
        }
    }

    /**
     * 43 -> 44 stamps every existing row as of the upgrade, gives lines their document's creation
     * time, and marks the creation time nothing recorded as unknown.
     */
    @Test
    fun migration43To44StampsRowsAndBackfillsCreatedAt() {
        helper.createDatabase(TEST_DB, 43).apply {
            execSQL(
                "INSERT INTO clients (id, name, balance, customer_type, uuid) " +
                    "VALUES (1, 'Épicerie El Amel', 0.0, 'retail', '00000000-0000-4000-8000-000000000001')"
            )
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at, uuid) " +
                    "VALUES (7, 1, 'depot', 220.0, 0.0, 'delivered', '2026-08-14T10:05:00Z', " +
                    "'00000000-0000-4000-8000-000000000002')"
            )
            execSQL(
                "INSERT INTO vente_items (vente_id, product_id, product_name, unit_type, quantity, unit_price, total_price, uuid) " +
                    "VALUES (7, 1, 'Lait Candia 1L', 'pièce', 2.0, 110.0, 220.0, '00000000-0000-4000-8000-000000000003')"
            )
            // A line whose vente is gone
            execSQL(
                "INSERT INTO vente_items (vente_id, product_id, product_name, unit_type, quantity, unit_price, total_price, uuid) " +
                    "VALUES (99, 1, 'Lait Candia 1L', 'pièce', 1.0, 110.0, 110.0, '00000000-0000-4000-8000-000000000004')"
            )
            execSQL(
                "INSERT INTO inventory_sessions (id, status, started_at, uuid) " +
                    "VALUES (1, 'completed', '2026-07-01T08:00:00Z', '00000000-0000-4000-8000-000000000005')"
            )
            close()
        }

        val before = System.currentTimeMillis()
        val sql = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)
        val after = System.currentTimeMillis()
        try {
            val stamps = listOf("clients", "ventes", "vente_items", "inventory_sessions").flatMap { table ->
                sql.query("SELECT updated_at FROM `$table`").use { c ->
                    buildList { while (c.moveToNext()) add(c.getLong(0)) }
                }
            }
            assertEquals(5, stamps.size)
            assertEquals("one stamp for the whole upgrade", 1, stamps.toSet().size)
            assertTrue(stamps.first() in before..after)

            assertEquals("2026-08-14T10:05:00Z", sql.text("SELECT created_at FROM vente_items WHERE vente_id = 7"))
            assertEquals(UNKNOWN_CREATED_AT, sql.text("SELECT created_at FROM vente_items WHERE vente_id = 99"))
            assertEquals("2026-07-01T08:00:00Z", sql.text("SELECT created_at FROM inventory_sessions WHERE id = 1"))
            assertEquals(UNKNOWN_CREATED_AT, sql.text("SELECT created_at FROM clients WHERE id = 1"))
            // Tables that already had created_at keep it
            assertEquals("2026-08-14T10:05:00Z", sql.text("SELECT created_at FROM ventes WHERE id = 7"))
        } finally {
            sql.close()
        }
    }

    /** 44 -> 45 leaves every master row live and starts with no tombstones. */
    @Test
    fun migration44To45AddsDeletedAtAndTombstones() {
        helper.createDatabase(TEST_DB, 44).apply {
            execSQL(
                "INSERT INTO clients (id, name, balance, customer_type, uuid, created_at, updated_at) " +
                    "VALUES (1, 'Épicerie El Amel', 0.0, 'retail', '00000000-0000-4000-8000-000000000001', " +
                    "'1970-01-01T00:00:00Z', 1000)"
            )
            execSQL(
                "INSERT INTO products (id, name, selling_price, purchase_price, stock, min_stock, unit_type, " +
                    "packages, pack_size, has_expiry, camion_stock, uuid, created_at, updated_at) " +
                    "VALUES (1, 'Lait Candia 1L', 110.0, 95.0, 12.0, 10, 'pièce', 0, 12, 0, 0.0, " +
                    "'00000000-0000-4000-8000-000000000002', '1970-01-01T00:00:00Z', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 45, true, MIGRATION_44_45)
        try {
            assertEquals(0, sql.count("clients", "deleted_at IS NOT NULL"))
            assertEquals(1, sql.count("clients", "deleted_at IS NULL"))
            assertEquals(1, sql.count("products", "deleted_at IS NULL"))
            // updated_at is untouched by adding a column
            assertEquals(1, sql.count("clients", "updated_at = 1000"))
            assertEquals(0, sql.count("tombstones"))
        } finally {
            sql.close()
        }
    }

    /** 45 -> 46 starts every standalone row at version 1 and gives lines none. */
    @Test
    fun migration45To46StartsVersionsAtOne() {
        helper.createDatabase(TEST_DB, 45).apply {
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at, uuid, updated_at) " +
                    "VALUES (7, 1, 'depot', 220.0, 0.0, 'delivered', '2026-08-14T10:05:00Z', " +
                    "'00000000-0000-4000-8000-000000000002', 1000)"
            )
            execSQL(
                "INSERT INTO vente_items (vente_id, product_id, product_name, unit_type, quantity, unit_price, " +
                    "total_price, uuid, created_at, updated_at) VALUES (7, 1, 'Lait Candia 1L', 'pièce', 2.0, 110.0, " +
                    "220.0, '00000000-0000-4000-8000-000000000003', '2026-08-14T10:05:00Z', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)
        try {
            assertEquals(1, sql.count("ventes", "version = 1 AND updated_at = 1000"))
            assertEquals(24, UpdatedAtTriggers.trackedTables(sql).count { "version" in UpdatedAtTriggers.columns(sql, it) })
            assertTrue("version" !in UpdatedAtTriggers.columns(sql, "vente_items"))
        } finally {
            sql.close()
        }
    }

    /**
     * 46 -> 47 records stock its movements do not explain as "Reprise du stock" adjustments — the
     * camion's share at the camion, the rest at the dépôt — so the ledger says what the columns said,
     * and leaves a product whose stock already came from movements alone.
     */
    @Test
    fun migration46To47RecordsUnexplainedStock() {
        helper.createDatabase(TEST_DB, 46).apply {
            fun product(id: Int, stock: Double, camion: Double) = execSQL(
                "INSERT INTO products (id, name, selling_price, purchase_price, stock, min_stock, unit_type, packages, " +
                    "pack_size, has_expiry, camion_stock, uuid, created_at, updated_at) VALUES ($id, 'P$id', 110.0, " +
                    "95.0, $stock, 0, 'pièce', 0, 0, 0, $camion, 'u-product-$id', '$UNKNOWN_CREATED_AT', 1000)"
            )
            fun movement(productId: Int, direction: String, quantity: Double, emplacement: String) = execSQL(
                "INSERT INTO stock_movements (product_id, product_name, type, direction, quantity, emplacement, " +
                    "source_label, source_type, source_id, total_value, created_at, uuid, updated_at) VALUES " +
                    "($productId, 'P$productId', 'vente', '$direction', $quantity, '$emplacement', 'x', 'vente', 1, 0.0, " +
                    "'2026-09-01T10:00:00Z', 'u-m-$productId-$direction-$emplacement', 1000)"
            )
            // Stock and a camion share with nothing behind them
            product(1, stock = 10.0, camion = 3.0)
            // Stock that came from a purchase
            product(2, stock = 5.0, camion = 0.0)
            movement(2, "entree", 5.0, "depot")
            // A camion sale of stock that a chargement brought: consistent once transfers count
            product(3, stock = -2.0, camion = 0.0)
            movement(3, "sortie", 2.0, "camion")
            execSQL(
                "INSERT INTO chargement_items (chargement_id, product_id, quantity, direction, product_name, unit_type, " +
                    "uuid, created_at, updated_at) VALUES (1, 3, 2.0, 'vers_camion', 'P3', 'pièce', 'u-ci', " +
                    "'2026-09-01T09:00:00Z', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 47, true, MIGRATION_46_47)
        try {
            val adjustments = sql.query(
                "SELECT product_id, direction, quantity, emplacement FROM stock_movements " +
                    "WHERE source_label = 'Reprise du stock' ORDER BY product_id, emplacement"
            ).use { c ->
                buildList { while (c.moveToNext()) add(listOf(c.getInt(0), c.getString(1), c.getDouble(2), c.getString(3))) }
            }
            assertEquals(listOf(listOf(1, "entree", 3.0, "camion"), listOf(1, "entree", 7.0, "depot")), adjustments)

            // The columns are unchanged, and now equal their ledger.
            for ((id, stock, camion) in listOf(Triple(1, 10.0, 3.0), Triple(2, 5.0, 0.0), Triple(3, -2.0, 0.0))) {
                assertEquals(stock, sql.double("SELECT stock FROM products WHERE id = $id"), 0.0)
                assertEquals(camion, sql.double("SELECT camion_stock FROM products WHERE id = $id"), 0.0)
                assertEquals(stock, sql.double("SELECT ${StockLedgerTriggers.totalSql(id.toString())}"), 0.0)
                assertEquals(camion, sql.double("SELECT ${StockLedgerTriggers.camionSql(id.toString())}"), 0.0)
            }
            assertEquals(2, sql.count("stock_movements", "source_label = 'Reprise du stock' AND length(uuid) = 36"))
        } finally {
            sql.close()
        }
    }

    /** 47 -> 48 adds an empty app_meta and unknown origins, and changes no existing value. */
    @Test
    fun migration47To48AddsDeviceTracking() {
        helper.createDatabase(TEST_DB, 47).apply {
            execSQL(
                "INSERT INTO clients (id, name, balance, customer_type, uuid, created_at, updated_at, version) " +
                    "VALUES (1, 'Épicerie El Amel', 0.0, 'retail', 'u-client', '$UNKNOWN_CREATED_AT', 1000, 3)"
            )
            execSQL(
                "INSERT INTO tombstones (table_name, row_uuid, deleted_at) VALUES ('ventes', 'u-vente', 2000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 48, true, MIGRATION_47_48)
        try {
            assertEquals(0, sql.count("app_meta"))
            assertEquals(1, sql.count("clients", "origin_device_id IS NULL AND updated_at = 1000 AND version = 3"))
            assertEquals(1, sql.count("tombstones", "device_id IS NULL AND deleted_at = 2000"))
        } finally {
            sql.close()
        }
    }

    /** 48 -> 49 gives every existing document its id as its number. */
    @Test
    fun migration48To49KeepsOldNumbers() {
        helper.createDatabase(TEST_DB, 48).apply {
            insertDocumentsAtVersion48()
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 49, true, MIGRATION_48_49)
        try {
            assertEquals(listOf("3", "7"), sql.texts("SELECT numero FROM ventes ORDER BY id"))
            assertEquals(listOf("2"), sql.texts("SELECT numero FROM purchase_orders"))
            assertEquals(listOf("4"), sql.texts("SELECT numero FROM retour_client"))
            assertEquals(listOf("5"), sql.texts("SELECT numero FROM retour_fournisseur"))
            assertEquals(0, sql.count("app_meta"))
        } finally {
            sql.close()
        }
    }

    /**
     * Opened by the app, the new counter starts after the highest id ever handed out — 9 for ventes
     * here, whose vente 9 was deleted — so a new number never repeats one already printed.
     */
    @Test
    fun appBuilderNumbersNewDocumentsAfterTheOldOnes() {
        helper.createDatabase(TEST_DB, 48).apply {
            insertDocumentsAtVersion48()
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at, uuid) " +
                    "VALUES (9, 1, 'depot', 0.0, 0.0, 'pending', '2026-09-01T10:00:00Z', 'u-deleted')"
            )
            execSQL("DELETE FROM ventes WHERE id = 9")
            close()
        }

        val db = openWithAppPolicy()
        try {
            val sql = db.openHelper.writableDatabase
            sql.execSQL(
                "INSERT INTO ventes (client_id, source, total, montant_paye, status, created_at, uuid) " +
                    "VALUES (1, 'depot', 0.0, 0.0, 'pending', '2026-09-16T10:00:00Z', 'u-new')"
            )
            assertEquals(listOf("3", "7", "V-7E57-000010"), sql.texts("SELECT numero FROM ventes ORDER BY id"))
            assertEquals("2", sql.text("SELECT value FROM app_meta WHERE key = 'numbering.purchase_orders'"))
        } finally {
            db.close()
        }
    }

    /**
     * 49 -> 50 gives each built-in its fixed uuid, found by its seeded name — a subtype through its
     * parent's — and leaves custom types, even of the same name, as they were.
     */
    @Test
    fun migration49To50GivesBuiltInsTheirFixedUuids() {
        helper.createDatabase(TEST_DB, 49).apply {
            val now = "2026-09-01T10:00:00Z"
            fun perteType(id: Int, name: String, default: Int) = execSQL(
                "INSERT INTO perte_types (id, name, icon, color_hex, is_default, created_at, uuid) " +
                    "VALUES ($id, '$name', 'x', '#000000', $default, '$now', 'u-perte-$id')"
            )
            fun chargeType(id: Int, name: String) = execSQL(
                "INSERT INTO charge_types (id, name, icon, color_hex, is_default, created_at, uuid) " +
                    "VALUES ($id, '$name', 'x', '#000000', 1, '$now', 'u-type-$id')"
            )
            fun subtype(id: Int, typeId: Int, name: String, default: Int) = execSQL(
                "INSERT INTO charge_subtypes (id, type_id, name, icon, has_fournisseur, is_default, created_at, uuid) " +
                    "VALUES ($id, $typeId, '$name', 'x', 0, $default, '$now', 'u-sub-$id')"
            )
            perteType(1, "Casse", 1)
            perteType(2, "Péremption", 1)
            perteType(3, "Casse", 0)           // a custom type of the same name
            chargeType(1, "Achats")
            chargeType(2, "Divers")
            subtype(1, 1, "Divers", 1)         // Achats > Divers
            subtype(2, 2, "Autre", 1)          // Divers > Autre
            subtype(3, 2, "Carburant", 0)      // a custom subtype named like a built-in of another type
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 50, true, MIGRATION_49_50)
        try {
            assertEquals(
                listOf(com.distrigo.app.data.model.DefaultPerteType.CASSE.uuid,
                    com.distrigo.app.data.model.DefaultPerteType.PEREMPTION.uuid, "u-perte-3"),
                sql.texts("SELECT uuid FROM perte_types ORDER BY id")
            )
            assertEquals(
                listOf(com.distrigo.app.data.model.defaultChargeTypeUuid("achats"),
                    com.distrigo.app.data.model.defaultChargeTypeUuid("divers")),
                sql.texts("SELECT uuid FROM charge_types ORDER BY id")
            )
            assertEquals(
                listOf(com.distrigo.app.data.model.defaultChargeSubTypeUuid("achats", "divers"),
                    com.distrigo.app.data.model.defaultChargeSubTypeUuid("divers", "autre"), "u-sub-3"),
                sql.texts("SELECT uuid FROM charge_subtypes ORDER BY id")
            )
        } finally {
            sql.close()
        }
    }

    /**
     * 50 -> 51 merges duplicate scans without changing stock and duplicate tournée clients without
     * losing a visit, then makes both rules unique.
     */
    @Test
    fun migration50To51MergesDuplicatesAndMakesThemUnique() {
        helper.createDatabase(TEST_DB, 50).apply {
            val now = "2026-09-17T10:00:00Z"
            fun scan(id: Int, session: Int, product: Int, systeme: Double, physique: Double) = execSQL(
                "INSERT INTO inventory_items (id, session_id, product_id, product_name, qte_systeme, qte_physique, ecart, " +
                    "purchase_price_snapshot, valeur_ecart, created_at, uuid) VALUES ($id, $session, $product, 'P$product', " +
                    "$systeme, $physique, ${physique - systeme}, 95.0, ${(physique - systeme) * 95.0}, '$now', 'u-scan-$id')"
            )
            fun adjustment(item: Int, direction: String, quantity: Double) = execSQL(
                "INSERT INTO stock_movements (product_id, product_name, type, direction, quantity, emplacement, source_label, " +
                    "source_type, source_id, total_value, created_at, uuid) VALUES (1, 'P1', 'ajustement', '$direction', " +
                    "$quantity, 'depot', 'Inventaire', 'inventory_item', $item, 0.0, '$now', 'u-move-$item')"
            )
            // Product 1 scanned twice in session 1: 40 counted as 38, then recounted as 35.
            scan(1, session = 1, product = 1, systeme = 40.0, physique = 38.0)
            adjustment(1, "sortie", 2.0)
            scan(2, session = 1, product = 1, systeme = 38.0, physique = 35.0)
            adjustment(2, "sortie", 3.0)
            // Product 2 scanned once: untouched.
            scan(3, session = 1, product = 2, systeme = 10.0, physique = 10.0)

            fun planned(id: Int, client: Int, status: String, visitedAt: String?) = execSQL(
                "INSERT INTO tournee_clients (id, tournee_id, client_id, status, order_index, visited_at, uuid, created_at) " +
                    "VALUES ($id, 1, $client, '$status', $id, ${visitedAt?.let { "'$it'" } ?: "NULL"}, 'u-tc-$id', '$now')"
            )
            planned(1, client = 7, status = "a_visiter", visitedAt = null)
            planned(2, client = 7, status = "visite", visitedAt = "2026-09-17T09:00:00Z")
            planned(3, client = 8, status = "a_visiter", visitedAt = null)
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 51, true, MIGRATION_50_51)
        try {
            assertEquals(listOf("2", "3"), sql.texts("SELECT id FROM inventory_items ORDER BY id"))
            assertEquals(40.0, sql.double("SELECT qte_systeme FROM inventory_items WHERE id = 2"), 0.0)
            assertEquals(-5.0, sql.double("SELECT ecart FROM inventory_items WHERE id = 2"), 0.0)
            assertEquals(-475.0, sql.double("SELECT valeur_ecart FROM inventory_items WHERE id = 2"), 0.0)
            // Both adjustments stay, now under the kept scan: the stock they add up to is unchanged.
            assertEquals(2, sql.count("stock_movements", "source_type = 'inventory_item' AND source_id = 2"))
            assertEquals(-5.0, sql.double(
                "SELECT SUM(CASE WHEN direction = 'entree' THEN quantity ELSE -quantity END) FROM stock_movements"), 0.0)

            assertEquals(listOf("2", "3"), sql.texts("SELECT id FROM tournee_clients ORDER BY id"))
            assertEquals("visite", sql.text("SELECT status FROM tournee_clients WHERE client_id = 7"))
        } finally {
            sql.close()
        }
    }

    /** 51 -> 52 adds an empty business_settings; the app fills it from the old preferences on first read. */
    @Test
    fun migration51To52AddsBusinessSettings() {
        helper.createDatabase(TEST_DB, 51).close()
        val sql = helper.runMigrationsAndValidate(TEST_DB, 52, true, MIGRATION_51_52)
        try {
            assertEquals(0, sql.count("business_settings"))
        } finally {
            sql.close()
        }
    }

    /**
     * 52 -> 53 seeds each product's barcode, trimmed, as its primary code — a product in the bin included —
     * skips empty ones, and leaves `products` as it was.
     */
    @Test
    fun migration52To53SeedsEachBarcodeAsThePrimaryCode() {
        helper.createDatabase(TEST_DB, 52).apply {
            fun product(id: Int, barcode: String?, deletedAt: Long? = null) = execSQL(
                "INSERT INTO products (id, name, barcode, selling_price, purchase_price, stock, min_stock, unit_type, packages, " +
                    "pack_size, has_expiry, camion_stock, uuid, created_at, updated_at, deleted_at) VALUES ($id, 'P$id', " +
                    "${barcode?.let { "'$it'" } ?: "NULL"}, 110.0, 95.0, 0.0, 0, 'pièce', 0, 0, 0, 0.0, 'u-product-$id', " +
                    "'2026-09-0${id}T10:00:00Z', 1000, ${deletedAt ?: "NULL"})"
            )
            product(1, " 6130000000017 ")
            product(2, null)
            product(3, "   ")
            product(4, "6130000000024", deletedAt = 5000)
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 53, true, MIGRATION_52_53)
        try {
            assertEquals(
                listOf("1|6130000000017|0|1|2026-09-01T10:00:00Z", "4|6130000000024|0|1|2026-09-04T10:00:00Z"),
                sql.texts("SELECT product_id || '|' || code || '|' || position || '|' || units || '|' || created_at FROM product_barcodes ORDER BY product_id")
            )
            assertEquals(2, sql.count("product_barcodes", "length(uuid) = 36"))
            assertEquals(listOf(" 6130000000017 "), sql.texts("SELECT barcode FROM products WHERE id = 1"))
            assertEquals(4, sql.count("products", "updated_at = 1000"))
        } finally {
            sql.close()
        }
    }

    /** 53 -> 54 indexes the document lines by product, and touches nothing else. */
    @Test
    fun migration53To54IndexesDocumentLinesByProduct() {
        helper.createDatabase(TEST_DB, 53).apply {
            execSQL(
                "INSERT INTO vente_items (id, vente_id, product_id, product_name, unit_type, quantity, unit_price, " +
                    "total_price, uuid, created_at, updated_at) VALUES (1, 1, 7, 'P7', 'pièce', 2.0, 110.0, 220.0, " +
                    "'u-vi-1', '2026-09-01T10:00:00Z', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 54, true, MIGRATION_53_54)
        try {
            val indexes = sql.texts(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND name IN " +
                    "('index_vente_items_product_id', 'index_purchase_order_items_product_id') ORDER BY name"
            )
            assertEquals(listOf("index_purchase_order_items_product_id", "index_vente_items_product_id"), indexes)
            assertEquals(1, sql.count("vente_items", "product_id = 7 AND unit_price = 110.0"))
        } finally {
            sql.close()
        }
    }

    /** 56 -> 57 adds "Autoriser le stock négatif", on for the existing row: an update changes nothing. */
    @Test
    fun migration56To57AllowsNegativeStockOnTheExistingRow() {
        helper.createDatabase(TEST_DB, 56).apply {
            execSQL(
                "INSERT INTO business_settings (id, business_name, business_phone, logo_ref, uuid, created_at, updated_at, version) " +
                    "VALUES (1, 'Distri Sétif', NULL, NULL, 'u-settings', '2026-09-01T10:00:00Z', 1000, 3)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 57, true, MIGRATION_56_57)
        try {
            assertEquals(1, sql.count("business_settings", "allow_negative_stock = 1 AND business_name = 'Distri Sétif' AND version = 3"))
        } finally {
            sql.close()
        }
    }

    /**
     * 57 -> 58 rebuilds `products` with a REAL `min_stock`: every row as it was, ids and change tracking
     * untouched, the AUTOINCREMENT counter kept — a product deleted for good does not give its id back —
     * and no trigger left behind for the rename to trip over (the app installs them on open).
     */
    @Test
    fun migration57To58MakesTheMinimumAQuantityAndKeepsEveryProduct() {
        helper.createDatabase(TEST_DB, 57).apply {
            fun product(id: Int, minStock: Int, deletedAt: Long? = null) = execSQL(
                "INSERT INTO products (id, name, barcode, selling_price, purchase_price, stock, min_stock, unit_type, packages, " +
                    "pack_size, has_expiry, camion_stock, uuid, created_at, updated_at, version, deleted_at) VALUES ($id, 'P$id', " +
                    "NULL, 110.0, 95.0, 12.5, $minStock, 'carton', 0, 0, 0, 2.0, 'u-product-$id', '2026-09-0${id}T10:00:00Z', " +
                    "${1000 + id}, $id, ${deletedAt ?: "NULL"})"
            )
            product(1, 5)
            product(2, 0, deletedAt = 5000)
            product(9, 10)
            execSQL("DELETE FROM products WHERE id = 9")   // gone for good: its id must not come back
            execSQL("CREATE TRIGGER `trg_test_products` AFTER UPDATE ON `stock_movements` BEGIN UPDATE products SET stock = 0 WHERE 0; END")
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 58, true, MIGRATION_57_58)
        try {
            assertEquals(
                listOf("1|5.0|real|12.5|2.0|u-product-1|1001|1|", "2|0.0|real|12.5|2.0|u-product-2|1002|2|5000"),
                sql.texts(
                    "SELECT id || '|' || min_stock || '|' || typeof(min_stock) || '|' || stock || '|' || camion_stock || '|' || " +
                        "uuid || '|' || updated_at || '|' || version || '|' || COALESCE(deleted_at, '') FROM products ORDER BY id"
                )
            )
            assertEquals(listOf("9"), sql.texts("SELECT seq FROM sqlite_sequence WHERE name = 'products'"))
            assertEquals(0, sql.count("sqlite_master", "type = 'trigger'"))
            assertEquals(0, sql.count("sqlite_master", "name = 'products_new'"))
        } finally {
            sql.close()
        }
    }

    /** 58 -> 59 adds the money format, spaces on the existing row: an update changes no receipt's look. */
    @Test
    fun migration58To59GivesTheExistingRowTheDefaultMoneyFormat() {
        helper.createDatabase(TEST_DB, 58).apply {
            execSQL(
                "INSERT INTO business_settings (id, business_name, business_phone, logo_ref, uuid, created_at, updated_at, version, allow_negative_stock) " +
                    "VALUES (1, 'Distri Sétif', NULL, NULL, 'u-settings', '2026-09-01T10:00:00Z', 1000, 3, 0)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 59, true, MIGRATION_58_59)
        try {
            assertEquals(
                1,
                sql.count("business_settings", "money_format = 'spaces' AND allow_negative_stock = 0 AND business_name = 'Distri Sétif' AND version = 3"),
            )
        } finally {
            sql.close()
        }
    }

    /**
     * 59 -> 60 gives every sale line a cost: the product's purchase price today, a binned product's too,
     * 0 for a product gone for good, each marked as estimated. With the app's triggers in place, as on a
     * phone, the backfill moves no line's and no vente's `updated_at` or `version`.
     */
    @Test
    fun migration59To60EstimatesTheCostOfLinesAlreadySold() {
        helper.createDatabase(TEST_DB, 59).apply {
            fun product(id: Int, purchasePrice: Double, deletedAt: Long? = null) = execSQL(
                "INSERT INTO products (id, name, barcode, selling_price, purchase_price, stock, min_stock, unit_type, packages, " +
                    "pack_size, has_expiry, camion_stock, uuid, created_at, updated_at, version, deleted_at) VALUES ($id, 'P$id', " +
                    "NULL, 110.0, $purchasePrice, 10.0, 0.0, 'carton', 0, 0, 0, 0.0, 'u-product-$id', '2026-09-01T10:00:00Z', " +
                    "1000, 1, ${deletedAt ?: "NULL"})"
            )
            fun line(id: Int, productId: Int) = execSQL(
                "INSERT INTO vente_items (id, vente_id, product_id, product_name, unit_type, quantity, unit_price, total_price, " +
                    "uuid, created_at, updated_at) VALUES ($id, 1, $productId, 'P$productId', 'carton', 2.5, 110.0, 275.0, " +
                    "'u-line-$id', '2026-09-02T10:00:00Z', 2000)"
            )
            product(1, 95.0)
            product(2, 80.5, deletedAt = 5000)
            execSQL(
                "INSERT INTO ventes (id, client_id, tournee_id, source, total, montant_paye, status, note, created_at, uuid, updated_at, version) " +
                    "VALUES (1, 1, NULL, 'depot', 825.0, 0, 'pending', NULL, '2026-09-02T10:00:00Z', 'u-vente-1', 3000, 4)"
            )
            line(1, 1)
            line(2, 2)
            line(3, 99)   // its product deleted for good
            UpdatedAtTriggers.install(this)
            DocumentTriggers.install(this)
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 60, true, MIGRATION_59_60)
        try {
            assertEquals(
                listOf("1|95.0|1|2000", "2|80.5|1|2000", "3|0.0|1|2000"),
                sql.texts("SELECT id || '|' || purchase_price_snapshot || '|' || cost_estimated || '|' || updated_at FROM vente_items ORDER BY id")
            )
            assertEquals(1, sql.count("ventes", "id = 1 AND updated_at = 3000 AND version = 4"))
        } finally {
            sql.close()
        }
    }

    /** 60 -> 61 gives each return line its return's motif, client and supplier, without moving any `updated_at`. */
    @Test
    fun migration60To61GivesEachReturnLineItsReturnsMotif() {
        helper.createDatabase(TEST_DB, 60).apply {
            execSQL(
                "INSERT INTO retour_client (id, client_id, tournee_id, date, motif, note, total, created_at, uuid, updated_at, version) " +
                    "VALUES (1, 1, NULL, '2026-09-20', 'Produit périmé', NULL, 220.0, '2026-09-20T10:00:00Z', 'u-rc-1', 3000, 2)"
            )
            execSQL(
                "INSERT INTO retour_client_items (id, retour_id, product_id, product_name, unit_type, quantity, unit_price, total_price, uuid, created_at, updated_at) " +
                    "VALUES (1, 1, 7, 'P7', 'pièce', 2.0, 110.0, 220.0, 'u-rci-1', '2026-09-20T10:00:00Z', 2000)"
            )
            execSQL(
                "INSERT INTO retour_fournisseur (id, supplier_id, date, motif, note, total, created_at, uuid, updated_at, version) " +
                    "VALUES (1, 1, '2026-09-21', 'Erreur de commande', NULL, 95.0, '2026-09-21T10:00:00Z', 'u-rf-1', 3000, 2)"
            )
            execSQL(
                "INSERT INTO retour_fournisseur_items (id, retour_id, product_id, product_name, unit_type, quantity, unit_price, total_price, uuid, created_at, updated_at) " +
                    "VALUES (1, 1, 7, 'P7', 'pièce', 1.0, 95.0, 95.0, 'u-rfi-1', '2026-09-21T10:00:00Z', 2000)"
            )
            UpdatedAtTriggers.install(this)
            DocumentTriggers.install(this)
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 61, true, MIGRATION_60_61)
        try {
            assertEquals(listOf("Produit périmé|2000"), sql.texts("SELECT motif || '|' || updated_at FROM retour_client_items"))
            assertEquals(listOf("Erreur de commande|2000"), sql.texts("SELECT motif || '|' || updated_at FROM retour_fournisseur_items"))
            assertEquals(1, sql.count("retour_client", "id = 1 AND updated_at = 3000 AND version = 2"))
        } finally {
            sql.close()
        }
    }

    @Test
    fun migration61To62KeepsThePolicyShowingItsBonusAndAddsTheFrozenPeriods() {
        helper.createDatabase(TEST_DB, 61).apply {
            execSQL(
                "INSERT INTO target_policies (id, nom, incentive_type, period_type, calculation_source, target_value, " +
                    "created_at, uuid, updated_at, version) VALUES (1, 'Politique MONTHLY', 'FIXED_RATE', 'MONTHLY', " +
                    "'INVOICED_SALES', 100000, '2026-09-16T10:00:00Z', 'u-policy', 3000, 2)"
            )
            UpdatedAtTriggers.install(this)
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 62, true, MIGRATION_61_62)
        try {
            assertEquals(1, sql.count("target_policies", "id = 1 AND show_reward = 1 AND updated_at = 3000 AND version = 2"))
            assertEquals(0, sql.count("commission_periods", "1"))
        } finally {
            sql.close()
        }
    }

    /** 62 -> 63 makes the sales' client index covering for the debt by age, and touches no row. */
    @Test
    fun migration62To63MakesTheClientSalesIndexCovering() {
        helper.createDatabase(TEST_DB, 62).apply {
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at, uuid, updated_at) " +
                    "VALUES (1, 7, 'depot', 5000.0, 2000.0, 'partiel', '2026-07-01T10:00:00Z', 'u-v-1', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 63, true, MIGRATION_62_63)
        try {
            val indexes = sql.texts("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'ventes' AND name LIKE 'index_ventes_client_id%'")
            assertEquals(listOf("index_ventes_client_id_created_at_total_montant_paye"), indexes)
            assertEquals(1, sql.count("ventes", "client_id = 7 AND total - montant_paye = 3000.0 AND updated_at = 1000"))
        } finally {
            sql.close()
        }
    }

    /** 63 -> 64 adds quartiers, a secteur's description and a client's quartier, and keeps every row as it was. */
    @Test
    fun migration63To64AddsQuartiersAndKeepsRows() {
        helper.createDatabase(TEST_DB, 63).apply {
            execSQL("INSERT INTO secteurs (id, nom, commune_name, wilaya_name, created_at, uuid) VALUES (1, 'Centre', 'Souk Ahras', 'Souk Ahras', '2026-10-01', 'u-s-1')")
            execSQL(
                "INSERT INTO clients (id, name, secteur_id, secteur_name, balance, customer_type, uuid, updated_at) " +
                    "VALUES (1, 'Épicerie Ahmed', 1, 'Centre', 1500.0, 'retail', 'u-c-1', 1000)"
            )
            close()
        }

        val sql = helper.runMigrationsAndValidate(TEST_DB, 64, true, MIGRATION_63_64)
        try {
            assertEquals(1, sql.count("secteurs", "id = 1 AND nom = 'Centre' AND description IS NULL"))
            assertEquals(1, sql.count("clients", "id = 1 AND secteur_id = 1 AND balance = 1500.0 AND updated_at = 1000 AND quartier_id IS NULL AND quartier_name IS NULL"))
            assertEquals(0, sql.count("quartiers", "1"))
        } finally {
            sql.close()
        }
    }

    private fun openWithAppPolicy(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .withMigrationPolicy()
            .withChangeTracking()
            .withDeviceIdentity { TEST_DEVICE }
            .build()

    /** One client and one supplier with a small ledger each, and deliberately wrong stored balances. */
    /**
     * DB-01: the price history is rebuilt from the bons — one row per line, linked to its bon. Two bons of the same day,
     * supplier and product each keep their own price; an edit's second copy and a deleted bon's price are gone.
     */
    @Test
    fun migration68To69RebuildsThePriceHistoryFromTheBons() {
        helper.createDatabase(TEST_DB, 68).apply {
            execSQL("INSERT INTO suppliers (id, name, balance, initial_balance, created_at, uuid) VALUES (1, 'Soummam', 0, 0, '2026-11-06T08:00:00Z', 'u-s1')")
            fun bon(id: Int, at: String, cost: Double) {
                execSQL(
                    "INSERT INTO purchase_orders (id, supplier_id, date, total, status, montant_paye, created_at, supplier_name, uuid) " +
                        "VALUES ($id, 1, '2026-11-06', $cost, 'received', 0, '$at', 'Soummam', 'u-o$id')"
                )
                execSQL(
                    "INSERT INTO purchase_order_items (purchase_order_id, product_id, quantity, unit_cost, total_cost, product_name, unit_type, " +
                        "nb_colis, unite_par_colis, has_expiry, uuid) VALUES ($id, 7, 1, $cost, $cost, 'Barre 1800g', 'carton', 1, 1, 0, 'u-i$id')"
                )
            }
            fun price(id: Int, cost: Double, at: String) = execSQL(
                "INSERT INTO price_history (id, product_id, unit_cost, date, created_at, supplier_name, uuid) " +
                    "VALUES ($id, 7, $cost, '2026-11-06', '$at', 'Soummam', 'u-p$id')"
            )
            bon(2, "2026-11-06T09:00:00Z", 140.0)
            bon(3, "2026-11-06T10:00:00Z", 700.0)
            price(1, 140.0, "2026-11-06T09:00:00Z")
            price(2, 700.0, "2026-11-06T10:00:00Z")
            price(3, 0.0, "2026-11-06T11:00:00Z")     // an edit's copy, of the same day, supplier and product
            price(4, 650.0, "2026-11-05T09:00:00Z")   // a deleted bon's
            close()
        }
        val sql = helper.runMigrationsAndValidate(TEST_DB, 69, true, MIGRATION_68_69)
        assertEquals(
            listOf("2:140.0", "3:700.0"),
            sql.texts("SELECT purchase_order_id || ':' || unit_cost FROM price_history ORDER BY purchase_order_id")
        )
        sql.close()
    }

    @Test
    fun migration70To71AddsTheRemiseAndChangesNoFigure() {
        helper.createDatabase(TEST_DB, 70).apply {
            val now = "2026-12-04T09:30:00Z"
            execSQL("INSERT INTO clients (id, name, balance, customer_type) VALUES (1, 'Épicerie El Amel', 600.0, 'retail')")
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at) " +
                    "VALUES (1, 1, 'depot', 1000.0, 400.0, 'delivered', '$now')"
            )
            execSQL(
                "INSERT INTO vente_drafts (client_id, items_json, note, montant_paye, user_name, item_count, total, last_step, created_at, updated_at) " +
                    "VALUES (1, '[]', '', '200', 'Ayoub', 0, 0.0, 'products', '$now', '$now')"
            )
            execSQL("INSERT INTO tournees (id, status, nom, created_at) VALUES (1, 'ouverte', 'Adrar', '$now')")
            execSQL(
                "INSERT INTO tournee_vente_drafts (tournee_id, client_id, items_json, note, montant_paye, user_name, item_count, total, last_step, created_at, updated_at) " +
                    "VALUES (1, 1, '[]', '', '', '', 0, 0.0, 'products', '$now', '$now')"
            )
            execSQL("INSERT INTO business_settings (id, business_name) VALUES (1, 'Dépôt Hezam')")
            close()
        }
        val sql = helper.runMigrationsAndValidate(TEST_DB, 71, true, MIGRATION_70_71)
        // The sale keeps its total and payment, with no remise
        assertEquals("1000.0|400.0|0.0|null", sql.text("SELECT total || '|' || montant_paye || '|' || remise || '|' || IFNULL(remise_pct, 'null') FROM ventes WHERE id = 1"))
        // Both drafts: nothing typed
        assertEquals(listOf("|0"), sql.texts("SELECT remise_input || '|' || remise_is_pct FROM vente_drafts"))
        assertEquals(listOf("|0"), sql.texts("SELECT remise_input || '|' || remise_is_pct FROM tournee_vente_drafts"))
        // No maximum until the business sets one
        assertEquals("null", sql.text("SELECT IFNULL(remise_max_pct, 'null') FROM business_settings WHERE id = 1"))
        sql.close()
    }

    @Test
    fun migration71To72AddsTheSuppliersRemiseAndChangesNoFigure() {
        helper.createDatabase(TEST_DB, 71).apply {
            val now = "2026-12-05T09:30:00Z"
            execSQL("INSERT INTO suppliers (id, name, balance, initial_balance, created_at) VALUES (1, 'Laiterie Soummam', 4000.0, 0.0, '$now')")
            execSQL(
                "INSERT INTO purchase_orders (id, supplier_id, date, total, status, montant_paye, created_at) " +
                    "VALUES (1, 1, '2026-12-05', 5000.0, 'received', 1000.0, '$now')"
            )
            execSQL(
                "INSERT INTO purchase_drafts (supplier_id, supplier_name, items_json, note, montant_paye, item_count, total, last_step, created_at, updated_at) " +
                    "VALUES (1, 'Laiterie Soummam', '[]', '', '200', 0, 0.0, 'products', '$now', '$now')"
            )
            close()
        }
        val sql = helper.runMigrationsAndValidate(TEST_DB, 72, true, MIGRATION_71_72)
        // The bon keeps its total and payment, with no remise
        assertEquals("5000.0|1000.0|0.0|null", sql.text("SELECT total || '|' || montant_paye || '|' || remise || '|' || IFNULL(remise_pct, 'null') FROM purchase_orders WHERE id = 1"))
        // The draft: nothing typed
        assertEquals(listOf("|0"), sql.texts("SELECT remise_input || '|' || remise_is_pct FROM purchase_drafts"))
        sql.close()
    }

    @Test
    fun migration72To73AddsWhoAndTheStampsAndChangesNothing() {
        helper.createDatabase(TEST_DB, 72).apply {
            val now = "2026-12-09T09:30:00Z"
            execSQL("INSERT INTO clients (id, name, balance, customer_type) VALUES (1, 'Épicerie El Amel', 500.0, 'retail')")
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at) " +
                    "VALUES (1, 1, 'tournee', 1000.0, 400.0, 'delivered', '$now')"
            )
            execSQL("INSERT INTO client_payments (id, client_id, amount, created_at) VALUES (1, 1, 100.0, '$now')")
            execSQL("INSERT INTO retour_client (id, client_id, date, total, created_at) VALUES (1, 1, '2026-12-09', 50.0, '$now')")
            execSQL("INSERT INTO tournees (id, status, nom, created_at) VALUES (1, 'ouverte', 'Adrar', '$now')")
            execSQL("INSERT INTO chargement_sessions (id, session_date, created_at) VALUES (1, '2026-12-09', '$now')")
            execSQL("INSERT INTO chargements (id, session_id, created_at) VALUES (1, 1, '$now')")
            close()
        }
        val sql = helper.runMigrationsAndValidate(TEST_DB, 73, true, MIGRATION_72_73)
        // Every existing row: recorded by no one known, for no rep
        for (table in listOf("ventes", "client_payments", "retour_client", "tournees", "chargements")) {
            assertEquals(table, 1, sql.count(table, "created_by IS NULL AND rep_id IS NULL"))
        }
        // No figure moves
        assertEquals("1000.0|400.0", sql.text("SELECT total || '|' || montant_paye FROM ventes WHERE id = 1"))
        assertEquals(500.0, sql.double("SELECT balance FROM clients WHERE id = 1"), 0.0)
        // No stamp yet; one can be written, and a uuid only once
        assertEquals(0, sql.count("trust_stamps"))
        val stamp = "INSERT INTO trust_stamps (uuid, kind, subject_uuid, wall_at, auto_time, elapsed_ms) " +
            "VALUES ('00000000-0000-4000-8000-000000000001', 'tournee_start', 't', 1, 1, 2)"
        sql.execSQL(stamp)
        assertEquals(1, sql.count("trust_stamps", "lat IS NULL AND gps_issue IS NULL"))
        assertTrue(runCatching { sql.execSQL(stamp) }.isFailure)
        sql.close()
    }

    private fun SupportSQLiteDatabase.insertLedgerAtVersion33() {
        val now = "2026-09-01T09:30:00Z"
        execSQL(
            "INSERT INTO products (id, name, barcode, selling_price, purchase_price, stock, min_stock, " +
                "unit_type, packages, pack_size, has_expiry, camion_stock) " +
                "VALUES (1, 'Lait Candia 1L', '6130000000017', 110.0, 95.0, 12.5, 10, 'pièce', 0, 12, 0, 2.0)"
        )
        execSQL(
            "INSERT INTO clients (id, name, balance, customer_type) " +
                "VALUES (1, 'Épicerie El Amel', 999.0, 'retail')"
        )
        execSQL(
            "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at) " +
                "VALUES (1, 1, 'depot', 1000.0, 400.0, 'delivered', '$now')"
        )
        execSQL(
            "INSERT INTO vente_items (vente_id, product_id, product_name, unit_type, quantity, unit_price, total_price) " +
                "VALUES (1, 1, 'Lait Candia 1L', 'pièce', 10.0, 100.0, 1000.0)"
        )
        execSQL("INSERT INTO client_payments (client_id, amount, created_at) VALUES (1, 100.0, '$now')")
        execSQL(
            "INSERT INTO retour_client (client_id, date, total, created_at) " +
                "VALUES (1, '2026-09-02', 50.0, '$now')"
        )
        execSQL(
            "INSERT INTO suppliers (id, name, balance, initial_balance, created_at) " +
                "VALUES (1, 'Laiterie Soummam', 0.0, 200.0, '$now')"
        )
        execSQL(
            "INSERT INTO purchase_orders (supplier_id, date, total, status, montant_paye, created_at) " +
                "VALUES (1, '2026-09-01', 5000.0, 'received', 1000.0, '$now')"
        )
        execSQL("INSERT INTO supplier_payments (supplier_id, amount, created_at) VALUES (1, 500.0, '$now')")
        execSQL(
            "INSERT INTO retour_fournisseur (supplier_id, date, total, created_at) " +
                "VALUES (1, '2026-09-03', 300.0, '$now')"
        )
        execSQL(
            "INSERT INTO stock_movements (product_id, product_name, type, direction, quantity, emplacement, " +
                "source_label, source_type, source_id, unit_price, total_value, created_at) " +
                "VALUES (1, 'Lait Candia 1L', 'vente', 'sortie', 10.0, 'depot', 'Épicerie El Amel', 'vente', 1, 100.0, 1000.0, '$now')"
        )
    }

    /** [table] has [expected] rows, each with its own lowercase version-4 UUID. */
    private fun assertDistinctV4Uuids(sql: SupportSQLiteDatabase, table: String, expected: Int) {
        val uuids = sql.query("SELECT uuid FROM `$table`").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        assertEquals("rows in $table", expected, uuids.size)
        for (uuid in uuids) {
            assertTrue("$table: '$uuid' is not a v4 UUID", V4_UUID.matches(uuid))
        }
        assertEquals("$table: duplicate uuids", uuids.size, uuids.toSet().size)
    }

    private fun SupportSQLiteDatabase.tablesWithColumn(column: String): Set<String> {
        val tables = query(
            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                "AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table', 'android_metadata')"
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return tables.filter { table ->
            query("PRAGMA table_info(`$table`)").use { c ->
                val name = c.getColumnIndexOrThrow("name")
                generateSequence { if (c.moveToNext()) c.getString(name) else null }.any { it == column }
            }
        }.toSet()
    }

    private fun SupportSQLiteDatabase.insertDocumentsAtVersion48() {
        val now = "2026-09-01T10:00:00Z"
        for (id in listOf(3, 7)) {
            execSQL(
                "INSERT INTO ventes (id, client_id, source, total, montant_paye, status, created_at, uuid) " +
                    "VALUES ($id, 1, 'depot', 0.0, 0.0, 'pending', '$now', 'u-vente-$id')"
            )
        }
        execSQL(
            "INSERT INTO purchase_orders (id, supplier_id, date, total, status, montant_paye, created_at, uuid) " +
                "VALUES (2, 1, '2026-09-01', 0.0, 'pending', 0.0, '$now', 'u-bon')"
        )
        execSQL(
            "INSERT INTO retour_client (id, client_id, date, total, created_at, uuid) VALUES (4, 1, '2026-09-01', 0.0, '$now', 'u-rc')"
        )
        execSQL(
            "INSERT INTO retour_fournisseur (id, supplier_id, date, total, created_at, uuid) VALUES (5, 1, '2026-09-01', 0.0, '$now', 'u-rf')"
        )
    }

    private fun SupportSQLiteDatabase.texts(sql: String): List<String> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun SupportSQLiteDatabase.text(sql: String): String =
        query(sql).use { assertTrue(sql, it.moveToFirst()); it.getString(0) }

    private fun SupportSQLiteDatabase.count(table: String, where: String = "1"): Int =
        query("SELECT COUNT(*) FROM `$table` WHERE $where").use { it.moveToFirst(); it.getInt(0) }

    private fun SupportSQLiteDatabase.double(sql: String): Double =
        query(sql).use { assertTrue(sql, it.moveToFirst()); it.getDouble(0) }

    private companion object {
        const val TEST_DB = "migration-test"

        val LATEST_VERSION = ALL_MIGRATIONS.last().endVersion

        const val UNKNOWN_CREATED_AT = "1970-01-01T00:00:00Z"

        const val TEST_DEVICE = "7e57de71-0000-4000-8000-000000000001"

        val V4_UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

        val EXPECTED_ROW_COUNTS = mapOf(
            "products" to 1, "clients" to 1, "ventes" to 1, "vente_items" to 1,
            "client_payments" to 1, "retour_client" to 1, "suppliers" to 1,
            "purchase_orders" to 1, "supplier_payments" to 1, "retour_fournisseur" to 1,
            // The fixture's one sale does not explain its product's stock (12.5, camion 2), so
            // MIGRATION_46_47 records the rest as two "Reprise du stock" adjustments.
            "stock_movements" to 3, "product_images" to 0,
            // MIGRATION_52_53 seeds the product's barcode as its primary code.
            "product_barcodes" to 1,
        )
    }
}
