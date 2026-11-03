package org.fossify.messages.scheduled.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Member
import org.fossify.messages.scheduled.data.RecipientGroup
import org.fossify.messages.scheduled.data.Schedule
import org.fossify.messages.scheduled.data.SentMessage
import org.fossify.messages.scheduled.data.Source
import org.fossify.messages.scheduled.work.ActivityLog
import org.fossify.messages.scheduled.work.FetchResult
import org.fossify.messages.scheduled.work.Schedules
import org.fossify.messages.scheduled.work.SourceFetcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = AppDatabase.get(app).dao()
    private val ctx get() = getApplication<Application>()

    val schedules = dao.schedules().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sources = dao.sources().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val groups = dao.groups().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val logs = dao.logs().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun clearLog() = viewModelScope.launch { dao.clearLog() }

    /** Scheduled sends matching [query] (text, names, numbers or schedule name), newest first. */
    fun searchSent(query: String): Flow<List<SentMessage>> = dao.searchSent(query.trim())

    fun rescheduleAll() = viewModelScope.launch { Schedules.rescheduleAll(ctx) }

    // Schedules
    suspend fun loadSchedule(id: Long): Schedule? = if (id == 0L) null else dao.schedule(id)

    fun saveSchedule(s: Schedule, done: (Schedule) -> Unit) = viewModelScope.launch {
        val newId = dao.upsertSchedule(s)
        val saved = if (s.id == 0L) s.copy(id = newId) else s
        Schedules.schedule(ctx, saved)
        val next = ActivityLog.nextRunLabel(saved)
        ActivityLog.add(ctx, saved, ActivityLog.INFO,
            (if (s.id == 0L) "Schedule created" else "Schedule saved") +
                (next?.let { " · next send $it" } ?: if (saved.enabled) "" else " · turned off"))
        done(saved)
    }

    fun setEnabled(s: Schedule, enabled: Boolean) = viewModelScope.launch {
        val updated = s.copy(enabled = enabled)
        dao.upsertSchedule(updated)
        Schedules.schedule(ctx, updated)
        val next = ActivityLog.nextRunLabel(updated)
        ActivityLog.add(ctx, updated, ActivityLog.INFO,
            if (enabled) "Turned on" + (next?.let { " · next send $it" } ?: "") else "Turned off")
    }

    fun sendTestNow(s: Schedule) = Schedules.enqueueSend(ctx, s, test = true)

    /** Live copy of one schedule, so its last status updates on screen. */
    fun scheduleFlow(id: Long): Flow<Schedule?> = dao.scheduleFlow(id)

    /** State of the most recent "Send test now" job for this schedule. */
    fun testWork(id: Long): Flow<List<WorkInfo>> =
        WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow("test-$id")

    fun deleteSchedule(id: Long, done: () -> Unit) = viewModelScope.launch {
        dao.schedule(id)?.let { ActivityLog.add(ctx, it, ActivityLog.INFO, "Schedule deleted") }
        Schedules.cancel(ctx, id)
        Schedules.cancelWork(ctx, id)
        dao.deleteSchedule(id)
        done()
    }

    // Sources
    suspend fun loadSource(id: Long): Source? = if (id == 0L) null else dao.source(id)

    fun saveSource(s: Source, done: () -> Unit) = viewModelScope.launch {
        dao.upsertSource(s)
        done()
    }

    fun deleteSource(id: Long, done: () -> Unit) = viewModelScope.launch {
        dao.deleteSource(id)
        done()
    }

    suspend fun testFetch(src: Source): FetchResult =
        try {
            SourceFetcher.fetch(src).also { r ->
                if (src.id != 0L) dao.setSourceStatus(src.id, "${r.status} · tested just now", r.ok)
            }
        } catch (e: Exception) {
            FetchResult(false, "", "Network error: ${e.message ?: e.javaClass.simpleName}", 0)
        }

    // Groups
    suspend fun loadGroup(id: Long): RecipientGroup? = if (id == 0L) null else dao.group(id)
    suspend fun loadMembers(id: Long): List<Member> = if (id == 0L) emptyList() else dao.members(id)

    fun saveGroup(group: RecipientGroup, members: List<Member>, done: () -> Unit) = viewModelScope.launch {
        dao.saveGroup(group, members)
        done()
    }

    fun deleteGroup(id: Long, done: () -> Unit) = viewModelScope.launch {
        dao.deleteGroup(id)
        done()
    }
}
