package com.qingledger.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

class LedgerViewModel(val repository: Repository) : ViewModel() {
    val entries = repository.dao.entries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val budgets = repository.dao.budgets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val plans = repository.dao.plans().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pockets = repository.dao.pockets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val dark = repository.dark.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()
    fun save(entry: Entry, done: () -> Unit, failed: (String) -> Unit) {
        viewModelScope.launch {
            try { repository.dao.saveRecord(entry); done(); _messages.emit("已保存") }
            catch (e: Exception) { failed(e.message ?: "保存失败，请重试") }
        }
    }
    fun delete(entry: Entry, done: () -> Unit, failed: (String) -> Unit) {
        viewModelScope.launch {
            try { repository.dao.deleteRecord(entry); done(); _messages.emit("已删除") }
            catch (e: Exception) { failed(e.message ?: "删除失败") }
        }
    }
    fun budget(month: String, cents: Long) = operation("预算已更新") { repository.dao.budget(Budget(month, cents)) }
    fun collectSavings() = operation(null) {
        val count = repository.dao.collectDue(LocalDate.now())
        if (count > 0) _messages.emit("已记录 $count 笔定期投存")
    }
    fun savePlan(plan: SavingPlan, done: () -> Unit, failed: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.savePlan(plan)
                done(); _messages.emit("投存计划已保存")
            } catch (_: Exception) { failed() }
        }
    }
    fun togglePlan(plan: SavingPlan) = operation(if (plan.active) "已暂停" else "已启用") {
        repository.dao.togglePlan(plan.id, LocalDate.now())
    }
    fun deletePlan(plan: SavingPlan) = operation("计划已删除") { repository.dao.deletePlan(plan) }
    fun savePocket(pocket: Pocket, done: () -> Unit, failed: (String) -> Unit) {
        viewModelScope.launch {
            try { repository.dao.savePocket(pocket.copy(name = pocket.name.trim())); done() }
            catch (e: Exception) { failed(e.message ?: "保存失败") }
        }
    }
    fun deletePocket(pocket: Pocket) {
        viewModelScope.launch {
            try { repository.dao.removePocket(pocket); _messages.emit("荷包已删除") }
            catch (e: Exception) { _messages.emit(e.message ?: "删除失败") }
        }
    }
    fun transfer(value: PocketTransfer, done: () -> Unit, failed: (String) -> Unit) {
        viewModelScope.launch {
            try { repository.dao.transfer(value); done(); _messages.emit("转存成功") }
            catch (e: Exception) { failed(e.message ?: "转存失败") }
        }
    }
    fun deleteTransfer(id: String, done: () -> Unit, failed: (String) -> Unit) {
        viewModelScope.launch {
            try { repository.dao.deleteTransfer(id); done(); _messages.emit("转存已删除") }
            catch (e: Exception) { failed(e.message ?: "删除失败") }
        }
    }
    fun setDark(value: Boolean) = operation(null) { repository.setDark(value) }
    fun restore(backup: Backup, done: () -> Unit) = operation("已恢复 ${backup.entries.size} 笔账单") { repository.dao.restore(backup); done() }
    fun message(text: String) { _messages.tryEmit(text) }
    private fun operation(success: String?, action: suspend () -> Unit) {
        viewModelScope.launch {
            try { action(); success?.let { _messages.emit(it) } }
            catch (_: Exception) { _messages.emit("操作失败，请重试") }
        }
    }
}
