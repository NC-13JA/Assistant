package com.yourname.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class UltronCommandRouterTest {
    @Test fun arabicRootRequestsMapToRootCheck() {
        assertEquals(UltronCommandRouter.Action.ROOT_CHECK, UltronCommandRouter.resolve("افحص صلاحيات الروت"))
        assertEquals(UltronCommandRouter.Action.ROOT_CHECK, UltronCommandRouter.resolve("تحقق من KernelSU"))
    }

    @Test fun arabicAndEnglishSystemRequestsMapToFullScan() {
        assertEquals(UltronCommandRouter.Action.FULL_SCAN, UltronCommandRouter.resolve("افحص الهاتف بالكامل"))
        assertEquals(UltronCommandRouter.Action.FULL_SCAN, UltronCommandRouter.resolve("run full device scan"))
        assertEquals(UltronCommandRouter.Action.FULL_SCAN, UltronCommandRouter.resolve("ابحث عن الأخطاء في النظام"))
    }

    @Test fun hardwareChecksAreSeparated() {
        assertEquals(UltronCommandRouter.Action.MEMORY_CHECK, UltronCommandRouter.resolve("كم الرام المستخدم"))
        assertEquals(UltronCommandRouter.Action.STORAGE_CHECK, UltronCommandRouter.resolve("check storage space"))
        assertEquals(UltronCommandRouter.Action.BATTERY_CHECK, UltronCommandRouter.resolve("افحص البطارية"))
        assertEquals(UltronCommandRouter.Action.NETWORK_CHECK, UltronCommandRouter.resolve("network status"))
    }

    @Test fun ordinaryConversationIsNotMistakenForASystemCommand() {
        assertEquals(UltronCommandRouter.Action.CHAT, UltronCommandRouter.resolve("اشرح لي كيف يعمل الذكاء الاصطناعي"))
    }

    @Test fun greetingsAndModesAreRecognized() {
        assertEquals(UltronCommandRouter.Action.GREETING, UltronCommandRouter.resolve("Ultron hi"))
        assertEquals(UltronCommandRouter.Action.RED_MODE, UltronCommandRouter.resolve("فعل الوضع الجاد"))
        assertEquals(UltronCommandRouter.Action.BLUE_MODE, UltronCommandRouter.resolve("activate blue"))
    }
    @Test fun errorRequestsAndAppLaunchAreRouted() {
        assertEquals(UltronCommandRouter.Action.FULL_SCAN, UltronCommandRouter.resolve("check for errors"))
        assertEquals(UltronCommandRouter.Action.OPEN_APP, UltronCommandRouter.resolve("open WhatsApp"))
        assertEquals(UltronCommandRouter.Action.OPEN_APP, UltronCommandRouter.resolve("شغل كروم"))
        assertEquals(UltronCommandRouter.Action.STOP, UltronCommandRouter.resolve("Ultron stop"))
    }

}
