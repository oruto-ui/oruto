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
nav-all = المحادثات
nav-groups = المجموعات
nav-direct = جهات الاتصال
nav-screenshot = لقطة شاشة
chats-title = المحادثات
filter-all = الكل
filter-groups = المجموعات
filter-direct = المباشرة
search-chats = بحث
flag-pin = مثبّت
flag-mute = مكتوم
flag-pin-mute = مثبّت · مكتوم
status-typing = يكتب…
menu-pin-toggle = تثبيت / إلغاء التثبيت
menu-mute-toggle = كتم / إلغاء الكتم
menu-mark-unread = تعيين كغير مقروءة

## Workspace Header, Announcement & Search
tooltip-search-messages = البحث في الرسائل
tooltip-toggle-drawer = معلومات المجموعة
tooltip-dismiss-announcement = إخفاء
tooltip-close-search = إغلاق البحث
btn-edit = تعديل
search-messages-placeholder = البحث في الرسائل
dialog-announcement-title = إعلان المجموعة
dialog-announcement-placeholder = اكتب إعلانًا لأعضاء المجموعة…
btn-save = حفظ
btn-cancel = إلغاء
announcement-empty = لا يوجد إعلان بعد.
announcement-updated-toast = تم تحديث الإعلان
announcement-updated-system = قمت بتحديث الإعلان

## Messages, Roles & Context Actions
self-name = أنت
role-owner = المالك
role-admin = مشرف
role-bot = مساعد
menu-reply = رد
menu-copy-text = نسخ
menu-pin-desktop = تثبيت
menu-recall = استرجاع
msg-recalled-system = قمت باسترجاع رسالة
preview-image = [صورة] { $text }
preview-sticker = [ملصق] { $label }
replying-to = { $sender }: { $preview }

## Composer & Emoji Popover
btn-emoji = إيموجي
btn-image = صورة
toggle-hide-capture = إخفاء عند الالتقاط
menu-hide-on-capture = إخفاء النافذة عند الالتقاط
menu-global-hotkey = اختصار عام (Ctrl+Alt+A)
hotkey-on = Ctrl+Alt+A: مفعّل
hotkey-off = الاختصار: متوقف
composer-hint = Enter للإرسال
btn-send = إرسال
tab-emoji = إيموجي
tab-stickers = ملصقات
tooltip-cancel-reply = إلغاء الرد
tooltip-remove-attachment = إزالة

## Right Drawer & Lightbox
section-announcement = الإعلان
section-shared-media = { $count ->
    [zero] لا وسائط
    [one] الوسائط (عنصر واحد)
    [two] الوسائط (عنصران)
    [few] الوسائط ({ INTEGER($count) })
    [many] الوسائط ({ INTEGER($count) })
   *[other] الوسائط ({ INTEGER($count) })
}
section-members = { $total ->
    [zero] الأعضاء (لا أحد)
    [one] عضو واحد ({ INTEGER($online) } متصل)
    [two] عضوان ({ INTEGER($online) } متصل)
    [few] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
    [many] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
   *[other] الأعضاء ({ INTEGER($total) } · { INTEGER($online) } متصل)
}
section-members-count = { $total ->
    [zero] الأعضاء (0)
    [one] عضو واحد
    [two] عضوان
    [few] الأعضاء ({ INTEGER($total) })
    [many] الأعضاء ({ INTEGER($total) })
   *[other] الأعضاء ({ INTEGER($total) })
}
search-members = بحث
menu-mention = إشارة
menu-direct-message = رسالة
toast-thread-note = تم فتح ملاحظة لـ { $name }
btn-copy = نسخ
btn-pin = تثبيت
btn-save-png = حفظ
btn-close = إغلاق

## Dialogs & Toasts
dlg-attach-image = إرفاق صورة
dlg-filter-images = صور
dlg-save-image = حفظ الصورة
dlg-save-screenshot = حفظ لقطة الشاشة
dlg-filter-png = صورة PNG
toast-file-picker-unavailable = منتقي الملفات غير متاح.
toast-attached = تم إرفاق { $name }
toast-read-image-failed = تعذّرت قراءة الصورة.
toast-clipboard-pasted = تم لصق الصورة
toast-clipboard-copy-unavailable = نسخ الصور غير متاح.
toast-copied = تم النسخ
toast-image-copied = تم نسخ الصورة
toast-hotkey-released = تم إيقاف الاختصار.
toast-hotkey-unavailable = الاختصارات العامة غير متاحة.
toast-hotkey-failed = تعذّر تسجيل Ctrl+Alt+A.
toast-hotkey-active = تم تفعيل Ctrl+Alt+A.
toast-save-unavailable = الحفظ غير متاح.
toast-saved = تم حفظ { $name }
toast-save-failed = فشل الحفظ.
toast-screenshot-sent = تم إرسال اللقطة ({ INTEGER($width) } × { INTEGER($height) })
toast-screenshot-unavailable = التقاط الشاشة غير متاح.
toast-screenshot-failed = تعذّر فتح أداة الالتقاط.
toast-screenshot-cancelled = تم إلغاء اللقطة.
toast-screenshot-copied = تم نسخ اللقطة.
toast-pin-copied = تم نسخ الصورة المثبّتة.
toast-pin-failed = تعذّر التثبيت.

## Screenshot Overlay
overlay-window-title = لقطة شاشة
overlay-hint = اسحب للتحديد · نقر مزدوج أو Enter للإرسال · Esc للإلغاء
overlay-size = { INTEGER($width) } × { INTEGER($height) }
tool-rect = مستطيل
tool-ellipse = بيضاوي
tool-arrow = سهم
tool-brush = فرشاة
tool-mosaic = تمويه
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
title-rendering-lead = تصميم المنتج
title-typography = الخطوط
title-design-systems = أنظمة التصميم
title-platform-win32 = تطوير
title-vulkan = رسومات
title-build-release = عمليات
title-accessibility = بحث
title-shaders = تصوير
title-automated-checks = تقويم
title-developer = عضو

## Conversations & Announcements
conv-core-title = التصميم والمنتج
conv-core-sub = 10 أعضاء
conv-design-title = نادي التصوير
conv-design-sub = 7 أعضاء
conv-maya-sub = متصل
conv-ops-title = الغداء والقهوة
conv-ops-sub = 5 أعضاء
conv-devon-sub = متصل
conv-saved-title = نقل الملفات
conv-saved-sub = حفظ مؤقت محلي
ann-core = اجتماع المراجعة الساعة 3:00 في القاعة 402. أرسلوا المسودات قبل الظهر.
ann-design = نزهة التصوير يوم السبت عند النهر وقت الغروب.
ann-ops = شاركوا اقتراحات الغداء قبل 11:30.

## Seeded Messages
seed-core-1 = ثبّتت Maya Lin إعلانًا
seed-core-2 = صباح الخير! ألقوا نظرة على المسودة قبل اجتماع الساعة 3.
seed-core-3 = مناسب لي
seed-core-4 = أحدث مخطط لثبات 60 Hz:
seed-core-5 = ممتاز!
seed-core-6 = تذكير: اجتماع المراجعة بعد 30 دقيقة (402).
seed-design-1 = أنشأت Elena Sato نادي التصوير
seed-design-2 = هل نذهب للتصوير عند النهر يوم السبت؟
seed-design-3 = تجربة انعكاس الزجاج من الأسبوع الماضي:
seed-maya-1 = هل يمكنك التقاط صورة سريعة لتلك النافذة؟
seed-maya-2 = اضغط أيقونة المقص فوق المربع للرسم والإرسال هنا.
seed-ops-1 = ماذا سنأكل اليوم؟
seed-ops-2 = مطعم الرامن الجديد بالأسفل ممتاز.
seed-ops-3 = أنا معكم
seed-devon-1 = حزمة الملصقات الجديدة لطيفة
seed-devon-2 = فعلًا، ولصق الصور مباشرة مريح جدًا.
seed-saved-1 = الحفظ المؤقت المحلي مفعّل
seed-saved-2 = اسحب الصور هنا أو اضغط Ctrl+V للحفظ المؤقت.

## Offline Auto-Replies
reply-image = وصلت بوضوح! شكرًا.
reply-sticker = ملصق جميل!
reply-hello = أهلًا!
reply-screen = استخدم أيقونة المقص أو Ctrl+Alt+A.
reply-maya = حسنًا، سأراجعها بعد قليل.
reply-default = تم، شكرًا!
