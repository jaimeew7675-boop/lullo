package app.lullo.core

/** Encoding and hashing shared by every platform. Pure Kotlin, so iOS and Android run the same, tested code. */
object Codec {
    /** Room and invitation alphabet: no I, L, O, 0 or 1 (same as `ALPH` in index.html). */
    const val ALPH = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun b64u(b: ByteArray): String = buildString((b.size * 4 + 2) / 3) {
        var i = 0
        while (i < b.size) {
            val x = b[i].toInt() and 255
            val y = if (i + 1 < b.size) b[i + 1].toInt() and 255 else 0
            val z = if (i + 2 < b.size) b[i + 2].toInt() and 255 else 0
            append(B64[x shr 2]); append(B64[(x and 3 shl 4) or (y shr 4)])
            if (i + 1 < b.size) append(B64[(y and 15 shl 2) or (z shr 6)])
            if (i + 2 < b.size) append(B64[z and 63])
            i += 3
        }
    }

    /** Returns null for anything that isn't unpadded base64url. */
    fun unb64u(s: String): ByteArray? {
        if (s.length % 4 == 1) return null
        val out = ByteArray(s.length * 6 / 8)
        var acc = 0; var bits = 0; var o = 0
        for (c in s) {
            val v = B64.indexOf(c); if (v < 0) return null
            acc = (acc shl 6) or v; bits += 6
            if (bits >= 8) { bits -= 8; out[o++] = (acc shr bits).toByte(); acc = acc and ((1 shl bits) - 1) }
        }
        return out
    }

    /** A random code from [ALPH]; bytes of 248 and above are skipped so every character is equally likely. */
    fun code(n: Int, random: (Int) -> ByteArray): String = buildString(n) {
        while (length < n) for (b in random(n * 2)) {
            val x = b.toInt() and 255
            if (x < 248 && length < n) append(ALPH[x % 31])
        }
    }

    fun clean(s: String): String = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
    fun pretty(c: String): String = c.chunked(4).joinToString("-")

    /** Compares without stopping at the first difference. */
    fun same(a: String?, b: String?): Boolean {
        if (a == null || b == null || a.length != b.length) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].code xor b[i].code)
        return r == 0
    }

    private val K = hex(
        "428a2f98 71374491 b5c0fbcf e9b5dba5 3956c25b 59f111f1 923f82a4 ab1c5ed5 " +
        "d807aa98 12835b01 243185be 550c7dc3 72be5d74 80deb1fe 9bdc06a7 c19bf174 " +
        "e49b69c1 efbe4786 0fc19dc6 240ca1cc 2de92c6f 4a7484aa 5cb0a9dc 76f988da " +
        "983e5152 a831c66d b00327c8 bf597fc7 c6e00bf3 d5a79147 06ca6351 14292967 " +
        "27b70a85 2e1b2138 4d2c6dfc 53380d13 650a7354 766a0abb 81c2c92e 92722c85 " +
        "a2bfe8a1 a81a664b c24b8b70 c76c51a3 d192e819 d6990624 f40e3585 106aa070 " +
        "19a4c116 1e376c08 2748774c 34b0bcb5 391c0cb3 4ed8aa4a 5b9cca4f 682e6ff3 " +
        "748f82ee 78a5636f 84c87814 8cc70208 90befffa a4506ceb bef9a3f7 c67178f2"
    )
    private fun hex(s: String) = s.split(' ').map { it.toLong(16).toInt() }.toIntArray()

    fun sha256(d: ByteArray): ByteArray {
        val h = hex("6a09e667 bb67ae85 3c6ef372 a54ff53a 510e527f 9b05688c 1f83d9ab 5be0cd19")
        val m = ByteArray((d.size + 9 + 63) / 64 * 64)
        d.copyInto(m); m[d.size] = 0x80.toByte()
        val bl = d.size.toLong() * 8
        for (i in 0 until 8) m[m.size - 1 - i] = (bl ushr (8 * i)).toByte()
        val w = IntArray(64)
        for (o in m.indices step 64) {
            for (i in 0 until 16) w[i] = (m[o + i * 4].toInt() and 255 shl 24) or (m[o + i * 4 + 1].toInt() and 255 shl 16) or
                (m[o + i * 4 + 2].toInt() and 255 shl 8) or (m[o + i * 4 + 3].toInt() and 255)
            for (i in 16 until 64) {
                val a = w[i - 15]; val b = w[i - 2]
                w[i] = w[i - 16] + (a.rotateRight(7) xor a.rotateRight(18) xor (a ushr 3)) + w[i - 7] +
                    (b.rotateRight(17) xor b.rotateRight(19) xor (b ushr 10))
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var dd = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 64) {
                val t1 = hh + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + ((e and f) xor (e.inv() and g)) + K[i] + w[i]
                val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and b) xor (a and c) xor (b and c))
                hh = g; g = f; f = e; e = dd + t1; dd = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += dd; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        return ByteArray(32) { (h[it / 4] ushr (24 - it % 4 * 8)).toByte() }
    }

    fun hmacSha256(key: ByteArray, msg: ByteArray): ByteArray {
        val k = (if (key.size > 64) sha256(key) else key).copyOf(64)
        val i = ByteArray(64) { (k[it].toInt() xor 0x36).toByte() }
        val o = ByteArray(64) { (k[it].toInt() xor 0x5c).toByte() }
        return sha256(o + sha256(i + msg))
    }

    /** ECDSA P-256 signatures travel as r||s (64 bytes, as WebCrypto makes them); keystores often return DER. */
    fun derToRaw(der: ByteArray): ByteArray? {
        fun int(p: Int): Pair<ByteArray, Int>? {
            if (p + 2 > der.size || der[p].toInt() != 2) return null
            val n = der[p + 1].toInt(); if (n < 1 || n > 33 || p + 2 + n > der.size) return null
            var b = der.copyOfRange(p + 2, p + 2 + n)
            if (b.size == 33) { if (b[0].toInt() != 0) return null; b = b.copyOfRange(1, 33) }
            return ByteArray(32 - b.size) + b to p + 2 + n
        }
        if (der.size < 8 || der[0].toInt() != 0x30 || der[1].toInt() != der.size - 2) return null
        val (r, p) = int(2) ?: return null
        val (s, q) = int(p) ?: return null
        return if (q == der.size) r + s else null
    }

    fun rawToDer(raw: ByteArray): ByteArray? {
        if (raw.size != 64) return null
        fun int(b: ByteArray): ByteArray {
            var i = 0
            while (i < 31 && b[i].toInt() == 0) i++
            val t = b.copyOfRange(i, 32)
            val v = if (t[0] < 0) byteArrayOf(0) + t else t
            return byteArrayOf(2, v.size.toByte()) + v
        }
        val body = int(raw.copyOfRange(0, 32)) + int(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}

/** This device's P-256 key. The private half stays in the platform's key store (Secure Enclave, Android Keystore). */
interface DeviceKey {
    /** The uncompressed public point (65 bytes), base64url: 87 characters. */
    val publicKey: String
    /** Signs SHA-256 of [message]; returns r||s (64 bytes), or null if the key store refused. */
    fun sign(message: ByteArray): ByteArray?
}

fun interface Verifier {
    /** [publicKey] is the 65-byte point, [signature] r||s (64 bytes). */
    fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean
}

/** The pairing maths: ids, transcript and proofs, exactly as docs/SECURITY_ARCHITECTURE.md describes. */
object Auth {
    fun deviceId(pub: String): String = Codec.b64u(Codec.sha256(Codec.unb64u(pub) ?: ByteArray(0)).copyOf(12))
    fun transcript(room: String, nN: String, nP: String, nk: String, pk: String, fN: String, fP: String): String =
        listOf("lullo-auth-1", room, nN, nP, nk, pk, fN, fP).joinToString("|")
    fun mac(secret: String, msg: String): String = Codec.b64u(Codec.hmacSha256(secret.encodeToByteArray(), msg.encodeToByteArray()))
    fun sign(key: DeviceKey, msg: String): String? = key.sign(msg.encodeToByteArray())?.takeIf { it.size == 64 }?.let(Codec::b64u)
    fun verify(v: Verifier, pub: String, sig: String, msg: String): Boolean {
        val p = Codec.unb64u(pub) ?: return false
        val s = Codec.unb64u(sig) ?: return false
        return p.size == 65 && s.size == 64 && try { v.verify(p, s, msg.encodeToByteArray()) } catch (_: Exception) { false }
    }
    private val FP = Regex("a=fingerprint:(\\S+) ([0-9A-Fa-f:]+)")
    /** The DTLS certificate fingerprint in an SDP, in the form both sides sign. */
    fun fingerprint(sdp: String?): String = FP.find(sdp ?: "")?.let { it.groupValues[1].lowercase() + " " + it.groupValues[2].uppercase() } ?: ""
    fun peerId(room: String): String = "lullo-" + room.lowercase()
}

/** What an invitation link or QR code carries. */
data class Invite(val room: String, val secret: String, val nursery: String) {
    companion object {
        private val ROOM = Regex("^[A-Z0-9]{12}$")
        private val TOK = Regex("^[A-Z0-9]{26}$")
        /** Reads `…#r=<room>&i=<secret>&f=<nursery id>`; null if anything is missing or malformed. */
        fun parse(link: String): Invite? {
            val h = link.substringAfter('#', ""); if (h.isEmpty() || link.length > 400) return null
            val m = h.split('&').mapNotNull { val i = it.indexOf('='); if (i < 1) null else it.substring(0, i) to it.substring(i + 1) }.toMap()
            val r = Codec.clean(m["r"] ?: ""); val s = Codec.clean(m["i"] ?: ""); val f = m["f"] ?: ""
            return if (ROOM.matches(r) && TOK.matches(s) && Rx.id.matches(f)) Invite(r, s, f) else null
        }
        /** A typed room code and 10-character invitation code. */
        fun typed(room: String, code: String): Invite? {
            val r = Codec.clean(room); val c = Codec.clean(code)
            return if (ROOM.matches(r) && Rx.inv.matches(c)) Invite(r, c, "") else null
        }
    }
}
