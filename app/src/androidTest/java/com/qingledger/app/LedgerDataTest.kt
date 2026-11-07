package com.qingledger.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerDataTest {
    private val DefaultPockets = listOf(Pocket("default", "日常存钱"), Pocket("travel", "旅游"), Pocket("living", "生活保障"))
    @Test fun emptyPocketsZeroDeletionTransfersAndOutflow() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val dao = db.dao()
            assertTrue(dao.pocketSnapshot().isEmpty())
            assertEquals(Backup(emptyList(), emptyList()), BackupCodec.decode(BackupCodec.encode(Backup(emptyList(), emptyList()))))
            val source = Pocket("default", "旅游"); val target = Pocket("target", "生活")
            dao.savePocket(source); dao.savePocket(target)
            dao.saveRecord(Entry(cents = 25000, income = false, category = "存钱", day = "2026-10-06", saving = true, pocketId = source.id))
            dao.saveRecord(Entry(cents = 10000, income = false, category = "存钱", day = "2026-10-06", saving = true, pocketId = target.id))
            dao.saveRecord(Entry(cents = 500, income = false, category = "餐饮", day = "2026-10-06"))
            val transfer = PocketTransfer(source = source.id, target = target.id, cents = 6000, day = "2026-10-06")
            dao.transfer(transfer)
            assertEquals(19000L, pocketBalance(dao.snapshot(), source.id))
            assertEquals(16000L, pocketBalance(dao.snapshot(), target.id))
            assertEquals(35000L, totalSavings(dao.snapshot()))
            assertEquals(35500L, totalOutflow(dao.snapshot()))
            assertEquals(500L, budgetUsed(dao.snapshot()))
            assertTrue(runCatching { dao.transfer(transfer.copy(cents = 40000)) }.isFailure)
            assertTrue(runCatching { dao.removePocket(source) }.isFailure)
            dao.transfer(transfer.copy(cents = 5000))
            assertEquals(20000L, pocketBalance(dao.snapshot(), source.id))
            dao.deleteTransfer(transfer.id)
            assertEquals(25000L, pocketBalance(dao.snapshot(), source.id))
            dao.transfer(transfer.copy(cents = 25000))
            dao.plan(SavingPlan(cents = 100, frequency = "每天", firstDay = "2026-10-07", nextDay = "2026-10-07", pocketId = source.id))
            dao.removePocket(source)
            assertTrue(dao.pocketSnapshot().single { it.id == source.id }.deleted)
            assertTrue(dao.planSnapshot().isEmpty())
            assertEquals(5, dao.snapshot().size)
            assertTrue(runCatching { dao.deleteTransfer(transfer.id) }.isFailure)
            val backup = Backup(dao.snapshot().map { it.copy(id = 0) }, emptyList(), dao.planSnapshot(), dao.pocketSnapshot())
            assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup)))
            val empty = Pocket(name = "空荷包")
            dao.savePocket(empty); dao.removePocket(empty)
            assertTrue(dao.pocketSnapshot().single { it.id == empty.id }.deleted)
        } finally { db.close() }
    }
    @Test fun pocketPaymentsDoNotConsumeBudgetAndCannotOverdraw() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.insertPockets(DefaultPockets)
            dao.saveRecord(Entry(cents = 30000, income = false, category = "存钱", day = "2026-10-06", saving = true, pocketId = "travel"))
            dao.saveRecord(Entry(cents = 10000, income = false, category = "存钱", day = "2026-10-06", saving = true, pocketId = "living"))
            dao.saveRecord(Entry(cents = 20000, income = false, category = "交通", day = "2026-10-06", fromPocket = true, pocketId = "travel"))
            dao.saveRecord(Entry(cents = 5000, income = false, category = "餐饮", day = "2026-10-06"))
            assertEquals(10000L, pocketBalance(dao.snapshot(), "travel"))
            assertEquals(20000L, totalSavings(dao.snapshot()))
            assertEquals(5000L, budgetUsed(dao.snapshot()))
            val expense = dao.snapshot().single { it.fromPocket }
            assertTrue(runCatching { dao.saveRecord(expense.copy(cents = 31000)) }.isFailure)
            assertTrue(runCatching { dao.saveRecord(expense.copy(pocketId = "living")) }.isFailure)
            assertTrue(runCatching { dao.deleteRecord(dao.snapshot().single { it.saving && it.pocketId == "travel" }) }.isFailure)
            assertTrue(runCatching { dao.removePocket(DefaultPockets[1]) }.isFailure)
            dao.plan(SavingPlan(cents = 1000, frequency = "每天", firstDay = "2026-10-04", nextDay = "2026-10-04", pocketId = "living"))
            assertEquals(3, dao.collectDue(java.time.LocalDate.parse("2026-10-06")))
            assertEquals(13000L, pocketBalance(dao.snapshot(), "living"))
            val snapshot = Backup(dao.snapshot().map { it.copy(id = 0) }, emptyList(), dao.planSnapshot().map { it.copy(id = 0) }, dao.pocketSnapshot())
            val decoded = BackupCodec.decode(BackupCodec.encode(snapshot))
            assertEquals(snapshot, decoded)
            assertTrue(BackupCodec.csv(snapshot.entries, snapshot.pockets).contains("旅游"))
            dao.restore(decoded)
            assertEquals(23000L, totalSavings(dao.snapshot()))
            assertEquals(0, dao.collectDue(java.time.LocalDate.parse("2026-10-06")))
            dao.savePocket(Pocket("travel", "旅行基金"))
            assertEquals(10000L, pocketBalance(dao.snapshot(), "travel"))
            assertTrue(runCatching { dao.savePocket(Pocket(name = "旅行基金")) }.isFailure)
            dao.deleteRecord(dao.snapshot().single { it.fromPocket })
            assertEquals(30000L, pocketBalance(dao.snapshot(), "travel"))
            val malformed = org.json.JSONObject(BackupCodec.encode(snapshot))
            malformed.getJSONArray("entries").let { rows -> (0 until rows.length()).forEach { index -> if (rows.getJSONObject(index).getBoolean("fromPocket")) rows.getJSONObject(index).put("pocketId", "missing") } }
            assertTrue(runCatching { BackupCodec.decode(malformed.toString()) }.isFailure)
        } finally { db.close() }
    }
    @Test fun migrationAssignsExistingDepositsAndPlansToDefaultPocket() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "pockets-migration-test.db"
        context.deleteDatabase(name)
        val sqlite = context.openOrCreateDatabase(name, 0, null)
        sqlite.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cents INTEGER NOT NULL, income INTEGER NOT NULL, category TEXT NOT NULL, day TEXT NOT NULL, note TEXT NOT NULL, saving INTEGER NOT NULL DEFAULT 0)")
        sqlite.execSQL("CREATE TABLE budgets (month TEXT PRIMARY KEY NOT NULL, cents INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE saving_plans (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cents INTEGER NOT NULL, frequency TEXT NOT NULL, firstDay TEXT NOT NULL, nextDay TEXT NOT NULL, note TEXT NOT NULL, active INTEGER NOT NULL)")
        sqlite.execSQL("INSERT INTO entries VALUES (1, 12345, 0, '存钱', '2026-10-06', '原有存款', 1)")
        sqlite.execSQL("INSERT INTO saving_plans VALUES (7, 100, '每天', '2026-10-06', '2026-10-07', '', 1)")
        sqlite.version = 2; sqlite.close()
        val db = Room.databaseBuilder(context, LedgerDatabase::class.java, name).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build()
        try {
            assertEquals(12345L, pocketBalance(db.dao().snapshot(), "default"))
            assertEquals("default", db.dao().planSnapshot().single().pocketId)
            assertEquals(1, db.dao().pocketSnapshot().size)
            assertFalse(db.dao().snapshot().single().fromPocket)
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun savingsCatchUpIsIdempotentAndPauseSkipsMissedPeriods() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.pocket(Pocket("default", "测试"))
            dao.plan(SavingPlan(cents = 10000, frequency = "每月", firstDay = "2026-01-31", nextDay = "2026-01-31"))
            assertEquals(3, dao.collectDue(java.time.LocalDate.parse("2026-03-31")))
            assertEquals(listOf("2026-03-31", "2026-02-28", "2026-01-31"), dao.snapshot().map { it.day })
            assertEquals(0, dao.collectDue(java.time.LocalDate.parse("2026-03-31")))
            assertTrue(dao.snapshot().all { it.saving && !it.income })
            val id = dao.planSnapshot().single().id
            dao.togglePlan(id, java.time.LocalDate.parse("2026-03-31"))
            dao.togglePlan(id, java.time.LocalDate.parse("2026-03-31"))
            assertEquals(3, dao.snapshot().size)
            assertEquals("2026-04-30", dao.planSnapshot().single().nextDay)
            dao.togglePlan(id, java.time.LocalDate.parse("2026-04-01"))
            assertEquals(0, dao.collectDue(java.time.LocalDate.parse("2026-06-01")))
            dao.togglePlan(id, java.time.LocalDate.parse("2026-06-01"))
            assertEquals("2026-06-30", dao.planSnapshot().single().nextDay)
            assertEquals(1, dao.collectDue(java.time.LocalDate.parse("2026-06-30")))
            dao.delete(dao.snapshot().first())
            assertEquals(0, dao.collectDue(java.time.LocalDate.parse("2026-06-30")))
            val backup = Backup(dao.snapshot(), emptyList(), dao.planSnapshot(), dao.pocketSnapshot())
            val decoded = BackupCodec.decode(BackupCodec.encode(backup))
            assertTrue(decoded.entries.all { it.saving })
            assertEquals(1, decoded.plans.size)
            assertTrue(BackupCodec.csv(decoded.entries).contains("存钱"))
            dao.restore(decoded)
            assertEquals(1, dao.planSnapshot().size)
            assertEquals(0, dao.collectDue(java.time.LocalDate.parse("2026-06-30")))
        } finally { db.close() }
    }
    @Test fun migrationPreservesExistingLedgerAndBudget() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "savings-migration-test.db"
        context.deleteDatabase(name)
        val sqlite = context.openOrCreateDatabase(name, 0, null)
        sqlite.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cents INTEGER NOT NULL, income INTEGER NOT NULL, category TEXT NOT NULL, day TEXT NOT NULL, note TEXT NOT NULL)")
        sqlite.execSQL("CREATE TABLE budgets (month TEXT PRIMARY KEY NOT NULL, cents INTEGER NOT NULL)")
        sqlite.execSQL("INSERT INTO entries VALUES (1, 12345, 0, '餐饮', '2026-10-06', '保留')")
        sqlite.execSQL("INSERT INTO budgets VALUES ('2026-10', 50000)")
        sqlite.version = 1
        sqlite.close()
        val db = Room.databaseBuilder(context, LedgerDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build()
        try {
            assertEquals(12345L, db.dao().snapshot().single().cents)
            assertFalse(db.dao().snapshot().single().saving)
            assertEquals(50000L, db.dao().budgetSnapshot().single().cents)
            assertTrue(db.dao().planSnapshot().isEmpty())
            assertTrue(db.dao().pocketSnapshot().isEmpty())
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun oldBackupStillLoadsWithoutSavings() {
        val root = org.json.JSONObject(BackupCodec.encode(Backup(listOf(Entry(cents = 100, income = false, category = "餐饮", day = "2026-10-06")), emptyList())))
        root.put("version", 1); root.remove("plans"); root.getJSONArray("entries").getJSONObject(0).remove("saving")
        val decoded = BackupCodec.decode(root.toString())
        assertFalse(decoded.entries.single().saving)
        assertTrue(decoded.plans.isEmpty())
    }
    @Test fun backupRoundTripPreservesExactMoneyAndNotes() {
        val expected = Backup(listOf(Entry(cents = 2850, income = false, category = "餐饮", day = "2026-10-06", note = "午餐,含\"饮料\"\n第二行")), listOf(Budget("2026-10", 500000)))
        assertEquals(expected, BackupCodec.decode(BackupCodec.encode(expected)))
        assertTrue(BackupCodec.csv(expected.entries).contains("28.50"))
    }
    @Test fun malformedBackupDoesNotBecomeValidMoney() {
        val encoded = BackupCodec.encode(Backup(listOf(Entry(cents = 2850, income = false, category = "餐饮", day = "2026-10-06")), emptyList()))
        val root = org.json.JSONObject(encoded)
        root.getJSONArray("entries").getJSONObject(0).put("cents", 28.5)
        assertTrue(runCatching { BackupCodec.decode(root.toString()) }.isFailure)
        root.getJSONArray("entries").getJSONObject(0).put("cents", -1)
        assertTrue(runCatching { BackupCodec.decode(root.toString()) }.isFailure)
    }
    @Test fun csvEscapesNotesAndNeutralizesFormulas() {
        val entry = Entry(cents = 1, income = true, category = "其他", day = "2026-10-06", note = "=SUM(1,2)")
        assertTrue(BackupCodec.csv(listOf(entry)).contains("\"'=SUM(1,2)\""))
    }
    @Test fun databaseEditDeleteAndTransactionalRestore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.save(Entry(cents = 2850, income = false, category = "餐饮", day = "2026-10-06"))
            val saved = dao.snapshot().single()
            dao.save(saved.copy(cents = 3000))
            assertEquals(1, dao.snapshot().size)
            assertEquals(3000L, dao.snapshot().single().cents)
            dao.budget(Budget("2026-10", 100000))
            val snapshot = Backup(dao.snapshot(), dao.budgetSnapshot())
            dao.delete(dao.snapshot().single())
            assertTrue(dao.snapshot().isEmpty())
            dao.save(Entry(cents = 1, income = true, category = "工资", day = "2026-09-01"))
            dao.restore(BackupCodec.decode(BackupCodec.encode(snapshot)))
            assertEquals(1, dao.snapshot().size)
            assertEquals(3000L, dao.snapshot().single().cents)
            assertEquals(listOf(Budget("2026-10", 100000)), dao.budgetSnapshot())
            dao.restore(Backup(emptyList(), emptyList()))
            assertTrue(dao.snapshot().isEmpty())
            assertTrue(dao.budgetSnapshot().isEmpty())
        } finally { db.close() }
    }
}
