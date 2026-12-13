package com.hudhur.employee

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface AuthState {
    data object Checking : AuthState
    data object SignedOut : AuthState
    data class Error(val message: String) : AuthState
    data class Ready(val uid: String, val companyId: String) : AuthState
}

@OptIn(ExperimentalCoroutinesApi::class)
class EmployeeViewModel : ViewModel() {

    val auth = MutableStateFlow<AuthState>(AuthState.Checking)
    /** Locked until the employee passes the biometric prompt on app open. */
    val unlocked = MutableStateFlow(false)
    val selectedYm = MutableStateFlow(0L)

    private val ready = auth.map { it as? AuthState.Ready }.filterNotNull()

    private fun <T> live(initial: T, f: (AuthState.Ready) -> kotlinx.coroutines.flow.Flow<T>): StateFlow<T> =
        ready.flatMapLatest { f(it).catch { emit(initial) } }.stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val member: StateFlow<Member?> = live(null) { Repo.memberFlow(it.uid) }
    val company: StateFlow<Company?> = live(null) { Repo.companyFlow(it.companyId) }
    val branches: StateFlow<List<Branch>> = live(emptyList()) { Repo.branchesFlow(it.companyId) }
    val requests: StateFlow<List<EmployeeRequest>> = live(emptyList()) { r ->
        Repo.myRequestsFlow(r.companyId, r.uid).map { l -> l.sortedByDescending { it.createdAt?.seconds ?: Long.MAX_VALUE } }
    }
    val announcements: StateFlow<List<Announcement>> = live(emptyList()) { Repo.announcementsFlow(it.companyId) }

    /** Punches of the currently selected month. */
    val monthRecords: StateFlow<List<Attendance>> = ready.combine(selectedYm) { r, ym -> r to ym }
        .flatMapLatest { (r, ym) -> if (ym == 0L) emptyFlow() else Repo.myAttendanceFlow(r.companyId, r.uid, ym).catch { emit(emptyList()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val myBranch: StateFlow<Branch?> = member.combine(branches) { m, b -> b.firstOrNull { it.id == m?.branchId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init { restore() }

    fun restore() {
        if (Repo.uid == null) { auth.value = AuthState.SignedOut; return }
        auth.value = AuthState.Checking
        viewModelScope.launch {
            auth.value = try {
                val s = Repo.loadSession(Role.EMPLOYEE)
                onSession(s)
                AuthState.Ready(s.member.uid, s.company.id)
            } catch (e: Exception) {
                if (Repo.isPermissionDenied(e)) { Repo.signOut(); AuthState.SignedOut }
                else AuthState.Error(e.userMessage())
            }
        }
    }

    suspend fun signIn(user: String, pass: String) {
        val s = Repo.signIn(user, pass, Role.EMPLOYEE)
        onSession(s)
        unlocked.value = true // just typed the password – no need to ask for biometrics again
        auth.value = AuthState.Ready(s.member.uid, s.company.id)
    }

    private fun onSession(s: Repo.Session) {
        if (selectedYm.value == 0L) selectedYm.value = TimeUtils.ym(TimeUtils.localNow(s.company.tzOffsetMin).toLocalDate())
    }

    fun signOut() {
        Repo.signOut()
        unlocked.value = false
        auth.value = AuthState.SignedOut
    }
}
