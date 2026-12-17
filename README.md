# بصمة — Basma

نظام حضور وانصراف: تطبيقك القديم نفسه (الموظف، المدير، المورّد) كتطبيقات أندرويد.

- **basma-employee.apk**: الحضور والانصراف بالبصمة والموقع، والإجازات والأعذار والمهام والإشعارات.
- **basma-manager.apk**: لوحة التحكم والموظفون والفروع والتقارير والرواتب، مع نسخ احتياطي يومي.
- **basma-seller.apk**: الشركات والاشتراكات والإيرادات، مع نسخ يومي لكل الشركات.

التحميل: [آخر إصدار](https://github.com/ibrahimmdawoodd100/hudhur/releases/latest)

خطوات الإعداد في [docs/SETUP_AR.md](docs/SETUP_AR.md).

## البناء
```
./gradlew assembleRelease        # يبني الصفحات من web/original ثم التطبيقات الثلاثة
cd tests/e2e && npm i && npm test  # الاختبار الشامل على محاكي Firebase
```
