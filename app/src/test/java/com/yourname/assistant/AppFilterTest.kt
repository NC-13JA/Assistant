package com.yourname.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {
    @Test fun emptyQueryMatchesAllApps() {
        assertTrue(AppFilter.matches("  ", "Settings", "com.android.settings"))
    }
    @Test fun labelSearchIsCaseInsensitive() {
        assertTrue(AppFilter.matches("SET", "Settings", "com.android.settings"))
    }
    @Test fun packageNameCanBeSearched() {
        assertTrue(AppFilter.matches("android.settings", "Settings", "com.android.settings"))
    }
    @Test fun unrelatedQueryDoesNotMatch() {
        assertFalse(AppFilter.matches("camera", "Settings", "com.android.settings"))
    }
}
