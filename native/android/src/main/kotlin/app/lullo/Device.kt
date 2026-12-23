package app.lullo

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import app.lullo.core.CareDb
import app.lullo.core.Codec
import app.lullo.core.DeviceKey
import app.lullo.core.JvmCrypto
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

/**
 * This device's identity: a P-256 key made inside the phone's secure hardware (Android Keystore). It can sign but never be read
 * or copied, by Lullo or anyone else. It must work while the phone is locked, so a dropped connection can come back at night.
 */
class KeystoreKey(private val alias: String) : DeviceKey {
    init {
        if (!keystore().containsAlias(alias)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKeyPair()
    }
    override val publicKey: String = Codec.b64u(JvmCrypto.raw(keystore().getCertificate(alias).publicKey as ECPublicKey))
    override fun sign(message: ByteArray): ByteArray? = try { JvmCrypto.sign(keystore().getKey(alias, null) as PrivateKey, message) } catch (_: Exception) { null }
}

/** Encrypts what Lullo keeps on this device, with a key that is itself locked by the secure hardware. */
class Vault(private val data: SecretKey) {
    constructor(dir: File) : this(dataKey(File(dir, "vault")))
    fun seal(s: String) = seal(data, s.encodeToByteArray())
    fun open(b: ByteArray): String? = try { open(data, b).decodeToString() } catch (_: Exception) { null }
    companion object {
        private val rnd = SecureRandom()
        private fun wrapping(): SecretKey? = keystore().getKey("lullo-vault", null) as? SecretKey
        private fun newWrapping(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("lullo-vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
        /** Never starts over by itself: a key store that refuses for a moment must not cost the family its care history. */
        private fun dataKey(f: File): SecretKey {
            if (!f.exists()) { val k = ByteArray(32).also(rnd::nextBytes); write(f, seal(wrapping() ?: newWrapping(), k)); return SecretKeySpec(k, "AES") }
            fun read() = SecretKeySpec(open(wrapping() ?: throw java.io.IOException("no key"), AtomicFile(f).readFully()), "AES")
            return try { read() } catch (_: Exception) { Thread.sleep(300); read() }
        }
        private fun seal(k: SecretKey, x: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, k); val c = doFinal(x); iv + c }
        private fun open(k: SecretKey, x: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, x, 0, 12)); doFinal(x, 12, x.size - 12) }
        fun write(f: File, b: ByteArray) { val a = AtomicFile(f); val o = a.startWrite(); try { o.write(b); a.finishWrite(o) } catch (e: Exception) { a.failWrite(o); throw e } }
    }
}

/** Small private values, each an encrypted file outside every backup. Writes happen in order on their own thread. */
class Files(ctx: Context, private val vault: Vault) {
    private val dir = File(ctx.noBackupFilesDir, "lullo").apply { mkdirs() }
    private val disk = Executors.newSingleThreadExecutor(); private val seen = HashMap<String, String?>()
    private fun file(k: String) = File(dir, k.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
    fun load(k: String): String? = seen.getOrPut(k) { file(k).takeIf { it.exists() }?.let { try { vault.open(AtomicFile(it).readFully()) } catch (_: Exception) { null } } }
    fun save(k: String, v: String?) { if (seen.containsKey(k) && seen[k] == v) return; seen[k] = v; disk.execute { try { if (v == null) file(k).delete() else Vault.write(file(k), vault.seal(v)) } catch (_: Exception) {} } }
    /** Everything whose name starts with [prefix] ("" = all). */
    fun wipe(prefix: String) { seen.keys.filter { it.startsWith(prefix) }.forEach { seen[it] = null }; disk.submit { dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() } }.get() }
    fun flush() { disk.submit {}.get() }
}

/** The nursery's care diary: SQLite, one transaction per change, each entry encrypted. */
class CareDatabase(ctx: Context, private val vault: Vault) : SQLiteOpenHelper(ctx, File(ctx.noBackupFilesDir, "care.db").path, null, 1), CareDb {
    override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE care(id TEXT PRIMARY KEY, r BLOB NOT NULL)"); db.execSQL("CREATE TABLE meta(k INTEGER PRIMARY KEY, v BLOB NOT NULL)") }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {}
    override fun meta(): String? = readableDatabase.rawQuery("SELECT v FROM meta WHERE k=1", null).use { if (it.moveToFirst()) vault.open(it.getBlob(0)) else null }
    override fun all(): List<String> = readableDatabase.rawQuery("SELECT r FROM care", null).use { c -> buildList { while (c.moveToNext()) add(vault.open(c.getBlob(0)) ?: "?") } }
    override fun commit(put: Map<String, String>, delete: Collection<String>, meta: String, clear: Boolean): Boolean {
        val db = try { writableDatabase } catch (_: SQLiteException) { return false }
        db.beginTransaction()
        return try {
            if (clear) db.execSQL("DELETE FROM care")
            for (id in delete) db.execSQL("DELETE FROM care WHERE id=?", arrayOf<Any>(id))
            for ((id, r) in put) db.execSQL("INSERT OR REPLACE INTO care VALUES(?,?)", arrayOf<Any>(id, vault.seal(r)))
            db.execSQL("INSERT OR REPLACE INTO meta VALUES(1,?)", arrayOf<Any>(vault.seal(meta)))
            db.setTransactionSuccessful(); true
        } catch (_: SQLiteException) { false } finally { try { db.endTransaction() } catch (_: SQLiteException) { return false } }
    }
}
