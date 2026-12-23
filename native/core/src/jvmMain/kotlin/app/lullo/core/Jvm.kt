package app.lullo.core

import java.math.BigInteger
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.*

/** Public-key checks with the platform's own provider; used by Android and the tests. */
object JvmCrypto : Verifier {
    private val params: ECParameterSpec by lazy { (AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }).getParameterSpec(ECParameterSpec::class.java) }
    fun publicKey(raw: ByteArray): PublicKey {
        require(raw.size == 65 && raw[0].toInt() == 4)
        val p = ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(p, params))
    }
    /** The 65-byte uncompressed point of an EC public key. */
    fun raw(k: ECPublicKey): ByteArray = byteArrayOf(4) + fixed(k.w.affineX) + fixed(k.w.affineY)
    private fun fixed(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        return if (b.size > 32) b.copyOfRange(b.size - 32, b.size) else ByteArray(32 - b.size) + b
    }
    override fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean {
        val der = Codec.rawToDer(signature) ?: return false
        return Signature.getInstance("SHA256withECDSA").run { initVerify(publicKey(publicKey)); update(message); verify(der) }
    }
    fun sign(k: PrivateKey, m: ByteArray): ByteArray? = Codec.derToRaw(Signature.getInstance("SHA256withECDSA").run { initSign(k); update(m); sign() })
}
