package com.jsos.phone.hud

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import com.jsos.core.protocol.HudAppNoticeBody
import com.jsos.phone.data.HudNotificationSettings
import com.jsos.phone.data.HudNotificationStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HudNotificationRelayTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sent = mutableListOf<HudAppNoticeBody>()
    private val relay = HudNotificationRelay(sent::add)
    private val mail = "example.mail"
    private val picked = HudNotificationSettings(setOf(mail))
    private val allowed = NoticeRank(true, false)

    @Suppress("DEPRECATION")
    private fun note(
        pkg: String = mail, id: Int = 3, at: Long = 1_000, title: String = "Post",
        body: String = "Eine Testnachricht", flags: Int = 0, visibility: Int = Notification.VISIBILITY_PRIVATE,
        user: UserHandle = Process.myUserHandle(), category: String? = null,
    ): StatusBarNotification {
        val n = Notification.Builder(context, "messages")
            .setContentTitle(title).setContentText(body).setVisibility(visibility).setCategory(category)
            .setSmallIcon(android.R.drawable.ic_dialog_email).build()
        n.flags = flags
        return StatusBarNotification(pkg, pkg, id, null, 10020, 1, 0, n, user, at)
    }

    private fun post(n: StatusBarNotification, cfg: HudNotificationSettings = picked, locked: Boolean = false,
                     rank: NoticeRank? = allowed, connected: Long = 900, now: Long = 1_050) {
        relay.post(n, cfg, context.packageName, connected, now, locked, { rank }) { "Mail" }
    }

    @Test fun onlyOptedInFreshPersonalPostsTouchRankingOrLabels() {
        for ((notice, settings) in listOf(
            note() to HudNotificationSettings(),
            note() to picked.copy(enabled = false), note(pkg = "elsewhere") to picked,
            note(pkg = context.packageName) to HudNotificationSettings(setOf(context.packageName)),
            note(at = 800) to picked,
        )) {
            relay.post(notice, settings, context.packageName, 900, 1_050, false,
                { error("ranking queried for ineligible post") }) { error("label queried for ineligible post") }
        }
        post(note(), now = 60_000)
        post(note(), rank = null)
        post(note(), rank = NoticeRank(false, false))
        post(note(user = UserHandle.getUserHandleForUid(1100020)))
        assertTrue(sent.isEmpty())
        post(note())
        assertEquals(1, sent.size)
        assertEquals("Mail", sent.single().app)
        assertEquals("Post", sent.single().title)
        assertEquals("", sent.single().text)
        assertNotEquals(note().key, sent.single().id)
    }

    @Test fun repeatedUpdatesAndRemovalOnlyAffectTheirOwnCard() {
        val a = note()
        post(a)
        val first = sent.single().id
        post(a)
        post(note(at = 1_010, body = "Anderer Text im verborgenen Feld"))
        assertEquals(1, sent.size)
        assertEquals(1_000L, sent.single().postedAtMs)
        post(note(id = 3, at = 1_025, title = "Andere Überschrift"))
        assertEquals(1_025L, sent.last().postedAtMs)
        assertEquals(first, sent.last().id)
        post(note(id = 3, title = "Still aktualisiert", flags = Notification.FLAG_ONLY_ALERT_ONCE))
        assertEquals(2, sent.size)
        val b = note(id = 4)
        post(b)
        val second = sent.last().id
        assertNotEquals(first, second)
        relay.remove(a.key)
        assertTrue(sent.last().removed)
        assertEquals(first,sent.last().id)
        relay.remove(b.key)
        assertTrue(sent.last().removed)
        assertEquals(second,sent.last().id)
    }

    @Test fun privacyResetRetractsEvenAnEarlierCardWhenTheLatestPostDidNotReachHud() {
        post(note(id = 1))
        post(note(id = 2))
        relay.reset()
        assertEquals(HudAppNoticeBody.clearAll(), sent.last())
        relay.reset()
        assertEquals(HudAppNoticeBody.clearAll(), sent.last())
        val n = sent.size
        relay.remove(note(id = 1).key)
        assertEquals(n, sent.size)
    }

    @Test fun previewIsBoundedSanitizedAndNeverShownOnLockScreen() {
        post(note(title = "Hinweis\nneu", body = "🚀".repeat(90)), cfg = picked.copy(preview = true))
        assertEquals("Hinweis neu", sent.last().title)
        assertTrue(sent.last().text.length in 1..120)
        assertFalse(sent.last().text.last().isHighSurrogate())
        relay.rankingChanged(locked = true) { allowed }
        assertTrue(sent.last().removed)
        post(note(), cfg = picked.copy(preview = true), locked = true)
        assertEquals("Neue Mitteilung", sent.last().title)
        assertEquals("", sent.last().text)
        post(note(visibility = Notification.VISIBILITY_SECRET), locked = true)
        assertTrue(sent.last().removed)
        val n = sent.size
        post(note(), locked = true, rank = NoticeRank(true, true))
        assertEquals(n, sent.size)
    }

    @Test fun systemSummariesServicesMediaLocalOnlyAndRoutesDoNotCoverChat() {
        for (f in listOf(Notification.FLAG_GROUP_SUMMARY, Notification.FLAG_ONGOING_EVENT,
            Notification.FLAG_FOREGROUND_SERVICE, Notification.FLAG_LOCAL_ONLY)) post(note(flags = f))
        for (c in listOf(Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SERVICE)) post(note(category = c))
        assertTrue(sent.isEmpty())
        post(note())
        relay.rankingChanged(locked = false) { NoticeRank(false, false) }
        assertTrue(sent.last().removed)
    }

    @Test fun honorsRankFocusChannelAndPeekSuppression() {
        fun allowed(importance: Int = 3, suspended: Boolean = false, focus: Boolean = true, ambient: Boolean = false,
                    effects: Int = 0, channel: Int? = 3, audible: Boolean = true) =
            NoticeRank.mayInterrupt(importance, suspended, focus, ambient, effects, channel, audible)
        assertTrue(allowed())
        assertFalse(allowed(importance = NotificationManager.IMPORTANCE_LOW))
        assertFalse(allowed(channel = NotificationManager.IMPORTANCE_NONE))
        assertFalse(allowed(suspended = true))
        assertFalse(allowed(focus = false))
        assertFalse(allowed(ambient = true))
        assertFalse(allowed(audible = false))
        assertFalse(allowed(effects = NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK))
    }

    @Test fun olderAndroidRequiresAnExplicitlyPublicChannelWhileLocked() {
        assertTrue(NoticeRank.hiddenOnLock(null,null))
        assertTrue(NoticeRank.hiddenOnLock(null,Notification.VISIBILITY_PRIVATE))
        assertTrue(NoticeRank.hiddenOnLock(null,Notification.VISIBILITY_SECRET))
        assertFalse(NoticeRank.hiddenOnLock(null,Notification.VISIBILITY_PUBLIC))
        assertTrue(NoticeRank.hiddenOnLock(Notification.VISIBILITY_SECRET,Notification.VISIBILITY_PUBLIC))
        assertFalse(NoticeRank.hiddenOnLock(Notification.VISIBILITY_PRIVATE,Notification.VISIBILITY_PRIVATE))
    }

    @Test fun disablingDeliveryClearsTheCurrentCardAndPreservesSavedChoicesAcrossInstances() {
        val phone = HudNotificationStore(context)
        phone.setSelected(mail, true)
        phone.setPreview(true)
        val hud = HudNotificationStore(context)
        val unregister = phone.observe(relay::reset)
        try {
            post(note(), hud.read())
            assertEquals("Eine Testnachricht", sent.single().text)

            hud.setEnabled(false)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(sent.last().clearsAll)
            assertEquals(HudNotificationSettings(setOf(mail), preview = true, enabled = false), phone.read())
            val before = sent.size
            hud.setEnabled(false)
            post(note(id = 9), phone.read())
            assertEquals(before, sent.size)

            phone.setEnabled(true)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(sent.drop(before).all { it.removed })
            post(note(id = 10, title = "Frisch"), HudNotificationStore(context).read())
            assertEquals("Frisch", sent.last().title)
            assertEquals("Eine Testnachricht", sent.last().text)
        } finally {
            unregister()
        }
    }

    @Test fun packageSelectionPersistsButSeeingASenderDoesNotOptItIn() {
        val store = HudNotificationStore(context)
        assertEquals(HudNotificationSettings(), store.read())
        HudNotificationStore.observeSender(mail)
        assertTrue(store.apps().any { it.packageName == mail })
        assertTrue(store.read().selected.isEmpty())
        store.setSelected(mail, true)
        store.setPreview(true)
        assertEquals(HudNotificationSettings(setOf(mail),true), HudNotificationStore(context).read())
        assertEquals(setOf(mail), store.setSelected(context.packageName,true).selected)
        assertTrue(store.setSelected(mail,false).selected.isEmpty())
    }
}
