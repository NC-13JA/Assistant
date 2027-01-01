package com.yourname.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {
    @Test
    fun emptyQueryMatchesEveryApplication() {
        assertTrue(AppFilter.matches("", "Minecraft", "com.mojang.minecraftpe"))
        assertTrue(AppFilter.matches("   ", "Minecraft", "com.mojang.minecraftpe"))
    }

    @Test
    fun labelSearchIsCaseInsensitiveAndTrimmed() {
        assertTrue(AppFilter.matches("  mine ", "Minecraft", "com.mojang.minecraftpe"))
        assertFalse(AppFilter.matches("roblox", "Minecraft", "com.mojang.minecraftpe"))
    }

    @Test
    fun packageNameCanBeSearched() {
        assertTrue(AppFilter.matches("mojang", "Minecraft", "com.mojang.minecraftpe"))
        assertTrue(AppFilter.matches("COM.MOJANG", "Minecraft", "com.mojang.minecraftpe"))
    }
}
