package com.muthukumar.augur.core.context

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class OngoingKindTest {
    @Test fun `a task in progress is told by its category or its media style`() {
        assertEquals(OngoingKind.NAVIGATION, OngoingKind.of(Notification.CATEGORY_NAVIGATION, null))
        assertEquals(OngoingKind.CALL, OngoingKind.of(Notification.CATEGORY_CALL, null))
        assertEquals(OngoingKind.MEDIA, OngoingKind.of(null, Notification.MediaStyle::class.java.name))
        assertNull(OngoingKind.of(Notification.CATEGORY_MESSAGE, null))
    }
}
