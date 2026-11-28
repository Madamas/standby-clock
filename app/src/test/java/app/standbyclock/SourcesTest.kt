package app.standbyclock

import android.app.usage.UsageEvents.Event
import app.standbyclock.data.ImmichSource
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.model.PhotoSourceType
import app.standbyclock.service.ResumedActivities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmichLinkTest {
    @Test fun shareKeyLink() {
        val l = ImmichSource.parse("https://photos.example.com/share/AbC-123_x")!!
        assertEquals("https://photos.example.com", l.server)
        assertEquals("AbC-123_x", l.key)
        assertEquals("key=AbC-123_x", l.auth)
    }

    @Test fun customSlugWithPortSubPathAndTrailingBits() {
        val l = ImmichSource.parse("  http://192.168.1.5:2283/immich/s/holidays-2026/?x=1 ")!!
        assertEquals("http://192.168.1.5:2283/immich", l.server)
        assertNull(l.key)
        assertEquals("holidays-2026", l.slug)
        assertEquals("slug=holidays-2026", l.auth)
    }

    @Test fun notAShareLink() {
        assertNull(ImmichSource.parse(""))
        assertNull(ImmichSource.parse("photos.example.com/share/abc"))
        assertNull(ImmichSource.parse("https://photos.example.com/albums/123"))
        assertNull(ImmichSource.parse("https://photos.example.com/share/abc/photos/1"))
        assertNull(ImmichSource.parse("ftp://photos.example.com/share/abc"))
    }
}

class ResumedActivitiesTest {
    @Test fun appSwitchingBetweenItsOwnScreensStaysInFront() {
        val t = ResumedActivities()
        t.apply(Event.ACTIVITY_RESUMED, "com.video", "Main")
        t.apply(Event.ACTIVITY_PAUSED, "com.video", "Main")
        t.apply(Event.ACTIVITY_RESUMED, "com.video", "Player")
        t.apply(Event.ACTIVITY_STOPPED, "com.video", "Main") // arrives after the new screen resumed
        assertEquals(setOf("com.video"), t.packages())
    }

    @Test fun leavingTheAppClearsIt() {
        val t = ResumedActivities()
        t.apply(Event.ACTIVITY_RESUMED, "com.video", "Player")
        t.apply(Event.ACTIVITY_PAUSED, "com.video", "Player")
        t.apply(Event.ACTIVITY_RESUMED, "com.launcher", "Home")
        assertEquals(setOf("com.launcher"), t.packages())
        t.apply(Event.DEVICE_SHUTDOWN, null, null)
        assertTrue(t.packages().isEmpty())
    }
}

class PermissionUseTest {
    @Test fun photoAccessOnlyCountsForPhonePhotos() {
        assertTrue(AppPermission.Photos.isUsed(AppSettings()))
        assertFalse(AppPermission.Photos.isUsed(AppSettings(photoSource = PhotoSourceType.Immich)))
    }

    @Test fun usageAccessOnlyCountsWithExcludedApps() {
        assertFalse(AppPermission.UsageAccess.isUsed(AppSettings()))
        assertTrue(AppPermission.UsageAccess.isUsed(AppSettings(excludedApps = setOf("com.video"))))
    }
}
