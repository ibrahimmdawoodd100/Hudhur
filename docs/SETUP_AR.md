# دليل التشغيل خطوة بخطوة (من الجوال، بدون كمبيوتر)

كل الخطوات مجانية. لا تحتاج بطاقة بنكية ولا خطة Blaze.

> **مهم:** هذا مشروع Firebase **جديد ومستقل**. لا يلمس مشروعك القديم `signature-7706e` إطلاقًا.

---

## 1) إنشاء مشروع Firebase جديد (5 دقائق)

1. افتح <https://console.firebase.google.com> وسجّل الدخول بحساب Google.
2. اضغط **Add project / إضافة مشروع** ← الاسم مثلًا `hudhur` ← أوقف Google Analytics (غير مطلوب) ← **Create**.
3. المشروع يبدأ تلقائيًا على خطة **Spark المجانية**. لا تضغط على "Upgrade".

## 2) تفعيل تسجيل الدخول

1. من القائمة: **Build ← Authentication ← Get started**.
2. تبويب **Sign-in method** ← اختر **Email/Password** ← فعّل الخيار الأول ← **Save**.

## 3) إنشاء قاعدة البيانات ووضع قواعد الحماية

1. **Build ← Firestore Database ← Create database**.
2. اختر الموقع الأقرب لك (مثلًا `me-central2` للسعودية، أو `eur3`) ← **Production mode** ← **Create**.
3. افتح تبويب **Rules**، امسح كل ما فيه، والصق محتوى الملف [`firestore.rules`](../firestore.rules) من هذا المستودع كاملًا ← **Publish**.

> هذه القواعد هي "قلب" الحماية. بدونها لن يعمل التطبيق، وبها لا يستطيع أحد التلاعب.

## 4) نسخ إعدادات الربط

1. اضغط ⚙️ **Project settings** ← في الأسفل **Your apps** ← اضغط أيقونة الويب `</>`.
2. اكتب أي اسم (مثلًا `hudhur-apps`) ← **Register app** (لا تفعّل Hosting).
3. ستظهر لك قيم `firebaseConfig`. انسخ ثلاث قيم منها فقط:
   - `apiKey`
   - `appId`
   - `projectId`

## 5) وضع الإعدادات في GitHub

1. افتح المستودع على GitHub ← **Settings ← Secrets and variables ← Actions**.
2. اضغط **New repository secret** ثلاث مرات:

| الاسم (Name) | القيمة (Secret) |
|---|---|
| `FIREBASE_API_KEY` | قيمة apiKey |
| `FIREBASE_APP_ID` | قيمة appId |
| `FIREBASE_PROJECT_ID` | قيمة projectId |

## 6) بناء التطبيقات الثلاثة

1. تبويب **Actions** ← **Build & Release** ← **Run workflow** ← **Run workflow**.
2. انتظر حوالي 10 دقائق حتى تظهر ✅.
3. اذهب إلى **Releases** في الصفحة الرئيسية للمستودع. ستجد:
   - `hudhur-employee.apk`: تطبيق الموظف
   - `hudhur-manager.apk`: تطبيق المدير
   - `hudhur-platform.apk`: تطبيق المنصة (لك أنت فقط)

بعد ذلك، كل تعديل يُرفع على `main` يبني نسخة جديدة تلقائيًا.

## 7) جعل حسابك "مالك المنصة"

1. Firebase ← **Authentication ← Users ← Add user**: اكتب بريدك وكلمة مرور قوية ← **Add user**.
2. انسخ قيمة **User UID** التي تظهر بجانب البريد.
3. **Firestore Database ← Data ← Start collection**:
   - Collection ID: `platformAdmins`
   - Document ID: الصق الـ UID
   - أضف حقلًا: `name` (string) = اسمك ← **Save**.
4. افتح تطبيق **المنصة** وسجّل الدخول بالبريد وكلمة المرور.

## 8) أول شركة (دورة العمل الكاملة)

1. **تطبيق المنصة** ← شركة جديدة: الاسم، الباقة، عدد الأشهر، ثم اسم مستخدم وكلمة مرور للمدير.
2. **تطبيق المدير** ← سجّل الدخول ببيانات المدير:
   - المزيد ← الفروع ← فرع جديد ← قف في مكان العمل واضغط **استخدم موقعي الحالي** ← حدد النطاق (مثلًا 150 متر) والدوام.
   - الموظفون ← موظف جديد ← اسم مستخدم وكلمة مرور لكل موظف.
3. **تطبيق الموظف** ← يدخل ببياناته ← أول تسجيل حضور يربط جواله بحسابه تلقائيًا.

---

## الحدود المجانية (Spark)

| البند | الحد اليومي المجاني | ماذا يعني عمليًا |
|---|---|---|
| قراءات Firestore | 50,000 / يوم | يكفي مئات الموظفين يوميًا |
| كتابات Firestore | 20,000 / يوم | كل موظف يكتب حوالي 2-4 مرات يوميًا |
| التخزين | 1 GB | سنوات من سجلات الحضور |
| المستخدمون (Auth) | بلا حد عمليًا لتسجيل البريد | — |
| GitHub Actions + Releases + Pages | مجاني للمستودعات العامة | — |

لو تجاوزت هذه الحدود يومًا ما، فأنت تخدم آلاف الموظفين. عندها يكون عندك دخل من الاشتراكات يغطي أي تكلفة.

## اختياري: مفتاح توقيع خاص

التطبيقات حاليًا موقّعة بمفتاح المشروع الموجود في `keystore/debug.keystore`. هذا المفتاح يسمح بتحديث التطبيق فوق النسخة القديمة، لكنه **عام**. قبل التوزيع الواسع أنشئ مفتاحك الخاص (من Android Studio: Build ← Generate Signed Bundle/APK)، ثم أضف هذه الأسرار في GitHub:
`SIGNING_KEYSTORE_BASE64` (الملف بصيغة base64)، و`SIGNING_STORE_PASSWORD`، و`SIGNING_KEY_ALIAS`، و`SIGNING_KEY_PASSWORD`.
(تغيير المفتاح يتطلب حذف التطبيق القديم مرة واحدة.)

## اختياري: نشر القواعد تلقائيًا

إذا أضفت سرًا باسم `FIREBASE_SERVICE_ACCOUNT` (ملف JSON لحساب خدمة له دور *Firebase Rules Admin*)، فستُنشر `firestore.rules` تلقائيًا مع كل تحديث. بدونه انسخ الملف يدويًا كما في الخطوة 3.

## صفحة التحميل (GitHub Pages)

**Settings ← Pages ← Source: Deploy from a branch ← Branch: `main` ← Folder: `/docs` ← Save.**
ستصبح صفحة التحميل على: `https://ibrahimmdawoodd100.github.io/Hudhur/`
