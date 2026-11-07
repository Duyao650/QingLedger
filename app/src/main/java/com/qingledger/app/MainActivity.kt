package com.qingledger.app

import android.app.DatePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val ShortDate = DateTimeFormatter.ofPattern("yy-MM-dd")
private fun budgetColor(usage: Float): Color = when {
    usage <= .5f -> CatSage
    usage < .8f -> lerp(CatSage, Color(0xFFD89C4E), (usage - .5f) / .3f)
    else -> lerp(Color(0xFFD89C4E), Color(0xFFD47867), ((usage - .8f) / .2f).coerceIn(0f, 1f))
}
private val expenseCategories = listOf("餐饮", "交通", "购物", "住房", "娱乐", "健康", "学习", "其他")
private val incomeCategories = listOf("工资", "奖金", "兼职", "理财", "其他")
private fun symbol(category: String) = when (category) {
    "餐饮" -> "食"; "交通" -> "行"; "购物" -> "购"; "住房" -> "住"; "娱乐" -> "乐"
    "健康" -> "健"; "学习" -> "学"; "工资" -> "薪"; "奖金" -> "奖"; "兼职" -> "兼"; "理财" -> "财"; "存钱" -> "存"; else -> "余"
}

class MainActivity : ComponentActivity() {
    private lateinit var vm: LedgerViewModel
    private var imported by mutableStateOf<Backup?>(null)
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                val data = vm.repository.backup()
                withContext(Dispatchers.IO) { requireNotNull(contentResolver.openOutputStream(uri)).use { MediaBackup.write(this@MainActivity, data, it) } }
                vm.message("备份已保存")
            } catch (_: Exception) { vm.message("备份失败，请检查文件位置") }
        }
    }
    private val saveCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                val data = vm.repository.backup()
                withContext(Dispatchers.IO) { requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(BackupCodec.csv(data.entries, data.pockets)) } }
                vm.message("CSV 已导出")
            } catch (_: Exception) { vm.message("导出失败，请检查文件位置") }
        }
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                val backup = withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openInputStream(uri)).use { MediaBackup.read(this@MainActivity, it) }
                }
                imported = backup
            } catch (_: Exception) { vm.message("无法读取：请选择有效的 ZIP 或 JSON 备份") }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = LedgerViewModel(Repository(applicationContext)) as T
        })[LedgerViewModel::class.java]
        setContent {
            val dark by vm.dark.collectAsStateWithLifecycle()
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            MaterialTheme(colorScheme = catColorScheme(dark)) {
                CompositionLocalProvider(LocalCatDark provides dark) {
                LedgerApp(vm, dark, { saveBackup.launch("备份-${LocalDate.now()}.zip") },
                    { saveCsv.launch("账单-${LocalDate.now()}.csv") }, { openBackup.launch(arrayOf("application/zip", "application/json", "text/plain", "application/octet-stream")) })
                imported?.let { backup ->
                    AlertDialog(onDismissRequest = { imported = null }, title = { Text("恢复备份？") },
                        text = { Text("文件包含 ${backup.entries.size} 笔记录、${backup.budgets.size} 个月的预算和 ${backup.plans.size} 个投存计划。恢复将替换现有数据，请先备份。") },
                        confirmButton = { TextButton(onClick = { vm.restore(backup) { imported = null } }) { Text("替换并恢复") } },
                        dismissButton = { TextButton(onClick = { imported = null }) { Text("取消") } })
                }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        if (::vm.isInitialized) vm.collectSavings()
    }
}

@Composable
fun LedgerApp(vm: LedgerViewModel, dark: Boolean, backup: () -> Unit, csv: () -> Unit, restore: () -> Unit) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now() }
    val entries by vm.entries.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val pockets by vm.pockets.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var month by rememberSaveable(stateSaver = Saver<YearMonth, String>(save = { it.toString() }, restore = { YearMonth.parse(it) })) { mutableStateOf(YearMonth.now()) }
    var selectedId by rememberSaveable { mutableLongStateOf(-1L) }
    var newSaving by rememberSaveable { mutableStateOf(false) }
    var newPocketId by rememberSaveable { mutableStateOf("default") }
    var savingsDialog by rememberSaveable { mutableStateOf(false) }
    var transferring by rememberSaveable { mutableStateOf(false) }
    var transferSource by rememberSaveable { mutableStateOf("") }
    val editor = if (selectedId == 0L) Entry(cents = 0, income = false, category = if (newSaving) "存钱" else "餐饮", day = LocalDate.now().toString(), saving = newSaving, pocketId = newPocketId) else entries.find { it.id == selectedId }
    var budgetDialog by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val monthEntries = entries.filter { it.day.startsWith(month.toString()) }
    val spending = totalOutflow(monthEntries)
    val income = monthEntries.filter { it.income }.sumOf { it.cents }
    val budget = budgets.find { it.month == month.toString() }?.cents ?: 0L
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (tab == 0) CatArt(R.drawable.cat_window, Modifier.align(Alignment.TopEnd).fillMaxWidth(.87f).height(182.dp),
            scale = ContentScale.FillBounds, alpha = if (dark) .18f else .75f)
        Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground,
            snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
            StoryNavigation(tab, { tab = it }) { newSaving = false; newPocketId = "default"; selectedId = 0L }
        }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tab == 0) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text("${today.dayOfMonth}日", fontSize = 27.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.drawBehind {
                            drawLine(Color(0xFFE7AB4B), Offset(0f, size.height - 1.dp.toPx()), Offset(size.width * .88f, size.height - 3.dp.toPx()), 2.6.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                        }.padding(bottom = 5.dp))
                    Spacer(Modifier.width(6.dp))
                    StoryIcon(CatGlyph.Paw, MaterialTheme.colorScheme.secondary, Modifier.size(18.dp))
                } else CatPageTitle(if (tab == 1) "账单" else if (tab == 3) "小事" else "我的",
                    if (tab == 1) CatGlyph.List else if (tab == 3) CatGlyph.Heart else CatGlyph.Cat,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                if (tab == 0 || tab == 1) MonthSelector(month, { if (month.year > 1970 || month.monthValue > 1) month = month.minusMonths(1) },
                    { if (month.year < 2100 || month.monthValue < 12) month = month.plusMonths(1) })
            }
            when (tab) {
                0 -> Overview(monthEntries, spending, income, budget, totalSavings(entries), pockets,
                    { savingsDialog = true }, { budgetDialog = true }, { tab = 1 }, { selectedId = it.id })
                1 -> Bills(monthEntries, pockets) { selectedId = it.id }
                3 -> MomentsPage(entries) { selectedId = it.id }
                else -> SettingsPage(dark, entries.size, vm::setDark, backup, csv, restore)
            }
        }
        }
    }
    if (savingsDialog) SavingsDialog(entries.filter { it.saving || it.fromPocket }, plans, pockets, { savingsDialog = false },
        { id -> savingsDialog = false; newSaving = true; newPocketId = id; selectedId = 0L }, { savingsDialog = false; selectedId = it.id }, vm::togglePlan, vm::deletePlan, vm::savePocket, vm::deletePocket,
        { id -> savingsDialog = false; transferSource = id; transferring = true })
    val transferPair = editor?.transferId?.takeIf { it.isNotEmpty() }?.let { id -> entries.filter { it.transferId == id } }
    if (transferring || transferPair != null) {
        val source = transferPair?.find { it.fromPocket }
        val target = transferPair?.find { it.saving }
        val initial = if (source != null && target != null) PocketTransfer(source.transferId, source.pocketId, target.pocketId, source.cents, source.day, source.note) else null
        TransferDialog(initial, transferSource, pockets, entries, { transferring = false; selectedId = -1L },
            { value, failed -> vm.transfer(value, { transferring = false; selectedId = -1L }, failed) },
            { id, failed -> vm.deleteTransfer(id, { selectedId = -1L }, failed) })
    } else editor?.let { entry -> EntryEditor(entry, pockets, entries, { selectedId = -1L }, { value, failed -> vm.save(value, { selectedId = -1L }, failed) },
        { value, failed -> vm.savePlan(value, { selectedId = -1L }, failed) }, { value, failed -> vm.delete(value, { selectedId = -1L }, failed) }, vm::savePocket) }
    if (budgetDialog) BudgetDialog(budget, { budgetDialog = false }) { cents -> vm.budget(month.toString(), cents); budgetDialog = false }
}

@Composable
private fun StoryNavigation(tab: Int, select: (Int) -> Unit, record: () -> Unit) {
    val dark = LocalCatDark.current
    val shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                NavItem("概览", CatGlyph.Home, tab == 0, Modifier.weight(1f)) { select(0) }
                NavItem("账单", CatGlyph.List, tab == 1, Modifier.weight(1f)) { select(1) }
                val recordShape = RoundedCornerShape(28.dp)
                Button(onClick = record, shape = recordShape,
                    modifier = Modifier.padding(horizontal = 3.dp).heightIn(min = 48.dp).drawWithContent {
                        drawContent()
                        val inset = 4.5.dp.toPx()
                        drawRoundRect(Color(0xFFF7E9CD).copy(alpha = .8f), Offset(inset, inset),
                            Size(size.width - inset * 2, size.height - inset * 2), CornerRadius(23.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                    },
                    border = BorderStroke(1.dp, if (dark) Color(0xFF98A87E) else Color(0xFF849568)),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (dark) Color(0xFF6C8153) else CatSage,
                        contentColor = if (dark) Color(0xFFFFF4DF) else Color(0xFF263417)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null, Modifier.size(19.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("记一笔", fontWeight = FontWeight.Bold, maxLines = 1)
                }
                NavItem("小事", CatGlyph.Heart, tab == 3, Modifier.weight(1f)) { select(3) }
                NavItem("我的", CatGlyph.Cat, tab == 2, Modifier.weight(1f)) { select(2) }
            }
    }
}

@Composable
private fun NavItem(label: String, glyph: CatGlyph, selected: Boolean, modifier: Modifier, click: () -> Unit) {
    val shape = RoundedCornerShape(19.dp)
    val scheme = MaterialTheme.colorScheme
    val tint = if (selected) scheme.secondary else scheme.onSurface
    Column(modifier.padding(horizontal = 2.dp).clip(shape)
        .background(if (selected) (if (LocalCatDark.current) scheme.surfaceVariant else Color(0xFFFFE5BD)) else Color.Transparent)
        .selectable(selected, onClick = click, role = Role.Tab).heightIn(min = 53.dp).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        StoryIcon(glyph, tint, Modifier.size(23.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}
@Composable
private fun MonthSelector(month: YearMonth, previous: () -> Unit, next: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = previous, modifier = Modifier.size(44.dp)) { Icon(Icons.Default.KeyboardArrowLeft, "上个月") }
        Text("${month.year.toString().takeLast(2)}年${month.monthValue}月", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = next, modifier = Modifier.size(44.dp)) { Icon(Icons.Default.KeyboardArrowRight, "下个月") }
    }
}
@Composable
private fun Overview(entries: List<Entry>, spending: Long, income: Long, budget: Long, savings: Long, pockets: List<Pocket>, openSavings: () -> Unit, setBudget: () -> Unit, allBills: () -> Unit, edit: (Entry) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalCatDark.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 17.dp, end = 17.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                CatCard(modifier = Modifier.padding(top = 39.dp), radius = 27, elevation = 4,
                    edge = if (dark) scheme.outlineVariant else CatCaramel) {
                    Box {
                        StoryIcon(CatGlyph.Paw, (if (dark) scheme.outlineVariant else CatPaw).copy(alpha = .56f),
                            Modifier.align(Alignment.TopEnd).padding(top = 49.dp, end = 19.dp).size(46.dp))
                        Column(Modifier.padding(horizontal = 21.dp, vertical = 17.dp)) {
                            StoryLabel("本月支出", CatGlyph.Paw)
                            Spacer(Modifier.height(10.dp))
                            val amount = Money.display(spending)
                            Text("¥ $amount", fontSize = (if (amount.length > 12) 25 else if (amount.length > 9) 33 else 40).sp,
                                fontWeight = FontWeight.Bold, lineHeight = 44.sp)
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = scheme.outlineVariant)
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                SummaryAmount("收入", CatGlyph.Up, income, Modifier.weight(1f))
                                VerticalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = scheme.outlineVariant)
                                SummaryAmount("结余", CatGlyph.Down, income - spending, Modifier.weight(1f))
                            }
                        }
                    }
                }
                CatArt(R.drawable.cat_sleeping, Modifier.align(Alignment.TopEnd).padding(end = 25.dp).fillMaxWidth(.63f).height(60.dp),
                    scale = ContentScale.Fit, alpha = if (dark) .85f else 1f)
            }
        }
        item {
            CatCard(color = scheme.secondaryContainer, edge = if (dark) scheme.outlineVariant else Color(0xFFA4A56D),
                elevation = 3, click = openSavings) {
                Box {
                    CatArt(R.drawable.cat_peeking, Modifier.align(Alignment.BottomEnd).padding(end = 25.dp)
                        .width(100.dp).height(52.dp), alpha = if (dark) .80f else 1f)
                    Column(Modifier.padding(start = 20.dp, end = 15.dp, top = 14.dp, bottom = 14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                CatArt(R.drawable.cat_savings_pig, Modifier.size(26.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("存钱荷包", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(Icons.Default.KeyboardArrowRight, "查看存钱荷包", tint = scheme.onSecondaryContainer)
                        }
                        Spacer(Modifier.height(5.dp))
                        Text("¥ ${Money.display(savings)}", modifier = Modifier.fillMaxWidth(.69f),
                            fontSize = (if (Money.display(savings).length > 10) 21 else 27).sp,
                            lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer)
                    }
                }
            }
        }
        item {
            val used = budgetUsed(entries)
            val usage = if (budget > 0) (used.toDouble() / budget).toFloat().coerceIn(0f, 1f) else 0f
            val accent = budgetColor(usage)
            val tint = if (budget > 0 && usage > .5f) lerp(scheme.surface, accent, usage * .07f) else scheme.surface
            CatCard(color = tint, elevation = 3) {
                Box {
                    StoryIcon(CatGlyph.Paw, (if (dark) scheme.outlineVariant else CatPaw).copy(alpha = .58f),
                        Modifier.align(Alignment.BottomEnd).padding(end = 17.dp, bottom = 8.dp).size(25.dp))
                    Column(Modifier.padding(start = 20.dp, end = 18.dp, bottom = 14.dp, top = 4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            StoryLabel("月预算", CatGlyph.Calendar, Modifier.weight(1f))
                            StoryLink(if (budget > 0) "调整预算" else "设置预算", setBudget)
                        }
                        if (budget > 0) {
                            Text(if (used <= budget) "还可以花 ¥ ${Money.display(budget - used)}" else "已超出 ¥ ${Money.display(used - budget)}",
                                color = if (used > budget) scheme.error else scheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            BudgetTrack(usage, accent)
                            Spacer(Modifier.height(7.dp))
                            Text("已用 ¥ ${Money.display(used)} / ¥ ${Money.display(budget)}", modifier = Modifier.padding(end = 24.dp),
                                fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        } else Text("尚未设置预算", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("最近账单", modifier = Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                StoryLink("查看全部", allBills)
            }
        }
        if (entries.isEmpty()) item { EmptyState("还没有账单", "点下方「记一笔」，从今天开始") }
        else items(entries.take(4), key = { it.id }) { EntryRow(it, edit, pockets.find { p -> p.id == it.pocketId }?.name) }
        item {
            Text("支出分类", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Panel {
                val groups = entries.filter { !it.income && !it.fromPocket && it.transferId.isEmpty() }.groupBy { it.category }.mapValues { it.value.sumOf(Entry::cents) }.toList().sortedByDescending { it.second }
                if (groups.isEmpty()) Text("记下支出后，这里会显示分类统计", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                groups.forEachIndexed { index, (category, amount) ->
                    if (index > 0) Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(category, fontSize = 13.sp); Text("¥ ${Money.display(amount)}", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { (amount.toDouble() / spending.coerceAtLeast(1)).toFloat() }, modifier = Modifier.fillMaxWidth().height(5.dp), color = CatSage.copy(alpha = (1f - index * .07f).coerceAtLeast(.35f)), trackColor = scheme.surfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StoryLabel(label: String, glyph: CatGlyph, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StoryIcon(glyph, MaterialTheme.colorScheme.secondary, Modifier.size(22.dp))
        Spacer(Modifier.width(9.dp))
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StoryLink(label: String, action: () -> Unit) {
    TextButton(onClick = action, contentPadding = PaddingValues(horizontal = 2.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        Icon(Icons.Default.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SummaryAmount(label: String, glyph: CatGlyph, cents: Long, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).background(if (glyph == CatGlyph.Up) Color(0xFF788F58) else Color(0xFFBA6740), RoundedCornerShape(5.dp)),
                contentAlignment = Alignment.Center) {
                StoryIcon(glyph, Color.White, Modifier.size(13.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 13.sp)
        }
        Spacer(Modifier.height(3.dp))
        Text("¥ ${Money.display(cents)}", fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BudgetTrack(usage: Float, accent: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(13.dp).progressSemantics(usage), contentAlignment = Alignment.CenterStart) {
        val track = if (LocalCatDark.current) MaterialTheme.colorScheme.surfaceVariant else Color(0xFFE9D7C9)
        val trackShape = RoundedCornerShape(8.dp)
        Box(Modifier.fillMaxWidth().height(9.dp).clip(trackShape).background(track)) {
            if (usage > 0f) Box(Modifier.fillMaxWidth(usage).fillMaxHeight()
                .background(Brush.horizontalGradient(listOf(CatSage, accent))))
        }
        if (usage > 0f) {
            val x = (maxWidth * usage - 7.dp).coerceIn(0.dp, (maxWidth - 14.dp).coerceAtLeast(0.dp))
            Box(Modifier.offset(x = x).size(14.dp).background(accent, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.surface.copy(alpha = .65f), CircleShape), contentAlignment = Alignment.Center) {
                StoryIcon(CatGlyph.Paw, Color(0xFFFFF8E8), Modifier.size(8.dp))
            }
        }
    }
}

@Composable
private fun Panel(color: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    CatCard(color = color) { Column(Modifier.padding(18.dp), content = content) }
}
@Composable
internal fun EmptyState(title: String, description: String, glyph: CatGlyph = CatGlyph.List) {
    CatCard(elevation = 0) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 23.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(43.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                StoryIcon(glyph, MaterialTheme.colorScheme.primary, Modifier.size(22.dp))
            }
            Spacer(Modifier.height(10.dp)); Text(title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp)); Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 12.sp)
        }
    }
}

internal fun categoryArtwork(category: String, income: Boolean): Int? =
    if (income) when (category) {
        "工资" -> R.drawable.cat_income_salary
        "奖金" -> R.drawable.cat_income_bonus
        "兼职" -> R.drawable.cat_income_gig
        "理财" -> R.drawable.cat_income_investment
        "其他" -> R.drawable.cat_income_other
        else -> null
    } else when (category) {
        "餐饮" -> R.drawable.cat_category_food
        "交通" -> R.drawable.cat_category_bus
        "购物" -> R.drawable.cat_category_shop
        "住房" -> R.drawable.cat_category_house
        "娱乐" -> R.drawable.cat_category_play
        "健康" -> R.drawable.cat_category_health
        "学习" -> R.drawable.cat_category_study
        "其他" -> R.drawable.cat_category_other
        else -> null
    }

@Composable
private fun EntryRow(entry: Entry, edit: (Entry) -> Unit, pocketName: String? = null) {
    val scheme = MaterialTheme.colorScheme
    CatCard(click = { edit(entry) }, radius = 19, elevation = 0) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(13.dp),
            color = if (LocalCatDark.current) scheme.surfaceVariant else if (entry.income || entry.saving) scheme.secondaryContainer else Color(0xFFFFD9BA),
            modifier = Modifier.size(41.dp)) {
            Box(contentAlignment = Alignment.Center) {
                val art = if (entry.saving && entry.transferId.isEmpty()) R.drawable.cat_savings_pig
                    else categoryArtwork(entry.category, income = entry.income)
                if (art != null) CatArt(art, Modifier.size(27.dp))
                else Text(symbol(entry.category), color = scheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (entry.saving && pocketName != null) pocketName else entry.category, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            val date = LocalDate.parse(entry.day).format(ShortDate)
            val detail = listOfNotNull(date, if (entry.fromPocket) pocketName else null, entry.note.takeIf { it.isNotBlank() }).joinToString(" · ")
            Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val prefix = if (entry.transferId.isNotEmpty()) (if (entry.saving) "转入" else "转出") else if (entry.saving) "存入" else if (entry.income) "+" else "−"
        Spacer(Modifier.width(6.dp))
        val amount = Money.display(entry.cents)
        Text("$prefix ¥$amount", fontWeight = FontWeight.SemiBold, color = if (entry.income || entry.saving) scheme.primary else scheme.onSurface, fontSize = if (amount.length > 10) 12.sp else 16.sp)
    }
    }
}
@Composable
private fun Bills(entries: List<Entry>, pockets: List<Pocket>, edit: (Entry) -> Unit) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    val filtered = entries.filter { (filter == 0 || (filter == 1 && !it.income && !it.saving && it.transferId.isEmpty()) || (filter == 2 && it.income) || (filter == 3 && it.saving && it.transferId.isEmpty()) || (filter == 4 && it.transferId.isNotEmpty())) && (query.isBlank() || it.note.contains(query, true) || it.category.contains(query, true)) }
    Column(Modifier.padding(horizontal = CatGutter)) {
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("搜索分类或备注", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.secondary) },
            singleLine = true, shape = CatFieldShape, colors = catFieldColors())
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            listOf("全部", "支出", "收入", "存钱", "转存").forEachIndexed { index, label -> CatChoice(label, filter == index) { filter = index } }
        }
        CatCard(color = MaterialTheme.colorScheme.primaryContainer, elevation = 0, radius = 13) {
            Text(if (filter == 3) "${filtered.size} 笔 · 存入 ¥ ${Money.display(filtered.sumOf { it.cents })}" else if (filter == 4) "${filtered.size / 2} 笔转存" else "${filtered.size} 笔 · 支出 ¥ ${Money.display(if (filter == 1) filtered.sumOf { it.cents } else totalOutflow(filtered))}",
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (filtered.isEmpty()) item { EmptyState("没有找到账单", "试试其他月份，或记下新的一笔") }
            filtered.groupBy { it.day }.forEach { (day, group) ->
                item(key = "day-$day") {
                    val label = when (day) { LocalDate.now().toString() -> "今天"; LocalDate.now().minusDays(1).toString() -> "昨天"; else -> LocalDate.parse(day).format(DateTimeFormatter.ofPattern("M月d日")) }
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                }
                items(group, key = { it.id }) { EntryRow(it, edit, pockets.find { p -> p.id == it.pocketId }?.name) }
            }
        }
    }
}
@Composable
private fun SettingsPage(dark: Boolean, count: Int, theme: (Boolean) -> Unit, backup: () -> Unit, csv: () -> Unit, restore: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(start = CatGutter, end = CatGutter, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Panel(color = MaterialTheme.colorScheme.primaryContainer) {
            StoryLabel("账单总数", CatGlyph.List)
            Spacer(Modifier.height(7.dp))
            Text("$count 笔", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = 21.sp)
        } }
        item { CatCard(elevation = 0) { Row(Modifier.padding(horizontal = 17.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StoryIcon(CatGlyph.Moon, MaterialTheme.colorScheme.secondary, Modifier.size(21.dp))
            Text("深色模式", modifier = Modifier.weight(1f).padding(start = 11.dp), fontWeight = FontWeight.Medium)
            Switch(checked = dark, onCheckedChange = theme)
        } } }
        item { Text("数据管理", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        item { CatCard(elevation = 0) { Column {
            SettingsAction("保存备份", CatGlyph.Archive, backup)
            HorizontalDivider(Modifier.padding(horizontal = 17.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsAction("恢复备份", CatGlyph.Restore, restore)
            HorizontalDivider(Modifier.padding(horizontal = 17.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsAction("导出账单", CatGlyph.Export, csv)
        } } }
    }
}
@Composable
private fun SettingsAction(title: String, glyph: CatGlyph, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click).heightIn(min = 53.dp)
        .padding(horizontal = 17.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        StoryIcon(glyph, MaterialTheme.colorScheme.secondary, Modifier.size(20.dp))
        Text(title, modifier = Modifier.weight(1f).padding(start = 11.dp), fontWeight = FontWeight.Medium)
        Icon(Icons.Default.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FormHeader(title: String, closeLabel: String, close: () -> Unit, enabled: Boolean = true,
                       artwork: Boolean = false, deleteLabel: String? = null, delete: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = enabled, onClick = close, modifier = Modifier.offset(x = (-5).dp)) {
            Icon(Icons.Default.Close, closeLabel)
        }
        CatPageTitle(title, CatGlyph.Paw, Modifier.weight(1f))
        if (deleteLabel != null) {
            IconButton(enabled = enabled, onClick = delete) { Icon(Icons.Default.Delete, deleteLabel, tint = scheme.error) }
        } else if (artwork && LocalConfiguration.current.screenWidthDp >= 340 && LocalDensity.current.fontScale <= 1.2f) {
            CatArt(R.drawable.cat_form_header, Modifier.width(106.dp).height(54.dp),
                alpha = if (LocalCatDark.current) .79f else 1f)
        }
    }
}

@Composable
private fun FormIcon(glyph: CatGlyph) {
    StoryIcon(glyph, MaterialTheme.colorScheme.secondary, Modifier.size(22.dp))
}

@Composable
private fun CategoryChoice(category: String, selected: Boolean, income: Boolean, modifier: Modifier, click: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(15.dp)
    val art = categoryArtwork(category, income)
    Column(modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = click)
        .padding(top = 3.dp, bottom = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 55.dp, height = 47.dp).background(if (selected) scheme.primaryContainer else scheme.surface, shape)
            .border(1.dp, if (selected) scheme.primary.copy(alpha = .65f) else scheme.outlineVariant, shape),
            contentAlignment = Alignment.Center) {
            if (art != null) CatArt(art, Modifier.size(34.dp))
            else Text(symbol(category), fontWeight = FontWeight.Bold, fontSize = 19.sp,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface)
        }
        Spacer(Modifier.height(3.dp))
        Text(category, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) scheme.primary else scheme.onBackground,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EntryEditor(entry: Entry, pockets: List<Pocket>, entries: List<Entry>, dismiss: () -> Unit, save: (Entry, (String) -> Unit) -> Unit, savePlan: (SavingPlan, () -> Unit) -> Unit, delete: (Entry, (String) -> Unit) -> Unit, savePocket: (Pocket, () -> Unit, (String) -> Unit) -> Unit) {
    var amount by rememberSaveable { mutableStateOf(if (entry.cents == 0L) "" else Money.decimal(entry.cents)) }
    var income by rememberSaveable { mutableStateOf(entry.income) }
    var saving by rememberSaveable { mutableStateOf(entry.saving) }
    var fromPocket by rememberSaveable { mutableStateOf(entry.fromPocket) }
    var pocketId by rememberSaveable { mutableStateOf(entry.pocketId) }
    var choosingPocket by remember { mutableStateOf(false) }
    var newPocket by remember { mutableStateOf<Pocket?>(null) }
    val activePockets = pockets.filter { !it.deleted }
    var recurring by rememberSaveable { mutableStateOf(false) }
    var frequency by rememberSaveable { mutableStateOf("每月") }
    var category by rememberSaveable { mutableStateOf(entry.category) }
    var day by rememberSaveable(stateSaver = Saver<LocalDate, String>(save = { it.toString() }, restore = { LocalDate.parse(it) })) { mutableStateOf(LocalDate.parse(entry.day)) }
    var note by rememberSaveable { mutableStateOf(entry.note) }
    var invalid by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var attachments by rememberSaveable { mutableStateOf(entry.attachments) }
    var importing by remember { mutableStateOf(false) }
    val availableEntries = if (entry.fromPocket) entries.filter { it.id != entry.id } else entries
    val context = androidx.compose.ui.platform.LocalContext.current
    Dialog(onDismissRequest = { if (!importing) dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CatFormSystemBars()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = CatGutter, vertical = 10.dp)) {
                    saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
                    CatPrimaryAction(label = if (submitting) "保存中…" else if (saving && recurring) "保存投存计划" else if (saving) "存入荷包" else "保存账单",
                        enabled = !submitting && !importing, modifier = Modifier.fillMaxWidth(), paws = true) {
                        val cents = Money.parse(amount)
                        if (cents == null) invalid = true else if ((saving || fromPocket) && activePockets.none { it.id == pocketId }) choosingPocket = true else {
                            submitting = true; saveError = null
                            val failed: (String) -> Unit = { submitting = false; saveError = it }
                            if (saving && recurring && entry.id == 0L) savePlan(SavingPlan(cents = cents, frequency = frequency, firstDay = day.toString(), nextDay = day.toString(), note = note.trim(), pocketId = pocketId)) { failed("计划保存失败，请重试") }
                            else save(entry.copy(cents = cents, income = income, saving = saving, fromPocket = fromPocket && !saving && !income, pocketId = pocketId, category = category, day = day.toString(), note = note.trim(), attachments = if (!income && !saving) attachments else "[]"), failed)
                        }
                    }
                }
            }) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = CatGutter, end = CatGutter, top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    item {
                        FormHeader(if (entry.id == 0L) "新增记录" else "修改记录", "关闭记账", dismiss,
                            enabled = !importing, artwork = true, deleteLabel = if (entry.id != 0L) "删除账单" else null) { deleting = true }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            listOf("支出", "收入", "存钱").forEach { label ->
                                CatChoice(label, if (label == "存钱") saving else !saving && income == (label == "收入"), Modifier.weight(1f)) {
                                    saving = label == "存钱"; income = label == "收入"; fromPocket = false
                                    category = if (saving) "存钱" else if (income) "工资" else "餐饮"
                                    recurring = false; saveError = null
                                }
                            }
                        }
                    }
                    if (saving && entry.id == 0L) item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CatChoice("一次存入", !recurring) { recurring = false }
                            CatChoice("定期投存", recurring) { recurring = true; if (day.isBefore(LocalDate.now())) day = LocalDate.now() }
                        }
                        if (recurring) {
                            Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SavingsSchedule.frequencies.forEach { f -> CatChoice(f, frequency == f) { frequency = f } }
                            }
                            Text("打开应用时补记到期存入", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item {
                        Text("金额", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(5.dp))
                        OutlinedTextField(amount, { if (it.length <= 11 && it.all { c -> c.isDigit() || c == '.' }) { amount = it; invalid = false } },
                            modifier = Modifier.fillMaxWidth(), prefix = { Text("¥", fontSize = 26.sp) }, placeholder = { Text("0.00", fontSize = 32.sp) },
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                            shape = CatFieldShape, colors = catFieldColors(), isError = invalid,
                            supportingText = if (invalid) ({ Text("请输入大于 0 的金额，最多两位小数") }) else null)
                    }
                    if (!income) item {
                        CatCard(click = { choosingPocket = true }, radius = 19) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (saving) CatArt(R.drawable.cat_savings_pig, Modifier.size(26.dp))
                                else FormIcon(CatGlyph.Wallet)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (saving) "目标荷包" else "支付来源", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (!saving && !fromPocket) "日常预算" else activePockets.find { it.id == pocketId }?.name ?: "请选择荷包", fontWeight = FontWeight.Bold)
                                    if (fromPocket && !saving) Text("余额 ¥ ${Money.display(pocketBalance(availableEntries, pocketId))}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.KeyboardArrowRight, "选择荷包")
                            }
                        }
                    }
                    if (!saving) item {
                        Text("分类", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(5.dp))
                        val cats = (if (income) incomeCategories else expenseCategories).let { if (category !in it) it + category else it }
                        cats.chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { cat ->
                                    CategoryChoice(cat, category == cat, income, Modifier.weight(1f)) { category = cat }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    item {
                        CatCard(radius = 19, click = {
                            DatePickerDialog(context, { _, y, m, d -> day = LocalDate.of(y, m + 1, d) }, day.year, day.monthValue - 1, day.dayOfMonth).apply {
                                datePicker.minDate = if (saving && recurring) java.util.GregorianCalendar().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis else java.util.GregorianCalendar(1970, 0, 1).timeInMillis
                                datePicker.maxDate = java.util.GregorianCalendar(2100, 11, 31).timeInMillis
                            }.show()
                        }) {
                            Row(Modifier.heightIn(min = 53.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                FormIcon(CatGlyph.Calendar)
                                Text(if (saving && recurring) "首次投存" else "日期", Modifier.padding(start = 10.dp).weight(1f), fontWeight = FontWeight.Medium)
                                Text(day.format(ShortDate), fontSize = 14.sp)
                                Icon(Icons.Default.KeyboardArrowRight, null)
                            }
                        }
                    }
                    item { OutlinedTextField(note, { note = it.take(200) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("备注（选填）") }, leadingIcon = { FormIcon(CatGlyph.Pencil) },
                        shape = CatFieldShape, colors = catFieldColors(), maxLines = 3) }
                    if (!income && !saving) item { AttachmentEditor(attachments, { attachments = it }, { importing = it }, { saveError = it }) }
                }
            }
        }
        if (choosingPocket) AlertDialog(onDismissRequest = { choosingPocket = false }, title = { Text(if (saving) "存入哪个荷包" else "选择支付来源") },
            text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!saving) item { TextButton(onClick = { fromPocket = false; choosingPocket = false; saveError = null }, modifier = Modifier.fillMaxWidth()) { Text("日常预算") } }
                items(activePockets, key = { it.id }) { pocket ->
                    TextButton(onClick = { pocketId = pocket.id; fromPocket = !saving; choosingPocket = false; saveError = null }, modifier = Modifier.fillMaxWidth()) {
                        Text(pocket.name, modifier = Modifier.weight(1f)); Text("¥ ${Money.display(pocketBalance(availableEntries, pocket.id))}")
                    }
                }
                if (activePockets.isEmpty()) item { Text("暂无荷包", fontSize = 13.sp) }
                item { TextButton(onClick = { choosingPocket = false; newPocket = Pocket(name = "") }) { Text("新建荷包") } }
            } }, confirmButton = { TextButton(onClick = { choosingPocket = false }) { Text("取消") } })
        newPocket?.let { value -> PocketNameDialog(value, false, { newPocket = null }) { p, done, failed ->
            savePocket(p, { pocketId = p.id; fromPocket = !saving; newPocket = null; done() }, failed)
        } }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这笔账单？") }, text = { Text("${entry.category} · ¥ ${Money.display(entry.cents)}\n删除后将同步更新统计。") }, confirmButton = { TextButton(onClick = { delete(entry) { saveError = it; deleting = false } }) { Text("确认删除", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    }
}
@Composable
private fun SavingsDialog(entries: List<Entry>, plans: List<SavingPlan>, pockets: List<Pocket>, dismiss: () -> Unit, add: (String) -> Unit,
                          edit: (Entry) -> Unit, toggle: (SavingPlan) -> Unit, delete: (SavingPlan) -> Unit,
                          savePocket: (Pocket, () -> Unit, (String) -> Unit) -> Unit, deletePocket: (Pocket) -> Unit, transfer: (String) -> Unit) {
    var deleting by remember { mutableStateOf<SavingPlan?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<Pocket?>(null) }
    var removing by remember { mutableStateOf<Pocket?>(null) }
    val activePockets = pockets.filter { !it.deleted }
    val current = activePockets.find { it.id == selected }
    val records = entries.filter { current == null || it.pocketId == current.id }
    val schedules = plans.filter { current == null || it.pocketId == current.id }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CatFormSystemBars()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
                Row(Modifier.navigationBarsPadding().padding(horizontal = CatGutter, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { transfer(current?.id ?: activePockets.first().id) }, enabled = activePockets.size >= 2,
                        modifier = Modifier.weight(1f).heightIn(min = 53.dp), shape = RoundedCornerShape(24.dp)) { Text("转存", fontWeight = FontWeight.Bold) }
                    CatPrimaryAction(if (activePockets.isEmpty()) "创建荷包" else "存钱", modifier = Modifier.weight(1f)) {
                        if (activePockets.isEmpty()) naming = Pocket(name = "") else add(current?.id ?: activePockets.first().id)
                    }
                }
            }) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = CatGutter, end = CatGutter, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item { FormHeader(current?.name ?: "存钱荷包", "关闭荷包", dismiss) }
                    item {
                        CatCard(color = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (current == null) "总余额" else "荷包余额", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Text("¥ ${Money.display(totalSavings(records))}", fontSize = 29.sp, lineHeight = 34.sp,
                                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                                CatArt(R.drawable.cat_savings_pig, Modifier.padding(start = 10.dp).size(49.dp))
                            }
                        }
                    }
                    if (current == null) {
                        item { Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("荷包", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { naming = Pocket(name = "") }) { Text("新建荷包") }
                        } }
                        if (activePockets.isEmpty()) item { Text("暂无荷包", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(activePockets, key = { "pocket-${it.id}" }) { pocket ->
                            CatCard(elevation = 0) {
                                Row(Modifier.padding(start = 15.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).clickable { selected = pocket.id }.padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                    CatArt(R.drawable.cat_savings_pig, Modifier.size(24.dp))
                                    Spacer(Modifier.width(9.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(pocket.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("¥ ${Money.display(pocketBalance(entries, pocket.id))}", fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    }
                                    IconButton(onClick = { naming = pocket }) { Icon(Icons.Default.Edit, "重命名${pocket.name}") }
                                    IconButton(onClick = { removing = pocket }) { Icon(Icons.Default.Delete, "删除${pocket.name}", tint = MaterialTheme.colorScheme.error) }
                                    IconButton(onClick = { selected = pocket.id }) { Icon(Icons.Default.KeyboardArrowRight, "查看${pocket.name}") }
                                }
                            }
                        }
                    } else {
                    item { Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("定期投存", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        StoryLink("全部荷包") { selected = null }
                    } }
                    if (schedules.isEmpty()) item { Text("暂无投存计划", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(schedules, key = { "plan-${it.id}" }) { plan -> Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${plan.frequency} ¥ ${Money.display(plan.cents)}", fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Text(if (plan.active) "下次 ${LocalDate.parse(plan.nextDay).format(ShortDate)}" else "已暂停", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (plan.note.isNotBlank()) Text(plan.note, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Switch(checked = plan.active, onCheckedChange = { toggle(plan) })
                            IconButton(onClick = { deleting = plan }) { Icon(Icons.Default.Delete, "删除投存计划", tint = MaterialTheme.colorScheme.error) }
                        }
                    } }
                    item { Text("荷包记录", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    if (records.isEmpty()) item { Text("暂无荷包记录", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(records, key = { "saving-${it.id}" }) { EntryRow(it, edit, current.name) }
                    }
                }
            }
        }
        deleting?.let { plan -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除投存计划？") },
            text = { Text("停止后续投存，已存记录保留。") },
            confirmButton = { TextButton(onClick = { delete(plan); deleting = null }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
        naming?.let { value -> PocketNameDialog(value, pockets.any { it.id == value.id }, { naming = null }, savePocket) }
        removing?.let { value -> AlertDialog(onDismissRequest = { removing = null }, title = { Text("删除「${value.name}」？") },
            text = { Text(if (pocketBalance(entries, value.id) == 0L) "投存计划会停止，历史记录保留。" else "荷包余额必须为 0 才能删除，当前余额 ¥ ${Money.display(pocketBalance(entries, value.id))}。") },
            confirmButton = { TextButton(enabled = pocketBalance(entries, value.id) == 0L, onClick = { deletePocket(value); removing = null }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } }) }
    }
}
@Composable
private fun TransferDialog(initial: PocketTransfer?, preferred: String, pockets: List<Pocket>, entries: List<Entry>, dismiss: () -> Unit,
                           save: (PocketTransfer, (String) -> Unit) -> Unit, delete: (String, (String) -> Unit) -> Unit) {
    val available = pockets.filter { !it.deleted }
    var source by rememberSaveable { mutableStateOf(initial?.source ?: preferred.takeIf { id -> available.any { it.id == id } } ?: available.firstOrNull()?.id.orEmpty()) }
    var target by rememberSaveable { mutableStateOf(initial?.target ?: available.firstOrNull { it.id != source }?.id.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(initial?.let { Money.decimal(it.cents) }.orEmpty()) }
    var choosing by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val balanceEntries = if (initial == null) entries else entries.filter { it.transferId != initial.id }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CatFormSystemBars()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = CatGutter, vertical = 10.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
                    CatPrimaryAction(if (busy) "保存中…" else "确认转存", enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        val cents = Money.parse(amount)
                        if (cents == null) error = "请输入有效金额" else {
                            busy = true
                            save(PocketTransfer(initial?.id ?: java.util.UUID.randomUUID().toString(), source, target, cents, initial?.day ?: LocalDate.now().toString(), initial?.note.orEmpty())) { error = it; busy = false }
                        }
                    }
                }
            }) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = CatGutter, end = CatGutter, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item { FormHeader("荷包转存", "关闭转存", dismiss, deleteLabel = if (initial != null) "删除转存" else null) { deleting = true } }
                    item { Panel {
                        listOf(1 to "转出荷包", 2 to "转入荷包").forEach { (which, title) ->
                            if (which == 2) HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().clickable { choosing = which }, verticalAlignment = Alignment.CenterVertically) {
                                FormIcon(if (which == 1) CatGlyph.Up else CatGlyph.Down)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(6.dp))
                                    Text(pockets.find { it.id == if (which == 1) source else target }?.name ?: "请选择荷包", fontWeight = FontWeight.Medium)
                                    if (which == 1) Text("余额 ¥ ${Money.display(pocketBalance(balanceEntries, source))}", fontSize = 12.sp)
                                }
                                Icon(Icons.Default.KeyboardArrowRight, "选择$title")
                            }
                        }
                    } }
                    item { OutlinedTextField(amount, { if (it.length <= 11 && it.all { c -> c.isDigit() || c == '.' }) { amount = it; error = null } },
                        modifier = Modifier.fillMaxWidth(), label = { Text("转存金额") }, prefix = { Text("¥") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 30.sp),
                        shape = CatFieldShape, colors = catFieldColors()) }
                }
            }
        }
        if (choosing != 0) AlertDialog(onDismissRequest = { choosing = 0 }, title = { Text(if (choosing == 1) "选择转出荷包" else "选择转入荷包") }, text = {
            LazyColumn { items(available.filter { if (choosing == 1) it.id != target else it.id != source }, key = { it.id }) { pocket ->
                TextButton(onClick = { if (choosing == 1) source = pocket.id else target = pocket.id; choosing = 0; error = null }, modifier = Modifier.fillMaxWidth()) {
                    Text(pocket.name, modifier = Modifier.weight(1f)); Text("¥ ${Money.display(pocketBalance(balanceEntries, pocket.id))}")
                }
            } }
        }, confirmButton = { TextButton(onClick = { choosing = 0 }) { Text("取消") } })
        if (deleting && initial != null) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这笔转存？") }, text = { Text("两边余额将一起还原。") },
            confirmButton = { TextButton(onClick = { delete(initial.id) { error = it; deleting = false } }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    }
}
@Composable
private fun PocketNameDialog(pocket: Pocket, existing: Boolean, dismiss: () -> Unit, save: (Pocket, () -> Unit, (String) -> Unit) -> Unit) {
    var name by rememberSaveable(pocket.id) { mutableStateOf(pocket.name) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (existing) "重命名荷包" else "新建荷包") }, text = {
        OutlinedTextField(name, { name = it.take(20); error = null }, singleLine = true, label = { Text("荷包名称") },
            shape = CatFieldShape, colors = catFieldColors(), isError = error != null, supportingText = error?.let { message -> ({ Text(message) }) })
    }, confirmButton = { TextButton(enabled = !busy, onClick = {
        if (name.isBlank()) error = "请输入荷包名称" else {
            busy = true; save(pocket.copy(name = name.trim()), dismiss) { error = it; busy = false }
        }
    }) { Text("保存") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
@Composable
private fun BudgetDialog(current: Long, dismiss: () -> Unit, save: (Long) -> Unit) {
    var amount by remember { mutableStateOf(if (current > 0) Money.decimal(current) else "") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("设置月预算") }, text = {
        Column {
            Text("统计本月日常预算支出，荷包支付不占额度", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(amount, { amount = it.take(11); error = false }, label = { Text("预算金额（元）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, isError = error,
                shape = CatFieldShape, colors = catFieldColors(), supportingText = if (error) ({ Text("请输入有效金额，最多两位小数") }) else null)
        }
    }, confirmButton = { TextButton(onClick = { val cents = Money.parse(amount); if (cents == null) error = true else save(cents) }) { Text("保存预算") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
