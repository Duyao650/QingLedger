package com.qingledger.app

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

val Context.preferences by preferencesDataStore(name = "settings")

@Entity(tableName = "entries")
data class Entry(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cents: Long, val income: Boolean,
                 val category: String, val day: String, val note: String = "", @ColumnInfo(defaultValue = "0") val saving: Boolean = false,
                 @ColumnInfo(defaultValue = "'default'") val pocketId: String = "default",
                 @ColumnInfo(defaultValue = "0") val fromPocket: Boolean = false,
                 @ColumnInfo(defaultValue = "''") val transferId: String = "",
                 @ColumnInfo(defaultValue = "'[]'") val attachments: String = "[]")
data class PocketTransfer(val id: String = UUID.randomUUID().toString(), val source: String, val target: String,
                          val cents: Long, val day: String = LocalDate.now().toString(), val note: String = "")
@Entity(tableName = "pockets")
data class Pocket(@PrimaryKey val id: String = UUID.randomUUID().toString(), val name: String,
                  @ColumnInfo(defaultValue = "0") val deleted: Boolean = false)
@Entity(tableName = "saving_plans")
data class SavingPlan(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cents: Long,
                      val frequency: String, val firstDay: String, val nextDay: String,
                      val note: String = "", val active: Boolean = true,
                      @ColumnInfo(defaultValue = "'default'") val pocketId: String = "default")
@Entity(tableName = "budgets")
data class Budget(@PrimaryKey val month: String, val cents: Long)
@Dao
interface LedgerDao {
    @Query("SELECT * FROM entries ORDER BY day DESC, id DESC") fun entries(): Flow<List<Entry>>
    @Query("SELECT * FROM budgets") fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM pockets ORDER BY CASE WHEN id = 'default' THEN 0 ELSE 1 END, rowid") fun pockets(): Flow<List<Pocket>>
    @Query("SELECT * FROM pockets ORDER BY CASE WHEN id = 'default' THEN 0 ELSE 1 END, rowid") suspend fun pocketSnapshot(): List<Pocket>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun pocket(pocket: Pocket)
    @Insert suspend fun insertPockets(pockets: List<Pocket>)
    @Query("DELETE FROM pockets") suspend fun clearPockets()
    @Delete suspend fun deletePocket(pocket: Pocket)
    @Transaction suspend fun savePocket(value: Pocket) {
        val all = pocketSnapshot()
        require(value.name.isNotBlank() && value.name.length <= 20)
        require(all.none { !it.deleted && it.id != value.id && it.name == value.name }) { "荷包名称已存在" }
        require(all.any { it.id == value.id } || all.count { !it.deleted } < 50) { "最多 50 个荷包" }
        pocket(value)
    }
    @Transaction suspend fun removePocket(value: Pocket) {
        val current = pocketSnapshot().find { it.id == value.id } ?: return
        require(pocketBalance(snapshot(), value.id) == 0L) { "荷包余额必须为 0 才能删除" }
        planSnapshot().filter { it.pocketId == value.id }.forEach { deletePlan(it) }
        // Keep its name for historical records without showing it as an available pocket.
        pocket(current.copy(deleted = true))
    }
    @Transaction suspend fun saveRecord(entry: Entry) {
        require(entry.media.isEmpty() || (!entry.income && !entry.saving && entry.transferId.isEmpty())) { "附件仅用于支出记录" }
        require(entry.transferId.isEmpty()) { "请使用转存功能修改" }
        val old = snapshot().find { it.id == entry.id }
        require(old == null || !(old.saving || old.fromPocket) || pocketSnapshot().none { it.id == old.pocketId && it.deleted }) { "荷包已删除，历史记录不可修改" }
        require(!(entry.saving && entry.fromPocket) && !(entry.income && (entry.saving || entry.fromPocket)))
        if (entry.saving || entry.fromPocket) {
            val target = pocketSnapshot().find { it.id == entry.pocketId } ?: error("荷包不存在")
            require(!target.deleted) { "该荷包已删除，请选择其他荷包" }
        }
        requirePocketBalances(snapshot().filter { it.id != entry.id } + entry)
        save(entry)
    }
    @Transaction suspend fun deleteRecord(entry: Entry) {
        require(entry.transferId.isEmpty()) { "请使用转存功能删除" }
        require(!(entry.saving || entry.fromPocket) || pocketSnapshot().none { it.id == entry.pocketId && it.deleted }) { "荷包已删除，历史记录不可删除" }
        requirePocketBalances(snapshot().filter { it.id != entry.id })
        delete(entry)
    }
    @Query("DELETE FROM entries WHERE transferId = :id") suspend fun clearTransfer(id: String)
    @Transaction suspend fun transfer(value: PocketTransfer) {
        require(value.source != value.target) { "请选择不同的荷包" }
        require(value.cents in 1..Money.MAX_CENTS)
        val pockets = pocketSnapshot().filter { !it.deleted }
        val previous = snapshot().filter { it.transferId == value.id }
        require(previous.all { record -> pockets.any { it.id == record.pocketId } }) { "荷包已删除，历史转存不可修改" }
        require(pockets.any { it.id == value.source } && pockets.any { it.id == value.target }) { "请选择有效的荷包" }
        val pair = listOf(
            Entry(cents = value.cents, income = false, category = "转存", day = value.day, note = value.note, fromPocket = true, pocketId = value.source, transferId = value.id),
            Entry(cents = value.cents, income = false, category = "转存", day = value.day, note = value.note, saving = true, pocketId = value.target, transferId = value.id))
        requirePocketBalances(snapshot().filter { it.transferId != value.id } + pair)
        clearTransfer(value.id); insertAll(pair)
    }
    @Transaction suspend fun deleteTransfer(id: String) {
        val original = snapshot().filter { it.transferId == id }
        require(original.none { entry -> pocketSnapshot().any { it.id == entry.pocketId && it.deleted } }) { "荷包已删除，历史转存不可删除" }
        requirePocketBalances(snapshot().filter { it.transferId != id })
        clearTransfer(id)
    }
    @Query("SELECT * FROM saving_plans ORDER BY id DESC") fun plans(): Flow<List<SavingPlan>>
    @Query("SELECT * FROM saving_plans ORDER BY id DESC") suspend fun planSnapshot(): List<SavingPlan>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun plan(plan: SavingPlan)
    @Delete suspend fun deletePlan(plan: SavingPlan)
    @Query("DELETE FROM saving_plans") suspend fun clearPlans()
    @Insert suspend fun insertPlans(plans: List<SavingPlan>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(entry: Entry)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun budget(budget: Budget)
    @Delete suspend fun delete(entry: Entry)
    @Query("SELECT * FROM entries ORDER BY day DESC, id DESC") suspend fun snapshot(): List<Entry>
    @Query("SELECT * FROM budgets") suspend fun budgetSnapshot(): List<Budget>
    @Query("DELETE FROM entries") suspend fun clearEntries()
    @Query("DELETE FROM budgets") suspend fun clearBudgets()
    @Insert suspend fun insertAll(entries: List<Entry>)
    @Insert suspend fun insertBudgets(budgets: List<Budget>)
    @Transaction suspend fun restore(backup: Backup) {
        clearEntries(); clearBudgets(); clearPlans(); clearPockets()
        insertPockets(backup.pockets)
        insertAll(backup.entries.map { it.copy(id = 0) }); insertBudgets(backup.budgets)
        insertPlans(backup.plans.map { it.copy(id = 0) })
    }
    // The deposit and advancing its due date commit together, preventing duplicates.
    @Transaction suspend fun collectDue(today: LocalDate): Int {
        var count = 0
        planSnapshot().filter { it.active }.forEach { original ->
            var current = original
            while (current.active && !LocalDate.parse(current.nextDay).isAfter(today)) {
                save(Entry(cents = current.cents, income = false, category = "存钱", day = current.nextDay,
                    note = current.note.ifBlank { "定期投存" }, saving = true, pocketId = current.pocketId))
                count++
                require(count <= 100_000) { "到期记录过多" }
                val next = SavingsSchedule.next(current.nextDay, current.firstDay, current.frequency)
                current = if (next.year > 2100) current.copy(active = false) else current.copy(nextDay = next.toString())
            }
            if (current != original) plan(current)
        }
        return count
    }
    @Transaction suspend fun togglePlan(id: Long, today: LocalDate) {
        val current = planSnapshot().find { it.id == id } ?: return
        val next = if (current.active) current.nextDay else maxOf(LocalDate.parse(current.nextDay),
            SavingsSchedule.onOrAfter(today, LocalDate.parse(current.firstDay), current.frequency)).toString()
        require(LocalDate.parse(next).year <= 2100)
        plan(current.copy(active = !current.active, nextDay = next))
        collectDue(today)
    }
}
@Database(entities = [Entry::class, Budget::class, SavingPlan::class, Pocket::class], version = 6, exportSchema = false)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao
    companion object {
        @Volatile private var instance: LedgerDatabase? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LedgerDatabase::class.java, "ledger.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
        }
    }
}
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN saving INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS saving_plans (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cents INTEGER NOT NULL, frequency TEXT NOT NULL, firstDay TEXT NOT NULL, nextDay TEXT NOT NULL, note TEXT NOT NULL, active INTEGER NOT NULL)")
    }
}
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN pocketId TEXT NOT NULL DEFAULT 'default'")
        db.execSQL("ALTER TABLE entries ADD COLUMN fromPocket INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE saving_plans ADD COLUMN pocketId TEXT NOT NULL DEFAULT 'default'")
        db.execSQL("CREATE TABLE IF NOT EXISTS pockets (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL)")
        db.execSQL("INSERT INTO pockets (id, name) SELECT 'default', '未分类' WHERE EXISTS (SELECT 1 FROM entries WHERE saving = 1) OR EXISTS (SELECT 1 FROM saving_plans)")
    }
}
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pockets ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        db.execSQL("DELETE FROM pockets WHERE ((id = 'default' AND name IN ('日常存钱', '未分类')) OR (id = 'travel' AND name = '旅游') OR (id = 'living' AND name = '生活保障')) AND NOT EXISTS (SELECT 1 FROM entries WHERE (saving = 1 OR fromPocket = 1) AND pocketId = pockets.id) AND NOT EXISTS (SELECT 1 FROM saving_plans WHERE pocketId = pockets.id)")
    }
}
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE entries ADD COLUMN transferId TEXT NOT NULL DEFAULT ''") }
}
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE entries ADD COLUMN attachments TEXT NOT NULL DEFAULT '[]'") }
}
data class Backup(val entries: List<Entry>, val budgets: List<Budget>, val plans: List<SavingPlan> = emptyList(), val pockets: List<Pocket> = emptyList())
fun pocketBalance(entries: List<Entry>, id: String): Long = entries.filter { it.pocketId == id }.sumOf { if (it.saving) it.cents else if (it.fromPocket) -it.cents else 0L }
fun totalSavings(entries: List<Entry>): Long = entries.sumOf { if (it.saving) it.cents else if (it.fromPocket) -it.cents else 0L }
fun budgetUsed(entries: List<Entry>): Long = entries.filter { !it.income && !it.saving && !it.fromPocket }.sumOf { it.cents }
fun totalOutflow(entries: List<Entry>): Long = entries.filter { !it.income && !it.fromPocket && it.transferId.isEmpty() }.sumOf { it.cents }
private fun requirePocketBalances(entries: List<Entry>) {
    require(entries.filter { it.saving || it.fromPocket }.map { it.pocketId }.distinct().all { pocketBalance(entries, it) >= 0 }) { "荷包余额不足" }
}
object BackupCodec {
    fun encode(backup: Backup): String = JSONObject().apply {
        put("format", "qingledger"); put("version", 5)
        put("entries", JSONArray().apply { backup.entries.forEach { e -> put(JSONObject().apply {
            put("cents", e.cents); put("income", e.income); put("category", e.category); put("day", e.day); put("note", e.note); put("saving", e.saving); put("pocketId", e.pocketId); put("fromPocket", e.fromPocket); put("transferId", e.transferId); put("attachments", JSONArray(e.attachments))
        }) } })
        put("budgets", JSONArray().apply { backup.budgets.forEach { b -> put(JSONObject().apply { put("month", b.month); put("cents", b.cents) }) } })
        put("plans", JSONArray().apply { backup.plans.forEach { p -> put(JSONObject().apply {
            put("cents", p.cents); put("frequency", p.frequency); put("firstDay", p.firstDay); put("nextDay", p.nextDay); put("note", p.note); put("active", p.active); put("pocketId", p.pocketId)
        }) } })
        put("pockets", JSONArray().apply { backup.pockets.forEach { p -> put(JSONObject().apply { put("id", p.id); put("name", p.name); put("deleted", p.deleted) }) } })
    }.toString(2)
    fun decode(text: String): Backup {
        val root = JSONObject(text)
        require(root.getString("format") == "qingledger" && root.getInt("version") in 1..5) { "不是支持的备份文件" }
        val version = root.getInt("version")
        val pockets = if (version < 3) {
            val rows = root.getJSONArray("entries")
            val needsPocket = (0 until rows.length()).any { rows.getJSONObject(it).optBoolean("saving", false) } || (root.optJSONArray("plans")?.length() ?: 0) > 0
            if (needsPocket) listOf(Pocket("default", "未分类")) else emptyList()
        } else root.getJSONArray("pockets").let { array ->
            require(array.length() in 0..100_000)
            (0 until array.length()).map { i ->
                val p = array.getJSONObject(i); val id = p.getString("id"); val name = p.getString("name")
                require(id.isNotBlank() && id.length <= 100 && name.isNotBlank() && name.length <= 20)
                val deleted = if (p.has("deleted")) p.get("deleted").also { require(it is Boolean) } as Boolean else false
                Pocket(id, name, deleted)
            }.also { items ->
                require(items.count { !it.deleted } <= 50)
                val active = items.filter { !it.deleted }
                require(items.map { it.id }.distinct().size == items.size && active.map { it.name }.distinct().size == active.size)
            }
        }
        val array = root.getJSONArray("entries")
        require(array.length() <= 100_000) { "备份记录过多" }
        val entries = (0 until array.length()).map { i ->
            val e = array.getJSONObject(i)
            val cents = strictLong(e, "cents"); require(cents in 1..Money.MAX_CENTS)
            val day = LocalDate.parse(e.getString("day")); require(day.year in 1970..2100)
            val category = e.getString("category"); require(category.isNotBlank() && category.length <= 30)
            val note = e.optString("note", ""); require(note.length <= 200)
            val incomeValue = e.get("income"); require(incomeValue is Boolean)
            val saving = if (e.has("saving")) e.get("saving").also { require(it is Boolean) } as Boolean else false
            require(!saving || !incomeValue)
            val pocketId = if (version >= 3) e.getString("pocketId") else "default"
            val fromPocket = if (version >= 3) e.get("fromPocket").also { require(it is Boolean) } as Boolean else false
            require(!fromPocket || (!saving && !incomeValue))
            require(!(saving || fromPocket) || pockets.any { it.id == pocketId })
            val transferId = if (version >= 4) e.getString("transferId") else ""
            require(transferId.length <= 100 && (transferId.isEmpty() || saving || fromPocket))
            val attachments = if (version >= 5) e.getJSONArray("attachments").toString() else "[]"
            val media = AttachmentCodec.decode(attachments)
            require(media.isEmpty() || (!incomeValue && !saving && transferId.isEmpty()))
            Entry(cents = cents, income = incomeValue, category = category, day = day.toString(), note = note, saving = saving, pocketId = pocketId, fromPocket = fromPocket, transferId = transferId, attachments = attachments)
        }
        val ba = root.getJSONArray("budgets")
        require(ba.length() <= 1572)
        val budgets = (0 until ba.length()).map { i ->
            val b = ba.getJSONObject(i); val month = java.time.YearMonth.parse(b.getString("month"))
            require(month.year in 1970..2100)
            val cents = strictLong(b, "cents"); require(cents in 1..Money.MAX_CENTS)
            Budget(month.toString(), cents)
        }
        require(budgets.map { it.month }.distinct().size == budgets.size)
        val pa = if (version >= 2) root.getJSONArray("plans") else JSONArray()
        require(pa.length() <= 100)
        val plans = (0 until pa.length()).map { i ->
            val p = pa.getJSONObject(i)
            val cents = strictLong(p, "cents"); require(cents in 1..Money.MAX_CENTS)
            val first = LocalDate.parse(p.getString("firstDay")); val next = LocalDate.parse(p.getString("nextDay"))
            require(first.year in 1970..2100 && next.year in 1970..2100 && !next.isBefore(first))
            val frequency = p.getString("frequency"); require(frequency in SavingsSchedule.frequencies)
            require(SavingsSchedule.isScheduled(next, first, frequency))
            val active = p.get("active"); require(active is Boolean)
            val note = p.optString("note", ""); require(note.length <= 200)
            val pocketId = if (version >= 3) p.getString("pocketId") else "default"
            require(pockets.any { it.id == pocketId && !it.deleted })
            SavingPlan(cents = cents, frequency = frequency, firstDay = first.toString(), nextDay = next.toString(), note = note, active = active, pocketId = pocketId)
        }
        requirePocketBalances(entries)
        entries.filter { it.transferId.isNotEmpty() }.groupBy { it.transferId }.values.forEach { pair ->
            require(pair.size == 2 && pair.count { it.saving } == 1 && pair.count { it.fromPocket } == 1)
            require(pair[0].cents == pair[1].cents && pair[0].day == pair[1].day && pair[0].pocketId != pair[1].pocketId)
        }
        require(pockets.filter { it.deleted }.all { pocketBalance(entries, it.id) == 0L })
        return Backup(entries, budgets, plans, pockets)
    }
    private fun strictLong(o: JSONObject, key: String): Long {
        val value = o.get(key)
        require(value is Int || value is Long) { "金额格式不正确" }
        return (value as Number).toLong()
    }
    fun csv(entries: List<Entry>, pockets: List<Pocket> = emptyList()): String {
        fun cell(s: String): String {
            // Prevent spreadsheet formula execution when notes are opened in Excel.
            val safe = if (s.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" + s else s
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
        return "\uFEFF日期,类型,分类,金额（元）,备注,荷包\r\n" + entries.joinToString("\r\n") {
            listOf(it.day, if (it.transferId.isNotEmpty()) (if (it.saving) "转入" else "转出") else if (it.saving) "存钱" else if (it.income) "收入" else "支出", it.category, Money.decimal(it.cents), it.note,
                if (it.saving || it.fromPocket) pockets.find { p -> p.id == it.pocketId }?.name.orEmpty() else "").joinToString(",", transform = ::cell)
        }
    }
}

class Repository(private val context: Context) {
    val dao = LedgerDatabase.get(context).dao()
    private val darkKey = booleanPreferencesKey("dark")
    val dark: Flow<Boolean> = context.preferences.data.map { it[darkKey] ?: false }
    suspend fun setDark(value: Boolean) { context.preferences.edit { it[darkKey] = value } }
    suspend fun savePlan(plan: SavingPlan) = LedgerDatabase.get(context).withTransaction {
        require(dao.planSnapshot().size < 100)
        require(plan.cents in 1..Money.MAX_CENTS && plan.frequency in SavingsSchedule.frequencies)
        require(!LocalDate.parse(plan.firstDay).isBefore(LocalDate.now()) && LocalDate.parse(plan.firstDay).year <= 2100)
        require(dao.pocketSnapshot().any { it.id == plan.pocketId && !it.deleted }) { "荷包不存在" }
        dao.plan(plan)
        dao.collectDue(LocalDate.now())
    }
    suspend fun backup(): Backup = LedgerDatabase.get(context).withTransaction { Backup(dao.snapshot(), dao.budgetSnapshot(), dao.planSnapshot(), dao.pocketSnapshot()) }
}
