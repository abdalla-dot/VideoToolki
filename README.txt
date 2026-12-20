Video Toolkit (Android) - طريقة الحصول على ملف APK

الطريقة 1: بدون تثبيت أي شيء (GitHub مجاني)
 1) أنشئ حساباً في github.com ثم مستودعاً جديداً (New repository).
 2) ارفع كل محتويات هذا المجلد (بما فيها المجلد المخفي .github) عبر Add file > Upload files.
 3) افتح تبويب Actions > Build APK > Run workflow.
 4) بعد دقائق افتح التشغيل المكتمل ونزّل VideoToolkit-apk من قسم Artifacts، ثم فك الضغط لتحصل على app-debug.apk.
 5) انقله للهاتف وثبّته (فعّل "تثبيت من مصادر غير معروفة").

الطريقة 2: Android Studio
 افتح هذا المجلد ثم Build > Build APK(s).

ملاحظة: التبعية في app/build.gradle.kts هي نسخة مجتمعية من ffmpeg-kit.
إن ظهر خطأ "Could not resolve" أرسل لي نص الخطأ.
