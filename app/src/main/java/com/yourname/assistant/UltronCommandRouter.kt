package com.yourname.assistant

import java.text.Normalizer
import java.util.Locale

/**
 * Maps natural Arabic/English requests to a small, auditable set of read-only actions.
 * Unknown requests remain ordinary conversation; no model-generated shell command is executed.
 */
internal object UltronCommandRouter {
    enum class Action {
        STOP, GREETING, FULL_SCAN, ERROR_SCAN, ROOT_CHECK,
        MEMORY_CHECK, STORAGE_CHECK, CPU_CHECK, BATTERY_CHECK, NETWORK_CHECK, LOG_CHECK,
        RED_MODE, BLUE_MODE, OPEN_APP, CHAT
    }

    fun normalize(value: String): String {
        val plain = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return plain.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ى', 'ي').replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }

    fun resolve(spoken: String): Action {
        val n = normalize(spoken)
        if (n.isBlank()) return Action.CHAT

        if (hasAny(n, "ultron stop", "اولترون توقف", "الترون توقف", "توقف يا اولترون",
                "اوقف اولترون", "اوقف المساعد", "اسكت يا اولترون", "stop listening", "stop assistant"))
            return Action.STOP

        if (hasAny(n, "الوضع الاحمر", "الوضع الجاد", "النظام الاحمر", "فعل الوضع الجاد",
                "شغل الوضع الاحمر", "red mode", "serious mode", "activate red", "deep mode"))
            return Action.RED_MODE
        if (hasAny(n, "الوضع الازرق", "الوضع العادي", "النظام الازرق", "فعل الوضع العادي",
                "شغل الوضع الازرق", "blue mode", "normal mode", "activate blue"))
            return Action.BLUE_MODE

        if (hasAny(n, "مرحبا", "اهلا", "السلام عليكم", "صباح الخير", "مساء الخير",
                "كيف حالك", "hi ultron", "ultron hi", "hello ultron", "hey ultron", "good morning"))
            return Action.GREETING

        if (hasAny(n, "افحص صلاحيات الروت", "تحقق من الروت", "افحص الروت", "هل الروت يعمل",
                "هل لدي روت", "هل عندك صلاحية الروت", "حالة الروت", "تحقق من kernelsu",
                "check root", "verify root", "root status", "test root", "kernelsu status"))
            return Action.ROOT_CHECK

        if (hasAny(n, "افحص الرام", "افحص الذاكرة", "استهلاك الذاكرة", "حالة الذاكرة",
                "كم الرام المستخدم", "memory usage", "check memory", "check ram", "ram status"))
            return Action.MEMORY_CHECK

        if (hasAny(n, "افحص التخزين", "مساحة التخزين", "المساحة المتبقية", "كم مساحة فارغة",
                "حالة التخزين", "check storage", "storage space", "disk space", "free space"))
            return Action.STORAGE_CHECK

        if (hasAny(n, "افحص المعالج", "حالة المعالج", "استهلاك المعالج", "معلومات المعالج",
                "check cpu", "cpu usage", "processor status", "cpu information"))
            return Action.CPU_CHECK

        if (hasAny(n, "افحص البطارية", "حالة البطارية", "معلومات البطارية", "حرارة البطارية",
                "check battery", "battery status", "battery health"))
            return Action.BATTERY_CHECK

        if (hasAny(n, "افحص الشبكة", "افحص الانترنت", "حالة الاتصال", "تحقق من الاتصال",
                "check network", "network status", "check internet", "connection status"))
            return Action.NETWORK_CHECK

        if (hasAny(n, "افحص السجلات", "حلل السجلات", "اقرا السجلات", "سجل الهاتف",
                "سجلات الهاتف", "اخطاء logcat", "افحص logcat", "analyze logs", "check logs",
                "read logs", "logcat errors", "phone logs"))
            return Action.LOG_CHECK

        if (hasAny(n, "افحص الهاتف", "افحص النظام", "فحص شامل", "تشخيص الهاتف",
                "شخص الهاتف", "حلل النظام", "ابحث عن الاخطاء", "افحص الاخطاء",
                "هل توجد اخطاء", "اكتشف المشاكل", "افحص الجهاز", "فحص الجهاز",
                "run diagnostics", "full device scan", "scan my phone", "check my phone",
                "check system", "system diagnostics", "find system errors", "scan device",
                "analyze my phone", "system health", "افحص اخطاء النظام", "افحص اخطاء الهاتف",
                "ما خطب الهاتف", "ما مشكلة الهاتف", "الهاتف بطيء", "هاتف بطيء",
                "الهاتف يعلق", "الهاتف يتجمد", "الهاتف يسخن", "حرارة الهاتف مرتفعة",
                "البطارية تنفد بسرعة", "الجهاز يعيد التشغيل", "التطبيقات تنهار",
                "phone is slow", "my phone is lagging", "phone keeps freezing",
                "phone is overheating", "battery drains fast", "apps keep crashing",
                "my phone has a problem", "what is wrong with my phone", "check my device for errors",
                "my phone is not working", "my device is malfunctioning", "diagnose my device",
                "check for errors", "run a diagnostic", "diagnose phone", "ultron scan",
                "check the phone", "scan the phone", "check this phone",
                "افحص كل شيء", "افحص كل شي", "شخص الجهاز", "هل هاتفي يسخن", "هاتف يسخن",
                "التلفون بطيء", "التلفون يهنج", "الجهاز ثقيل", "مشكلة حرارة الهاتف",
                "حرارة الجهاز مرتفعة", "هل يوجد خلل", "هل يوجد عطل",
                "اريد فحص الهاتف", "اريدك تفحص الهاتف", "اريدك ان تفحص الهاتف",
                "ممكن تفحص الهاتف", "قم بفحص الهاتف", "افحص جهازي", "افحصلي الهاتف",
                "افحصلي التليفون", "شوفلي الهاتف", "شوفلي التليفون", "شوف مشاكل الهاتف",
                "شوف مشاكل الجهاز", "واش راه صاري في الهاتف", "واش فيه التليفون",
                "دير فحص للهاتف", "حلل مشاكل الهاتف", "الهاتف فيه مشكلة",
                "فيه مشكلة في الهاتف", "الهاتف لا يعمل بشكل طبيعي", "هاتفي بطيء",
                "ليش الهاتف بطيء", "لماذا الهاتف بطيء"))
            return Action.FULL_SCAN

        if (listOf("افتح", "شغل", "قم بفتح", "open", "launch", "start", "run")
                .any { n.startsWith(normalize(it) + " ") })
            return Action.OPEN_APP

        return Action.CHAT
    }

    private fun hasAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text.contains(normalize(it)) }
}
