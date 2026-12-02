package com.kheyr.sms.settings

import com.kheyr.sms.util.PersianTextNormalizer
import java.util.Locale

/** Search both supported languages regardless of the current display language. */
internal enum class SettingsTopic(
    val category: SettingsCategory,
    val english: String,
    val persian: String,
    aliases: String,
) {
    Previews(SettingsCategory.Notifications, "Notification previews", "پیش‌نمایش اعلان‌ها", "sender content message text privacy نمایش فرستنده متن پیام اعلان"),
    Alerts(SettingsCategory.Notifications, "Vibration and lock screen alerts", "لرزش و اعلان صفحهٔ قفل", "notifications sound channel permissions visibility vibration صدای اعلان مجوز پنهان قفل صفحه"),
    QuietHours(SettingsCategory.Notifications, "Quiet hours", "ساعت‌های سکوت", "notification silence time range night do not disturb بی صدا شب زمان اعلان مزاحم"),
    UnknownSenders(SettingsCategory.UnknownSenders, "Alerts from unknown senders", "اعلان‌های فرستندگان ناشناس", "contacts unknown numbers contacts-only شماره ناشناس مخاطبان"),
    SpamReview(SettingsCategory.SpamProtection, "Review spam", "بررسی پوشهٔ هرزنامه", "spam folder counts unwanted messages پوشه اسپم پیام ناخواسته آمار"),
    SpamRules(SettingsCategory.SpamProtection, "Spam rules and downloads", "قواعد هرزنامه و دریافت به‌روزرسانی", "version network offline wifi wi-fi unmetered filtering update نسخه شبکه دانلود فیلتر وای فای آفلاین اسپم"),
    SpamCleanup(SettingsCategory.SpamProtection, "Automatic spam cleanup", "پاک‌سازی خودکار هرزنامه", "retention auto delete bookmark saved age روز نگهداری حذف خودکار اسپم پاکسازی ذخیره شده"),
    SendingOptions(SettingsCategory.DualSim, "Undo send and multipart warning", "لغو ارسال و هشدار پیامک چندبخشی", "delay undo confirmation cost SMS parts multipart five seconds هزینه پیامک تایید تأیید چند قسمتی پنج ثانیه"),
    SendSim(SettingsCategory.DualSim, "Default sending SIM", "سیم‌کارت پیش‌فرض ارسال", "dual sim slot ask line subscription خط انتخاب دوسیم سیم کارت پیشفرض ارسال"),
    Forwarding(SettingsCategory.BaleForwarding, "Message forwarding rules", "قواعد انتقال پیام", "bale chat bot relay transaction summary destination sender group بله ربات مقصد فوروارد فرستنده خلاصه تراکنش"),
    BackupPolicy(SettingsCategory.Sync, "Encrypted sync and backup network", "همگام‌سازی رمزگذاری‌شده و شبکهٔ پشتیبان", "cloud backup wi-fi wifi unmetered mobile data اتصال وای فای اینترنت پشتیبان ابری رمزگذاری همگامسازی"),
    BackupProgress(SettingsCategory.Sync, "Back up now and view progress", "پشتیبان‌گیری دستی و وضعیت همگام‌سازی", "last successful pending changes sync now manual آخرین تغییرات معلق پشتیبان گیری هم اکنون"),
    Desktop(SettingsCategory.DesktopDevices, "Desktop devices", "دستگاه‌های رومیزی", "computer desktop pairing qr relay کامپیوتر رایانه جفت سازی اتصال دستگاه"),
    Storage(SettingsCategory.PrivacySecurity, "Local message storage", "فضای ذخیرهٔ پیام‌های گوشی", "size bytes usage largest thread memory حجم حافظه اشغال فضای گفتگو"),
    Blocked(SettingsCategory.PrivacySecurity, "Blocked senders", "فرستندگان مسدود", "unblock block list number شماره رفع مسدودی فهرست مسدود"),
    Verification(SettingsCategory.PrivacySecurity, "Hide verification messages", "پوشاندن پیام‌های تأیید", "otp code mask login bubble security رمز یکبار مصرف کد تایید پنهان حریم خصوصی"),
    ReviewLinks(SettingsCategory.PrivacySecurity, "Review message links", "بررسی پیوندهای پیام", "url website browser host domain link preview لینک پیوند نشانی دامنه مرورگر"),
    Screenshots(SettingsCategory.PrivacySecurity, "Screen privacy", "حریم خصوصی صفحه‌نمایش", "screenshot screen recording recent apps overview اسکرین شات عکس صفحه ضبط نمای برنامه ها"),
    InboxPreviews(SettingsCategory.PrivacySecurity, "Hide conversation previews", "پنهان‌کردن پیش‌نمایش گفتگوها", "inbox threads draft snippets list privacy متن فهرست صندوق پیش نمایش پیش نویس حریم خصوصی"),
    DirectMessages(SettingsCategory.PrivacySecurity, "Direct messages", "پیام‌های مستقیم", "without phone number بدون شماره تلفن"),
    CloudData(SettingsCategory.PrivacySecurity, "Export or erase cloud data", "دریافت یا حذف داده‌های ابری", "download delete export account json cloud data خروجی دانلود اطلاعات حساب پاک کردن ابری"),
    Language(SettingsCategory.Appearance, "App language", "زبان برنامه", "english farsi persian locale فارسی انگلیسی زبان"),
    Calendar(SettingsCategory.Appearance, "Conversation calendar", "تقویم گفتگوها", "gregorian jalali persian dates میلادی شمسی جلالی تاریخ"),
    Density(SettingsCategory.Appearance, "Compact conversation rows", "ردیف‌های فشردهٔ گفتگو", "spacing avatar density appearance فشردگی تراکم ظاهر فاصله فهرست"),
    Theme(SettingsCategory.Appearance, "App theme", "حالت روشن یا تاریک", "system light dark mode appearance تم زمینه سیستم ظاهر شب"),
    Font(SettingsCategory.Appearance, "Message text size", "اندازهٔ متن پیام", "font reading size larger small accessibility قلم فونت درشت خواندن دسترس پذیری"),
    About(SettingsCategory.About, "Version and privacy policy", "نسخهٔ برنامه و سیاست حریم خصوصی", "about version legal license privacy policy درباره خیر اطلاعات حقوقی"),
    ;

    private val labelKeys = listOf(searchKey(english), searchKey(persian))
    private val vocabulary = labelKeys.joinToString(" ") + " " + searchKey(aliases)

    fun title(locale: Locale) = if (locale.language == "fa") persian else english

    companion object {
        fun search(query: String, supportsAppLanguage: Boolean): List<SettingsTopic> {
            val phrase = searchKey(query)
            if (phrase.isEmpty()) return emptyList()
            val words = phrase.split(' ')
            return entries.asSequence().filter { it != Language || supportsAppLanguage }
                .filter { topic ->
                    words.all { word -> word in topic.vocabulary } ||
                        (phrase.any { it in '\u0600'..'\u06ff' } && phrase.replace(" ", "") in topic.vocabulary.replace(" ", ""))
                }
                .sortedBy { topic ->
                    when {
                        phrase in topic.labelKeys -> 0
                        topic.labelKeys.any { phrase in it } -> 1
                        else -> 2
                    }
                }.toList()
        }
    }
}

private val separators = Regex("[^\\p{L}\\p{Nd}]+")

private fun searchKey(value: String): String =
    PersianTextNormalizer.normalize(value).lowercase(Locale.ROOT)
        .filterNot { it == 'ـ' || it.category == CharCategory.NON_SPACING_MARK }
        .replace(separators, " ").trim()
