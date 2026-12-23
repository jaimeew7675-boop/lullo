package app.lullo.core

import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

/** The web app's own answers (native/vectors/protocol.json, made by tools/native-vectors.py) must be this core's answers too. */
class VectorsTest {
    private val v: JsonObject by lazy { Json.parseToJsonElement(File("../vectors/protocol.json").readText()).jsonObject }
    private fun rows(k: String) = v.getValue(k).jsonArray.map { it.jsonArray }
    private fun JsonArray.str(i: Int) = this[i].jsonPrimitive.content
    private fun JsonArray.long(i: Int) = this[i].jsonPrimitive.double.toLong()

    /** Equal as values: 40 and 40.0 are the same number in JavaScript. */
    private fun eq(a: JsonElement?, b: JsonElement?): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { eq(a[it], b[it]) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { eq(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive -> a.isString == b.isString && (a.content == b.content || (!a.isString && a.doubleOrNull != null && a.doubleOrNull == b.doubleOrNull))
        else -> a == b
    }
    private fun check(name: String, bad: List<String>, n: Int) { println("$name: ${n - bad.size}/$n match the web app"); assertTrue(bad.isEmpty(), "$name: ${bad.size} of $n differ, e.g.\n" + bad.take(12).joinToString("\n")) }

    @Test fun pairingMaths() {
        val a = v.getValue("auth").jsonObject
        assertEquals(a.s("id"), Auth.deviceId(a.s("pub")))
        assertEquals(a.s("mac"), Auth.mac("SECRET26", "INV|" + a.s("transcript")))
        for (x in a.a("sha")) { val r = x.jsonArray; val m = r.str(0); assertEquals(r.str(1), Codec.b64u(Codec.sha256(m.encodeToByteArray()))); assertEquals(r.str(2), Auth.mac(m.ifEmpty { "k" }, m)) }
        for (x in a.a("fp")) assertEquals(x.jsonArray.str(1), Auth.fingerprint(x.jsonArray.str(0)))
        val p = a.s("transcript").split('|')
        assertEquals(a.s("transcript"), Auth.transcript(p[1], p[2], p[3], p[4], p[5], p[6], p[7]))
        assertTrue(Auth.verify(JvmCrypto, a.s("pub"), a.s("sig"), "N|" + a.s("transcript")), "a signature made by the browser verifies here")
        assertFalse(Auth.verify(JvmCrypto, a.s("pub"), a.s("sig"), "P|" + a.s("transcript")))
    }

    private fun messages(name: String, specs: Map<String, Spec>) {
        val rows = rows(name)
        check(name, rows.mapNotNull { r -> val m = Json.parseToJsonElement(r.str(0)).jsonObject; val mine = V.valid(m, specs[m.s("t")] ?: error("no schema for ${m["t"]}")); if (mine != (r.long(1) == 1L)) "web=${r.long(1)} native=$mine ${r.str(0).take(300)}" else null }, rows.size)
    }
    @Test fun messagesToTheNursery() = messages("toNursery", Wire.TO_NURSERY)
    @Test fun messagesToThePhone() = messages("toPhone", Wire.FROM_NURSERY)

    @Test fun careRecords() { val rows = rows("records"); check("records", rows.mapNotNull { r -> val mine = CareRules.valid(Json.parseToJsonElement(r.str(0)).jsonObject, r.long(1) == 1L); if (mine != (r.long(2) == 1L)) "web=${r.long(2)} native=$mine inbound=${r.long(1)} ${r.str(0).take(300)}" else null }, rows.size) }

    @Test fun timers() { val rows = rows("timers"); check("timers", rows.mapNotNull { r ->
        val mine = CareRules.timer(Json.parseToJsonElement(r.str(0)).jsonObject, r.str(1), r.long(2), r.str(3).ifEmpty { null }); val web = r.str(4).ifEmpty { null }?.let(Json::parseToJsonElement)
        if (!eq(mine, web)) "${r.str(0)} ${r.str(1)} ${r.str(3)}\n   web=$web\n   nat=$mine" else null }, rows.size) }

    @Test fun storedMilk() { val rows = rows("milk"); check("milk", rows.mapNotNull { r ->
        val (o, why) = CareRules.milk(Json.parseToJsonElement(r.str(0)).jsonObject, r.str(1), (r[2] as? JsonPrimitive)?.doubleOrNull, r.str(3).ifEmpty { null }, r.long(4)); val web = r.str(5).ifEmpty { null }?.let(Json::parseToJsonElement)
        if (!eq(o, web) || why != r.str(6)) "${r.str(0)} ${r.str(1)} ml=${r[2]} st=${r.str(3)}\n   web=$web ${r.str(6)}\n   nat=$o $why" else null }, rows.size) }

    @Test fun retention() { val rows = rows("expired"); check("expired", rows.mapNotNull { r -> val mine = CareRules.expired(Json.parseToJsonElement(r.str(0)).jsonObject, r.long(1).toInt(), r.long(2)); if (mine != (r.long(3) == 1L)) "web=${r.long(3)} native=$mine ret=${r.long(1)} ${r.str(0)}" else null }, rows.size) }

    /** Each message needs the same permission on a native nursery as on the web nursery, and each role has the same permissions. */
    @Test fun permissions() {
        assertEquals(rows("need").associate { it.str(0) to it.str(1) }, Nursery.NEED.toSortedMap().toMap())
        assertEquals(rows("can").associate { it.str(0) to it.str(1) }, Wire.CAN.mapValues { it.value.sorted().joinToString(" ") })
        assertEquals(Wire.TO_NURSERY.keys - "auth", Nursery.NEED.keys)
    }

    @Test fun derBothWays() {
        val g = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = JvmCrypto.raw(g.public as java.security.interfaces.ECPublicKey)
        repeat(400) { i -> val m = "m$i".encodeToByteArray(); val s = JvmCrypto.sign(g.private, m)!!; assertEquals(64, s.size); assertTrue(JvmCrypto.verify(pub, s, m)); assertFalse(JvmCrypto.verify(pub, s, "x".encodeToByteArray())) }
        for (bad in listOf(ByteArray(0), byteArrayOf(0x30), byteArrayOf(0x30, 6, 2, 1, 1, 2, 9, 1), ByteArray(80) { 0x30 })) assertNull(Codec.derToRaw(bad))
    }
}
