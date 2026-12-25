## Shell & Titlebar
app-title = دردشة Oruto
status-online = متصل
btn-screenshot = لقطة شاشة
tooltip-toggle-theme = تبديل المظهر
tooltip-language = اللغة
lang-auto = تلقائي (النظام)
backend-cpu = CPU
backend-raster = نقطي

## Navigation Rail & Sidebar
nav-all = جميع المحادثات
nav-groups = المجموعات
nav-direct = الرسائل المباشرة
nav-screenshot = التقاط لقطة شاشة
chats-title = المحادثات
filter-all = الكل
filter-groups = المجموعات
filter-direct = المباشرة
search-chats = البحث في المحادثات…
flag-pin = مثبّت
flag-mute = مكتوم
flag-pin-mute = مثبّت · مكتوم
status-typing = يكتب الآن…
menu-pin-toggle = تثبيت / إلغاء التثبيت
menu-mute-toggle = كتم / إلغاء الكتم
menu-mark-unread = تعيين كغير مقروءة

## Workspace Header, Announcement & Search
tooltip-search-messages = البحث في الرسائل
tooltip-toggle-drawer = إظهار أو إخفاء لوحة المعلومات
tooltip-dismiss-announcement = إخفاء الإعلان
tooltip-close-search = إغلاق البحث
btn-edit = تعديل
search-messages-placeholder = تصفية الرسائل في هذه المحادثة…
dialog-announcement-title = تعديل إعلان المجموعة
dialog-announcement-placeholder = اكتب إعلانًا مثبّتًا لأعضاء المجموعة…
btn-save = حفظ
btn-cancel = إلغاء
announcement-empty = لا يوجد إعلان للمجموعة بعد.
announcement-updated-toast = تم تحديث إعلان المجموعة
announcement-updated-system = قمت بتحديث إعلان المجموعة

## Messages, Roles & Context Actions
self-name = أنت
role-owner = المالك
role-admin = مشرف
role-bot = روبوت
menu-reply = رد
menu-copy-text = نسخ النص
menu-pin-desktop = تثبيت على سطح المكتب
menu-recall = استرجاع
msg-recalled-system = قمت باسترجاع رسالة
preview-image = [صورة] { $text }
preview-sticker = [ملصق] { $label }
replying-to = ردًا على { $sender }: { $preview }

## Composer & Emoji Popover
btn-emoji = إيموجي
btn-image = صورة
btn-paste-image = لصق صورة
toggle-hide-capture = إخفاء عند الالتقاط
hotkey-on = Ctrl+Alt+A: مفعّل
hotkey-off = الاختصار: متوقف
composer-hint = Enter للإرسال · Shift+Enter لسطر جديد · يمكنك إسقاط الصور هنا
btn-send = إرسال
tab-emoji = إيموجي
tab-stickers = ملصقات
tooltip-cancel-reply = إلغاء الرد
tooltip-remove-attachment = إزالة المرفق

## Right Drawer & Lightbox
section-announcement = الإعلان
section-shared-media = { $count ->
    [zero] لا وسائط مشتركة
    [one] الوسائط المشتركة (عنصر واحد)
    [two] الوسائط المشتركة (عنصران)
    [few] الوسائط المشتركة ({ INTEGER($count) })
    [many] الوسائط المشتركة ({ INTEGER($count) })
   *[other] الوسائط المشتركة ({ INTEGER($count) })
}
section-members = { $total ->
    [zero] الأعضاء (لا أحد)
    [one] عضو واحد ({ INTEGER($online) } متصل)
    [two] عضوان ({ INTEGER($online) } متصل)
    [few] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
    [many] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
   *[other] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
}
search-members = البحث في الأعضاء…
menu-mention = إشارة
menu-direct-message = رسالة مباشرة
toast-thread-note = تم بدء ملاحظة محلية لـ { $name }
btn-copy = نسخ
btn-pin = تثبيت
btn-save-png = حفظ PNG
btn-close = إغلاق

## Dialogs & Toasts
dlg-attach-image = إرفاق صورة
dlg-filter-images = صور
dlg-save-image = حفظ الصورة
dlg-save-screenshot = حفظ لقطة الشاشة
dlg-filter-png = صورة PNG
toast-file-picker-unavailable = منتقي الملفات غير متاح على هذه المنصة.
toast-attached = تم إرفاق { $name }
toast-read-image-failed = تعذّرت قراءة ملف الصورة.
toast-clipboard-unavailable = الحافظة غير متاحة على هذه المنصة.
toast-clipboard-no-image = لا توجد صورة في الحافظة.
toast-clipboard-pasted = تم لصق صورة من الحافظة
toast-clipboard-invalid = صورة الحافظة غير صالحة.
toast-clipboard-copy-unavailable = نسخ الصور غير متاح حاليًا.
toast-copied = تم النسخ إلى الحافظة
toast-image-copied = تم نسخ الصورة إلى الحافظة
toast-hotkey-released = تم تحرير اختصار لقطة الشاشة العام.
toast-hotkey-unavailable = الاختصارات العامة غير متاحة على هذه المنصة.
toast-hotkey-failed = تعذّر تسجيل Ctrl+Alt+A.
toast-hotkey-active = الاختصار العام Ctrl+Alt+A مفعّل.
toast-save-unavailable = مربع حوار الحفظ غير متاح.
toast-saved = تم حفظ { $name }
toast-save-failed = فشل الحفظ.
toast-screenshot-sent = تم إرسال لقطة الشاشة ({ INTEGER($width) } × { INTEGER($height) })
toast-screenshot-unavailable = التقاط الشاشة غير متاح أو تم إلغاؤه.
toast-screenshot-failed = تعذّر فتح نافذة التحديد.
toast-screenshot-cancelled = تم إلغاء لقطة الشاشة.
toast-screenshot-copied = تم نسخ لقطة الشاشة إلى الحافظة.
toast-pin-copied = تم نسخ الصورة المثبّتة.
toast-pin-failed = تعذّر تثبيت الصورة على سطح المكتب.

## Screenshot Overlay
overlay-window-title = لقطة Oruto
overlay-hint = اسحب للتحديد · نقر مزدوج أو Enter للإرسال · Esc للإلغاء
overlay-size = { INTEGER($width) } × { INTEGER($height) }
tool-rect = مستطيل
tool-ellipse = بيضاوي
tool-arrow = سهم
tool-brush = فرشاة
tool-mosaic = تمويه نقطي
tool-undo = تراجع
tool-pin = تثبيت
tool-save = حفظ
tool-copy = نسخ
tool-cancel = إلغاء
tool-send = إرسال

## Stickers
sticker-smile = سعيد
sticker-thumbs = رائع!
sticker-rocket = انطلاق
sticker-party = احتفال
sticker-coffee = قهوة
sticker-fire = إصلاح عاجل
sticker-ship = إطلاق
sticker-wow = مذهل

## Dates & Member Titles
time-today = اليوم
time-yesterday = أمس
time-today-at = اليوم { $time }
title-rendering-lead = قائد التصيير
title-typography = الخطوط والنصوص
title-design-systems = أنظمة التصميم
title-platform-win32 = منصة Win32
title-vulkan = خلفية Vulkan
title-build-release = البناء والإصدار
title-accessibility = إتاحة الوصول
title-shaders = المظللات والزجاج
title-automated-checks = الفحوصات الآلية
title-developer = مطوّر

## Conversations & Announcements
conv-core-title = هندسة Oruto الأساسية
conv-core-sub = 10 أعضاء · 7 متصلين
conv-design-title = استوديو التصميم والحركة
conv-design-sub = 7 أعضاء · 4 متصلين
conv-maya-sub = متصل · قائد التصيير
conv-ops-title = عمليات الإصدار
conv-ops-sub = 5 أعضاء · مكتوم
conv-devon-sub = متصل · الخطوط والنصوص
conv-saved-title = الرسائل المحفوظة
conv-saved-sub = ملاحظات وصور ولقطات
ann-core = تجميد الإصدار الجمعة 18:00. شغّل ./gradlew check --configuration-cache قبل الرفع، وأبلغ عن أي خلل في WebView أو لقطات الشاشة مع صور مشروحة.
ann-design = استخدم رموز ThemePalette الدلالية لكل الأسطح والحدود لضمان توازن المظهر الفاتح والداكن وعالي التباين.
ann-ops = تحافظ جميع الأمثلة على انعدام java.desktop والانعكاس البرمجي. تحقّق عبر :oruto-arch-checks:check.

## Seeded Messages
seed-core-1 = ثبّتت Maya Lin إعلانًا للمجموعة
seed-core-2 = صباح الخير جميعًا! وصل إصلاح ترتيب WebView2 ومزامنة الظهور على Win32 بنجاح.
seed-core-3 = تم التحقق على D3D11 و Vulkan — التمرير والتصغير/الاستعادة وحجب النوافذ تجتاز 100%.
seed-core-4 = لقطة توقيت الإطارات بمعدل 60 Hz بعد إعادة استخدام الشرائط المتفرقة:
seed-core-5 = منحنى سلس للغاية! أصبحنا جاهزين لتجربة مثال الدردشة المستقل مع أداة لقطة الشاشة.
seed-core-6 = اكتمل الفحص: جميع الوحدات الأساسية وضوابط البنية اجتازت دون انعكاس.
seed-design-1 = أنشأت Elena Sato استوديو التصميم والحركة
seed-design-2 = أشارك دراسة انكسار الزجاج السائل المحدّثة للأسطح الفاتحة والداكنة.
seed-design-3 = اختبار تشتت الحافة البصرية بمعامل انكسار 1.52:
seed-maya-1 = مرحبًا! هل يمكنك التقاط صورة سريعة لشريط الإدخال الجديد عندما يتاح لك؟
seed-maya-2 = يمكنك النقر على زر لقطة الشاشة أو الضغط على Ctrl+Alt+A للرسم والإرسال مباشرة.
seed-ops-1 = تم تحديث قائمة تحقق عمليات الإصدار
seed-ops-2 = تقسيم الخطة C يبقي الأمثلة نظيفة وبأقل صلاحيات دون وصول أصلي في الدردشة.
seed-ops-3 = تم تفعيل فحوصات الدخان دون واجهة عبر example-common و example-chat.
seed-devon-1 = تم ربط احتياطي الإيموجي الملون عبر HarfRust من خلال ExampleFonts.resources().
seed-devon-2 = ممتاز، الإيموجي والاختصارات تظهر بوضوح تام.
seed-saved-1 = مساحة ملاحظات شخصية — محفوظة محليًا في الذاكرة
seed-saved-2 = تلميح: أسقط صور PNG/JPG/WebP في النافذة أو الصقها عبر Ctrl+V.

## Offline Auto-Replies
reply-image = وصلتني اللقطة بوضوح ممتاز! سأراجع تفاصيل التخطيط وأرد قريبًا.
reply-sticker = ملصق رائع! مستعدون للمرحلة التالية.
reply-hello = أهلاً! كل شيء يعمل بسلاسة على آخر نسخة.
reply-screen = جرّب زر لقطة الشاشة أو Ctrl+Alt+A للرسم أو التثبيت أو الإرسال مباشرة.
reply-maya = رائع! سأراجعها مباشرة بعد فحص توقيت الإطارات.
reply-default = تم الاستلام — عمل رائع على تحسين توقيت المظللات.
