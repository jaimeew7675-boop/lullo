package app.lullo

import android.Manifest
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.compose.ui.unit.height
import app.lullo.core.*
import app.lullo.ui.Qr
import kotlinx.serialization.json.JsonObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** The app's own screens, driven through the real protocol between two copies of the shared core. No emulator or phone is involved. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
abstract class AppCase {
    companion object { @BeforeClass @JvmStatic fun fakes() { LulloApp.make = { FakeParts(it, air) } }; lateinit var air: Air }
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    protected lateinit var app: Lullo; protected val parts get() = app.parts as FakeParts; protected var room: Room? = null

    @Before fun start() {
        val t0 = 1_798_020_000_000 - SystemClock.uptimeMillis(); Clock.source = { t0 + SystemClock.uptimeMillis() }; air = Air()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        ui.runOnUiThread { LulloApp.instance.open() }; app = LulloApp.now!!; ui.waitForIdle()
    }
    @After fun end() { room?.on = false; ui.runOnUiThread { app.unwatch(); app.stopNursery() } }
    protected fun run(ms: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); ui.waitForIdle() }
    protected fun tap(t: String) { ui.onAllNodesWithText(t).onFirst().let { n -> try { n.performScrollTo() } catch (_: Throwable) {}; n.performClick() }; ui.waitForIdle() }
    protected fun shows(t: String) = ui.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    protected fun must(t: String) = assertTrue("not on screen: $t", shows(t))
    protected fun notes() = shadowOf(app.ctx.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") ?: "" }
    protected fun shot(name: String) { val d = File(System.getProperty("shots") ?: return).apply { mkdirs() }; val b = ui.onRoot().captureToImage().asAndroidBitmap(); File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    protected fun pair(role: String = "owner"): Room { val r = Room(air).also { room = it }; run(500); ui.runOnUiThread { app.invite = r.invite(role) }; ui.waitForIdle(); tap("Join"); run(1500); must("Waiting for approval".takeIf { shows(it) } ?: "phone’s number"); r.n.accept(r.n.state.asking.single().rid); run(4000); assertEquals(Link.CONNECTED, app.watcher()!!.state.link); return r }
    protected fun words(n: SemanticsNode): String = (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "") + (n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: "") + n.children.joinToString("") { words(it) }
    /** Everything that can be tapped has a name and is at least 48 dp both ways, and nothing runs off the side. */
    protected fun accessible(where: String) { val d = ui.density; val root = ui.onAllNodes(isRoot()).onFirst().fetchSemanticsNode(); val bad = ArrayList<String>()
        for (n in ui.onAllNodes(hasClickAction() and isEnabled()).fetchSemanticsNodes()) { val w = with(d) { n.touchBoundsInRoot.width.toDp() }; val h = with(d) { n.touchBoundsInRoot.height.toDp() }; val name = words(n); if (name.isBlank()) bad.add("no name at ${n.boundsInRoot}"); val shown = n.boundsInRoot; if (shown.height > 2 && (n.size.width / d.density < 47.5 && w < 47.5.dp || n.size.height / d.density < 47.5 && h < 47.5.dp)) bad.add("small: $name ${n.size.width / d.density}×${n.size.height / d.density}"); if ((n.positionInRoot.x < -1 || n.positionInRoot.x + n.size.width > root.size.width + 1) && !name.contains("Today|Insights|Diapers|Pumping|Milk|Growth|Activities|Routines|Handoff|History|Reports|Sleep|Feeding".toRegex())) bad.add("off the side: $name") }
        assertEquals("$where: $bad", 0, bad.size) }
}

class PairingTest : AppCase() {
    @Test fun startScreenExplainsBothRoles() { must("Join a nursery"); must("Make this the nursery"); must("does not monitor breathing"); accessible("start"); shot("start"); tap("Join a nursery"); accessible("join"); shot("join") }
    @Test fun pairingNeedsTheNurserysAccept() {
        val r = Room(air).also { room = it }; run(500); ui.runOnUiThread { app.invite = r.invite("parent") }; ui.waitForIdle(); must("Only continue if you got this invitation"); assertEquals("nothing is sent before the person agrees", null, app.watcher()); tap("Join"); run(1500)
        must("phone’s number"); val a = r.n.state.asking.single(); ui.onNodeWithContentDescription(a.print.toList().joinToString(" ")).assertExists(); shot("waiting"); assertEquals(null, app.watcher()!!.client.pairedRoom); r.n.accept(a.rid); run(4000)
        must("Quiet"); assertTrue(app.watcher()!!.client.pairedRoom != null); assertEquals("parent", app.watcher()!!.state.role); assertTrue("the picture plays only after both sides checked it", parts.hosts[1]!!.playing != null && r.host.video); shot("home"); accessible("home")
    }
    @Test fun aRejectedPhoneGetsNothing() { val r = Room(air).also { room = it }; run(500); ui.runOnUiThread { app.invite = r.invite("parent") }; ui.waitForIdle(); tap("Join"); run(1500); r.n.reject(r.n.state.asking.single().rid); run(1500); must("didn’t work"); assertEquals(null, app.watcher()!!.client.pairedRoom); assertFalse(r.host.video) }
    @Test fun cryingAlarmsAndNotifiesWithTheScreenOff() { val r = pair(); run(6000); ui.runOnUiThread { app.alerts.onScreen = false }; r.loud = .3; run(8000); assertEquals("cry", app.watcher()!!.state.quiet); assertEquals(1 to Alarm.CRY, app.alerts.last); assertTrue(notes().toString(), "Crying in the nursery" in notes()); must("Crying in the nursery"); must("While you check"); must("not the reason for crying"); shot("crying"); r.loud = 0.0; run(40000); assertFalse("the notification goes when it is quiet", "Crying in the nursery" in notes()) }
    @Test fun losingTheConnectionAlarmsEvenWithChimesOffAndComesBack() { pair(); ui.runOnUiThread { app.prefs.set("chime", false); app.watcher()!!.apply(); app.alerts.onScreen = false }; air.down = true; run(12000); assertEquals(1 to Alarm.LOST, app.alerts.last); must("Lost connection to the nursery"); assertFalse(shows("Quiet")); assertTrue(notes().toString(), "Lost connection to the nursery" in notes()); shot("lost"); air.down = false; run(40000); assertEquals(Link.CONNECTED, app.watcher()!!.state.link); must("Quiet"); assertFalse("Lost connection to the nursery" in notes()) }
    @Test fun aBrokenNurseryMicrophoneIsNeverQuiet() { val r = pair(); r.host.m = r.host.m.copy(mic = 2); run(5000); must("Sound unavailable"); assertFalse(app.watcher()!!.state.word == "Quiet"); assertEquals(1 to Alarm.LOST, app.alerts.last) }
    @Test fun thePictureRestsInTheBackground() { val r = pair(); assertTrue(r.host.video); ui.runOnUiThread { app.alerts.onScreen = false }; run(5000); assertTrue("not at once", r.host.video); run(8000); assertFalse("video is off", r.host.video); assertEquals("Quiet", app.watcher()!!.state.word); ui.runOnUiThread { app.alerts.onScreen = true }; run(3000); assertTrue("and back", r.host.video) }
    @Test fun talkingAttachesTheMicrophoneOnlyWhileHeld() { val r = pair(); val h = parts.hosts[1]!!; assertTrue(h.talking.isEmpty()); ui.runOnUiThread { app.watcher()!!.act { talk(true) } }; run(3000); assertEquals(1, h.talking.size); assertTrue(r.host.hearing != null); ui.runOnUiThread { app.watcher()!!.act { talk(false) } }; run(1000); assertTrue(h.talking.isEmpty()); assertEquals(null, r.host.hearing) }
    @Test fun aViewerCannotTalkControlOrSeeCare() { val r = pair("viewer"); assertFalse(shows("Hold to talk")); tap("Soothe"); must("not change the nursery’s sounds"); tap("Care"); must("Care history is for owners and parents"); tap("Settings"); assertFalse(shows("Make an invite")); assertFalse(shows("Clear care history")); assertEquals(0, r.n.state.careEntries) }
    @Test fun ownersInviteAndRemovePhones() { val r = pair(); tap("Settings"); accessible("settings"); shot("settings"); tap("Make an invite"); run(1500); must("Works once"); shot("invite"); r.n.remove(r.n.devices.keys.single()); run(3000); assertNotEquals(Link.CONNECTED, app.watcher()!!.state.link); assertEquals("a removed phone forgets the pairing", null, app.watcher()!!.client.pairedRoom) }
    /** Findings of the independent review of the native code: each of these went wrong before. */
    @Test fun aBabysitterInviteEndsAfterTwelveHours() {
        val r = Room(air).also { room = it }; run(500); val i = r.n.invite("temp"); assertEquals("parent" to 12, i.role to i.hours); assertEquals("an unknown role gets the least", "viewer" to 0, r.n.invite("babysitter").let { it.role to it.hours })
        ui.runOnUiThread { app.invite = r.invite("owner") }; ui.waitForIdle(); tap("Join"); run(1500); r.n.accept(r.n.state.asking.single().rid); run(4000); tap("Settings"); tap("Babysitter (12 hours)"); tap("Make an invite"); run(1500); must("Works once"); ui.runOnUiThread { val j = Invite.parse(app.watcher()!!.state.invite!!.s("link"))!!; val b = FakeHost(air, "sitter"); val c = Client(b, MemoryKey(), JvmCrypto, object : Listener { override fun changed() {}; override fun alarm(kind: Alarm) {} }); b.core = c; c.name = "Sitter"; c.join(j) }; run(3000); r.n.accept(r.n.state.asking.single().rid); run(1000); val d = r.n.state.devices.values.single { it.name == "Sitter" }; assertEquals("parent", d.role); assertTrue("ends in 12 hours", d.exp - Clock.now() in 11 * 3_600_000L..12 * 3_600_000L)
    }
    @Test fun aStrangeBabyNameNeverStopsTheApp() { val r = pair(); ui.runOnUiThread { app.watcher()!!.act { baby("add", name = "<Sam>\u0007") }; assertFalse(app.watcher()!!.client.makeInvite("nonsense")) }; run(1500); assertTrue(r.n.state.babies.any { it.name == "Sam" }); assertEquals("Quiet", app.watcher()!!.state.word) }
    @Test fun aTalkLineThatEndsLetsGoOfTheMicrophone() {
        pair(); val h = parts.hosts[1]!!; ui.runOnUiThread { app.watcher()!!.act { talk(true) } }; run(3000); val line = h.talking.single(); ui.runOnUiThread { app.watcher()!!.client.onRtcClosed(line) }; run(500)
        assertTrue("the microphone is let go", h.talking.isEmpty()); assertFalse(app.watcher()!!.state.talking); ui.runOnUiThread { app.watcher()!!.act { talk(true) } }; run(3000); assertEquals("and Talk works again", 1, h.talking.size)
    }
    @Test fun anOldPictureIsNotCalledLive() { pair(); val h = parts.hosts[1]!!; assertTrue(app.watcher()!!.state.live); h.still = true; ui.runOnUiThread { app.watcher()!!.client.quality("audio") }; run(2000); ui.runOnUiThread { app.watcher()!!.client.quality("auto") }; run(3000); assertFalse("no new frame yet", app.watcher()!!.state.live); h.still = false; run(3000); assertTrue(app.watcher()!!.state.live) }
}

class CareTest : AppCase() {
    /** Turning the phone, a resized window or larger text while a form is open must not close it or lose what was typed. */
    @Test fun aFormSurvivesTurningThePhoneAndLargerText() { val r = pair(); tap("Care"); tap("Bottle"); ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("95")
        fun now(change: android.content.res.Configuration.() -> Unit) { ui.runOnUiThread { val a = ui.activity; a.window.decorView.dispatchConfigurationChanged(android.content.res.Configuration(a.resources.configuration).apply(change)) }; run(1000); must("Add: Bottle"); ui.onNode(hasSetTextAction() and hasText("95")).assertExists() }
        now { screenWidthDp = 740; screenHeightDp = 360; orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE }; now { }; now { fontScale = 2f }; now { }
        tap("Save"); run(1500); assertTrue(r.host.db.all().joinToString().contains("\"ml\":95")) }
    /** The system must not restart the screen for these either. */
    @Test fun theScreenHandlesTheseChangesItself() { val f = app.ctx.packageManager.getActivityInfo(ui.activity.componentName, 0).configChanges; for (c in listOf(android.content.pm.ActivityInfo.CONFIG_ORIENTATION, android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE, android.content.pm.ActivityInfo.CONFIG_FONT_SCALE, android.content.pm.ActivityInfo.CONFIG_UI_MODE)) assertTrue("$c", f and c != 0) }
    @Test fun careIsSharedWithTheNursery() { val r = pair(); tap("Care"); accessible("care"); tap("Wet"); run(1500); tap("Bottle"); must("Add: Bottle"); accessible("bottle form"); shot("care-form"); ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("90"); tap("Save"); run(1500); val l = r.host.db.all().joinToString(); assertTrue(l, l.contains("\"diaper\"") && l.contains("\"ty\":\"wet\"") && l.contains("\"ml\":90")); must("90 ml"); shot("care")
        tap("Asleep"); run(3000); must("Woke up"); shot("care-timer"); tap("Woke up"); run(1500); assertFalse(app.watcher()!!.client.care.all().any { CareRules.running(it) }) }
    @Test fun everyCareTabOpens() { pair(); val w = app.watcher()!!; ui.runOnUiThread { w.act { care.put(obj("id" to "", "k" to "milk", "t" to care.now(), "ml" to 120, "st" to "fridge")) }; w.act { care.put(obj("id" to "", "k" to "hand", "t" to care.now(), "n" to "Nap at 2")) }; w.act { care.put(obj("id" to "", "k" to "growth", "t" to care.now(), "wg" to 4200)) } }; run(3000); tap("Care")
        for (t in listOf("Insights", "Feeding", "Sleep", "Diapers", "Pumping", "Milk", "Growth", "Activities", "Routines", "Handoff", "History", "Reports")) { ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(t)); ui.onAllNodes(hasText(t) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).onFirst().performClick(); run(300); accessible(t); shot("care-" + t.lowercase()) } }
    @Test fun changesMadeOfflineWaitAndThenArrive() { val r = pair(); air.down = true; run(12000); tap("Care"); tap("Wet"); run(1000); must("waiting for the nursery"); assertFalse(r.host.db.all().joinToString().contains("diaper")); air.down = false; run(40000); assertTrue(r.host.db.all().joinToString().contains("diaper")); assertFalse(shows("waiting for the nursery")) }
    @Test fun soothingFromThePhonePlaysInTheNursery() { val r = pair(); tap("Soothe"); accessible("soothe"); shot("soothe"); tap("Soft rain"); run(1500); assertEquals("rain", r.n.state.playing?.k); must("Soft rain"); tap("Stop"); run(1500); assertEquals(null, r.n.state.playing) }
    @Test fun choicesSurviveARestartAndNonsenseIsIgnored() { ui.runOnUiThread { app.prefs.set("theme", "night"); app.prefs.set("oz", true); app.files.flush() }; val p = Prefs(Files(app.ctx, Vault(javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES")))); assertEquals("night", p.theme); assertTrue(p.oz); app.files.save("prefs", """{"theme":"<b>","text":7,"favs":["rain","evil"],"shift":999,"dim":-5,"order":["x"],"role":"root"}"""); val q = Prefs(app.files); assertEquals("system", q.theme); assertEquals("m", q.text); assertEquals(listOf("rain"), q.favourites); assertEquals(0, q.shift); assertEquals(15, q.standDim); assertEquals(Prefs.CARDS.keys.toList(), q.order); assertEquals("", q.role) }
    @Test fun nothingPrivateIsReadableOnDisk() { val r = pair(); ui.runOnUiThread { app.watcher()!!.act { care.put(obj("id" to "", "k" to "note", "t" to care.now(), "n" to "PRIVATE-WORDS")) } }; run(3000); app.files.flush(); val all = app.ctx.noBackupFilesDir.walkTopDown().filter { it.isFile }.toList(); assertTrue(all.isNotEmpty()); for (f in all) { val t = f.readBytes().toString(Charsets.ISO_8859_1); assertFalse(f.name, t.contains("PRIVATE-WORDS") || t.contains(r.n.state.room)) }; assertTrue(app.ctx.filesDir.walkTopDown().none { it.isFile && it.name.contains("lullo") }) }
    @Test fun theDiagnosticSummaryHasNoSecrets() { val r = pair(); val t = app.diagnostics(); assertTrue(t.contains("role owner")); for (x in listOf(r.n.state.room, app.watcher()!!.client.me, app.prefs.camera(1))) assertFalse(t.contains(x)) }
    @Test fun theWidgetNeverLooksLive() { val w = Words(Days { 0 }); val now = 1_766_520_000_000; val j = obj("on" to true, "word" to "Quiet", "at" to now, "name" to "Nursery", "feed" to now - 3600000); assertTrue(LulloWidget.lines(j, w, now + 1000).second.contains("Not live")); assertEquals("Open Lullo to check", LulloWidget.lines(j, w, now + 300000).first); assertEquals("Not watching", LulloWidget.lines(JsonObject(j + ("on" to kotlinx.serialization.json.JsonPrimitive(false))), w, now).first) }
    @Test fun qrCodesReadBack() { val link = "https://jaimeew7675-boop.github.io/lullo/#r=ABCDEFGH2345&i=ABCDEFGHJKMNPQRSTVWXYZ2345&f=abcdefghijklmnop"; val b = roundTrip(link); assertEquals(link, b) }
    private fun roundTrip(t: String): String? { val m = Qr.image(t); val s = 6; val w = m.width * s; val y = ByteArray(w * w) { i -> if (m.getPixel(i % w / s, i / w / s) == android.graphics.Color.BLACK) 0 else -1 }; return Qr.read(y, w, w) }
}

class ScreensTest : AppCase() {
    @Test fun twoNurseriesKeepTheirOwnAlarms() { pair(); val b = Room(air, "second"); run(500); ui.runOnUiThread { app.invite = b.invite("parent") }; ui.waitForIdle(); tap("Add as another camera"); run(1500); b.n.accept(b.n.state.asking.single().rid); run(4000); assertEquals(2, app.watchers.size); assertNotEquals(app.watchers[0].client.me, app.watchers[1].client.me); ui.runOnUiThread { app.look(1); app.grid = true }; run(500); must("All cameras"); accessible("all cameras"); b.loud = .3; run(8000); assertEquals(2 to Alarm.CRY, app.alerts.last); assertEquals("quiet", app.watchers[0].state.quiet); shot("cameras"); b.on = false }
    @Test fun nightstandNeverDimsAWarning() { val r = pair(); tap("Nightstand"); run(500); shot("nightstand"); r.loud = .3; run(8000); must("Crying in the nursery"); shot("nightstand-crying") }
    @Test fun thisDeviceCanBeTheNursery() { tap("Make this the nursery"); must("Step 1 of 4"); accessible("nursery 1"); ui.runOnUiThread { assertTrue(app.startNursery()) }; run(1500); must("Step 2 of 4"); accessible("nursery 2"); shot("nursery-check"); tap("Next"); must("1 m (3 ft)"); tap("Next"); must("Step 4 of 4"); tap("Make an invite"); run(300); must("Works once"); accessible("nursery 4"); shot("nursery-invite")
        val i = app.nursery!!.state.invite!!; val h = FakeHost(air, "phone"); val c = Client(h, MemoryKey(), JvmCrypto, object : Listener { override fun changed() {}; override fun alarm(kind: Alarm) {} }); h.core = c; c.join(Invite.parse(i.link)!!); repeat(3) { run(1000); c.second() }; must("Asking to join"); ui.onNodeWithContentDescription(shortened(c.me).toList().joinToString(" ")).assertExists(); assertFalse(parts.room.video); shot("nursery-asking"); tap("Accept"); repeat(4) { run(1000); c.second() }; assertEquals(Link.CONNECTED, c.state.link); assertTrue(parts.room.video)
        tap("Finish"); must("1 watching"); accessible("nursery dashboard"); shot("nursery-dashboard"); tap("Start night screen"); run(500); assertFalse(shows("1 watching")); shot("night-screen"); c.stop(); run(500) }
    private fun shortened(id: String) = id.take(4) + "-" + id.substring(4, 8)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun smallPhoneWithLargeText() { ui.runOnUiThread { app.prefs.set("text", "xl"); app.prefs.set("theme", "light") }; pair(); for (t in listOf("Home", "Monitor", "Soothe", "Care", "Settings")) { ui.onAllNodes(hasText(t) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).onFirst().performClick(); run(300); accessible("small $t"); shot("small-" + t.lowercase()) } }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tablet() { pair(); accessible("tablet"); shot("tablet-home"); tap("Care"); run(300); accessible("tablet care"); shot("tablet-care") }
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun phoneOnItsSide() { sideways() }
    @Test @Config(qualifiers = "w740dp-h360dp-land-xhdpi") fun smallPhoneOnItsSide() { sideways() }
    private fun sideways() { val r = pair(); for (t in listOf("Home", "Care", "Settings")) { ui.onAllNodes(hasText(t) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).onFirst().performClick(); run(300); ui.onNodeWithTag("picture").assertIsDisplayed().assertHeightIsAtLeast(150.dp); ui.onNodeWithContentDescription("Talk").assertIsDisplayed(); accessible("sideways $t"); shot("sideways-" + t.lowercase()) }; r.loud = .3; run(8000); ui.onNodeWithText("Crying in the nursery").assertExists() }
    /** With the largest text a phone allows, the picture keeps its size and an alarm stays in view. */
    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 2f) fun largestText() { val r = pair(); ui.onNodeWithTag("picture").assertIsDisplayed().assertHeightIsAtLeast(180.dp); shot("largest-home"); r.loud = .3; run(8000); ui.onNodeWithText("Crying in the nursery").assertIsDisplayed(); ui.onNodeWithTag("picture").assertIsDisplayed().assertHeightIsAtLeast(180.dp); accessible("largest crying"); shot("largest-crying"); for (t in listOf("Care", "Settings")) { ui.onAllNodes(hasText(t) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).onFirst().performClick(); run(300); accessible("largest $t"); shot("largest-" + t.lowercase()) } }
    @Test fun nightScreenStaysDarkInTheLightTheme() { ui.runOnUiThread { app.prefs.set("theme", "light"); assertTrue(app.startNursery()) }; run(1500); tap("Skip the guide"); tap("Start night screen"); run(500); ui.onNodeWithContentDescription("Night screen", substring = true).performTouchInput { click() }; run(500); must("Close night screen"); shot("night-light-theme"); val b = ui.onRoot().captureToImage().asAndroidBitmap(); var sum = 0.0; var n = 0; for (y in 0 until b.height step 7) for (x in 0 until b.width step 7) { val p = b.getPixel(x, y); sum += .2126 * (p shr 16 and 255) + .7152 * (p shr 8 and 255) + .0722 * (p and 255); n++ }; assertTrue("average brightness ${sum / n} of 255", sum / n < 20) }
}
