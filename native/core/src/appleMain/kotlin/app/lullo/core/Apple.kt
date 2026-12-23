@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package app.lullo.core

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

/** Small helpers that make the core comfortable to use from Swift. */
object Apple {
    fun data(b: ByteArray): NSData = if (b.isEmpty()) NSData() else memScoped { NSData.create(bytes = allocArrayOf(b), length = b.size.toULong()) }
    fun bytes(d: NSData): ByteArray { val n = d.length.toInt(); val o = ByteArray(n); if (n > 0) o.usePinned { memcpy(it.addressOf(0), d.bytes, d.length) }; return o }
    fun floats(p: CPointer<FloatVar>, n: Int): FloatArray { val o = FloatArray(n); if (n > 0) o.usePinned { memcpy(it.addressOf(0), p, (n * 4).toULong()) }; return o }
    /** Renders [n] samples of [s] into memory the caller owns. */
    fun render(s: Synth, into: CPointer<FloatVar>, n: Int) { val b = FloatArray(n); s.render(b, n); b.usePinned { memcpy(into, it.addressOf(0), (n * 4).toULong()) } }

    fun parse(text: String): JsonObject? = try { Wire.json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null }
    /** A JSON object from plain values; missing (null) values are left out. */
    fun make(fields: Map<String, Any?>): JsonObject = obj(*fields.map { it.key to it.value }.toTypedArray())
    /** [r] with some fields changed; the names in [without] are taken out. */
    fun change(r: JsonObject, fields: Map<String, Any?>, without: List<String> = emptyList()): JsonObject = CareRules.with(JsonObject(r.filterKeys { it !in without }), *fields.map { it.key to it.value }.toTypedArray())
    fun objects(l: List<JsonElement>): List<JsonObject> = l.filterIsInstance<JsonObject>()
    fun strings(l: List<JsonElement>): List<String> = l.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { x -> x.isString }?.content }
    /** Who has read a handoff note. */
    fun readers(r: JsonObject): List<String> = r.a("ak").mapNotNull { x -> ((x as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonPrimitive)?.content }
}
