package com.hudhur.manager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hudhur.core.data.Repo
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Announcement
import com.hudhur.core.model.Attendance
import com.hudhur.core.model.Branch
import com.hudhur.core.model.Company
import com.hudhur.core.model.EmployeeRequest
import com.hudhur.core.model.Member
import com.hudhur.core.model.Role
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface MAuth {
    data object Checking : MAuth
    data object SignedOut : MAuth
    data class Error(val message: String) : MAuth
    data class Ready(val uid: String, val companyId: String, val name: String) : MAuth
}

@OptIn(ExperimentalCoroutinesApi::class)
class ManagerViewModel : ViewModel() {
    val auth = MutableStateFlow<MAuth>(MAuth.Checking)
    val selectedYm = MutableStateFlow(0L)
    val todayYmd = MutableStateFlow(0L)

    private val ready = auth.map { it as? MAuth.Ready }.filterNotNull()
    private fun <T> live(initial: T, f: (MAuth.Ready) -> Flow<T>): StateFlow<T> =
        ready.flatMapLatest { f(it).catch { emit(initial) } }.stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val company: StateFlow<Company?> = live(null) { Repo.companyFlow(it.companyId) }
    val branches: StateFlow<List<Branch>> = live(emptyList()) { r -> Repo.branchesFlow(r.companyId).map { l -> l.sortedBy { it.name } } }
    val members: StateFlow<List<Member>> = live(emptyList()) { r -> Repo.membersFlow(r.companyId).map { l -> l.sortedBy { it.name } } }
    val employees: StateFlow<List<Member>> = members.map { l -> l.filter { it.role == Role.EMPLOYEE } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val requests: StateFlow<List<EmployeeRequest>> = live(emptyList()) { Repo.companyRequestsFlow(it.companyId) }
    val announcements: StateFlow<List<Announcement>> = live(emptyList()) { Repo.announcementsFlow(it.companyId) }

    val today: StateFlow<List<Attendance>> = ready.combine(todayYmd) { r, d -> r to d }
        .flatMapLatest { (r, d) -> if (d == 0L) emptyFlow() else Repo.dayAttendanceFlow(r.companyId, d).catch { emit(emptyList()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val month: StateFlow<List<Attendance>> = ready.combine(selectedYm) { r, ym -> r to ym }
        .flatMapLatest { (r, ym) -> if (ym == 0L) emptyFlow() else Repo.monthAttendanceFlow(r.companyId, ym).catch { emit(emptyList()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init { restore() }

    private fun restore() {
        if (Repo.uid == null) { auth.value = MAuth.SignedOut; return }
        viewModelScope.launch {
            auth.value = try { onSession(Repo.loadSession(Role.MANAGER)) } catch (e: Exception) {
                if (Repo.isPermissionDenied(e)) { Repo.signOut(); MAuth.SignedOut } else MAuth.Error(e.userMessage())
            }
        }
    }

    suspend fun signIn(u: String, p: String) { auth.value = onSession(Repo.signIn(u, p, Role.MANAGER)) }

    private fun onSession(s: Repo.Session): MAuth {
        val now = TimeUtils.localNow(s.company.tzOffsetMin).toLocalDate()
        todayYmd.value = TimeUtils.ymd(now)
        if (selectedYm.value == 0L) selectedYm.value = TimeUtils.ym(now)
        return MAuth.Ready(s.member.uid, s.company.id, s.member.name)
    }

    /** Called periodically so the dashboard rolls over at local midnight. */
    fun refreshToday(tz: Long) {
        val d = TimeUtils.ymd(TimeUtils.localNow(tz).toLocalDate())
        if (d != todayYmd.value) todayYmd.value = d
    }

    fun signOut() { Repo.signOut(); auth.value = MAuth.SignedOut }
}
