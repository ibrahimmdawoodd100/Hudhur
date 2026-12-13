package com.hudhur.core.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.hudhur.core.ui.L

enum class Err {
    NOT_MEMBER, ACCOUNT_DISABLED, WRONG_APP, COMPANY_SUSPENDED, COMPANY_EXPIRED,
    NO_BRANCH, NO_LOCATION_PERMISSION, NO_LOCATION, MOCK_LOCATION, OUTSIDE_ZONE,
    ALREADY_IN, ALREADY_OUT, NOT_CHECKED_IN, OTHER_DEVICE, OFFLINE, LIMIT_REACHED,
    USERNAME_TAKEN, WEAK_PASSWORD, BAD_LOGIN, DENIED, BIOMETRIC_FAILED, UNKNOWN,
}

class HudhurException(val err: Err, val detail: String = "") : Exception(err.name + " " + detail)

/** Human message in the user's language for any thrown error. */
fun Throwable.userMessage(): String = when (this) {
    is HudhurException -> message(err, detail)
    is FirebaseNetworkException -> message(Err.OFFLINE)
    is FirebaseAuthInvalidCredentialsException, is FirebaseAuthInvalidUserException -> message(Err.BAD_LOGIN)
    is FirebaseAuthUserCollisionException -> message(Err.USERNAME_TAKEN)
    is FirebaseAuthWeakPasswordException -> message(Err.WEAK_PASSWORD)
    is FirebaseFirestoreException -> when (code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> message(Err.DENIED)
        FirebaseFirestoreException.Code.UNAVAILABLE -> message(Err.OFFLINE)
        else -> localizedMessage ?: message(Err.UNKNOWN)
    }
    is kotlinx.coroutines.TimeoutCancellationException -> message(Err.OFFLINE)
    else -> localizedMessage ?: message(Err.UNKNOWN)
}

fun message(err: Err, detail: String = ""): String = when (err) {
    Err.NOT_MEMBER -> L.t("هذا الحساب غير مرتبط بأي شركة", "This account is not linked to a company")
    Err.ACCOUNT_DISABLED -> L.t("الحساب موقوف — راجع مديرك", "Account disabled — contact your manager")
    Err.WRONG_APP -> L.t("هذا الحساب لا يملك صلاحية هذا التطبيق", "This account cannot use this app")
    Err.COMPANY_SUSPENDED -> L.t("اشتراك الشركة موقوف", "Company subscription is suspended")
    Err.COMPANY_EXPIRED -> L.t("انتهى اشتراك الشركة", "Company subscription has expired")
    Err.NO_BRANCH -> L.t("لم يتم تعيين فرع لك — راجع مديرك", "No branch assigned — contact your manager")
    Err.NO_LOCATION_PERMISSION -> L.t("يجب السماح بالوصول للموقع", "Location permission is required")
    Err.NO_LOCATION -> L.t("تعذر تحديد موقعك — فعّل GPS وحاول مجددًا", "Could not get your location — enable GPS")
    Err.MOCK_LOCATION -> L.t("تم اكتشاف موقع وهمي — أوقف تطبيقات تزييف الموقع", "Fake GPS detected — disable mock location apps")
    Err.OUTSIDE_ZONE -> L.t("أنت خارج نطاق الفرع ($detail)", "You are outside the branch zone ($detail)")
    Err.ALREADY_IN -> L.t("سجّلت حضورك اليوم مسبقًا", "You already checked in today")
    Err.ALREADY_OUT -> L.t("سجّلت انصرافك اليوم مسبقًا", "You already checked out today")
    Err.NOT_CHECKED_IN -> L.t("سجّل الحضور أولًا", "Check in first")
    Err.OTHER_DEVICE -> L.t("حسابك مربوط بجهاز آخر — اطلب نقل الجهاز من مديرك", "Account is bound to another device — request a device change")
    Err.OFFLINE -> L.t("لا يوجد اتصال بالإنترنت", "No internet connection")
    Err.LIMIT_REACHED -> L.t("وصلت للحد الأقصى لعدد الموظفين في باقتك", "Employee limit of your plan reached")
    Err.USERNAME_TAKEN -> L.t("اسم المستخدم مستخدم مسبقًا", "Username already taken")
    Err.WEAK_PASSWORD -> L.t("كلمة المرور ضعيفة (6 أحرف على الأقل)", "Password too weak (min 6 characters)")
    Err.BAD_LOGIN -> L.t("اسم المستخدم أو كلمة المرور غير صحيحة", "Wrong username or password")
    Err.DENIED -> L.t("العملية مرفوضة من الخادم — تحقق من تاريخ ووقت الجهاز وصلاحياتك", "Rejected by server — check device date/time and permissions")
    Err.BIOMETRIC_FAILED -> L.t("لم يتم التحقق من البصمة", "Biometric verification failed")
    Err.UNKNOWN -> L.t("حدث خطأ غير متوقع", "Unexpected error")
}
