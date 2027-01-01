package space.vvvion.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Seals and opens with one key. The first twelve bytes are the number of the seal. */
internal class Seal(private val key: SecretKey) {
    fun close(words: ByteArray): ByteArray { val iv = ByteArray(12).also(SecureRandom()::nextBytes); val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); return iv + cipher.doFinal(words) }
    fun open(sealed: ByteArray): ByteArray { val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)); return cipher.doFinal(sealed, 12, sealed.size - 12) }
}

/**
 * The latest chats on this phone: they open at once and can be read without a network. The answers of the server are kept as they came, sealed
 * with a key of this phone, and leave together with the account. Without the key store of Android nothing is kept at all.
 */
internal object ChatShelf {
    private const val MOST = 500
    private const val BIG = 700_000
    private const val ALIAS = "vv_chat_shelf"
    private val written = HashMap<String, Int>()
    /** Grows when everything is taken away: what was being written for the person before is not put down after it. */
    @Volatile private var turn = 0
    private var seal: Seal? = null
    private var tried = false
    /** For the previews and the checks: they have their own answers. */
    @JvmField var off = false

    private fun home(context: Context) = File(context.applicationContext.noBackupFilesDir, "chats").apply { mkdirs() }
    internal fun nameOf(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
    /** The chats are sealed by a key of their own, and that one by the key store: it is slow with long texts on some phones. */
    @Synchronized private fun seal(context: Context): Seal? {
        if (tried) return seal
        tried = true
        seal = try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val guard = Guard(store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()) }.generateKey())
            val prefs = context.applicationContext.getSharedPreferences("chat_shelf", Context.MODE_PRIVATE)
            val kept = prefs.getString("key", null)?.let { try { guard.open(Base64.decode(it, Base64.NO_WRAP)) } catch (_: java.security.GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null } }
            val raw = kept ?: ByteArray(32).also(SecureRandom()::nextBytes).also { home(context).listFiles()?.forEach(File::delete); prefs.edit().putString("key", Base64.encodeToString(guard.close(it), Base64.NO_WRAP)).apply() }
            Seal(SecretKeySpec(raw, "AES"))
        } catch (_: Exception) { null } // a broken key store is not a reason to fall
        return seal
    }
    /** The key store makes the number of the seal itself and takes no other. */
    private class Guard(private val key: SecretKey) {
        fun close(words: ByteArray): ByteArray { val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key); return cipher.iv + cipher.doFinal(words) }
        fun open(sealed: ByteArray): ByteArray { val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)); return cipher.doFinal(sealed, 12, sealed.size - 12) }
    }

    suspend fun read(context: Context, key: String): String? = if (off) null else withContext(Dispatchers.IO) {
        val file = File(home(context), nameOf(key))
        if (!file.isFile) return@withContext null
        try { seal(context)?.open(file.readBytes())?.toString(Charsets.UTF_8)?.also { file.setLastModified(System.currentTimeMillis()) } } catch (_: Exception) { file.delete(); null }
    }
    suspend fun keep(context: Context, key: String, text: String) {
        if (off || text.length > BIG) return
        val now = turn
        withContext(Dispatchers.IO) {
            val mark = text.hashCode()
            if (synchronized(written) { written[key] == mark }) return@withContext
            val sealed = try { seal(context)?.close(text.toByteArray()) } catch (_: Exception) { null } ?: return@withContext
            synchronized(written) {
                if (now != turn) return@withContext
                val home = home(context); val part = File(home, nameOf(key) + ".part")
                try { part.writeBytes(sealed); if (part.renameTo(File(home, nameOf(key)))) written[key] = mark } catch (_: java.io.IOException) { part.delete() }
                home.listFiles()?.takeIf { it.size > MOST }?.sortedByDescending { it.lastModified() }?.drop(MOST)?.forEach(File::delete)
            }
        }
    }
    fun drop(context: Context, key: String) { synchronized(written) { written.remove(key) }; File(home(context), nameOf(key)).delete() }
    fun wipe(context: Context) { synchronized(written) { turn++; written.clear(); home(context).listFiles()?.forEach(File::delete) } }
}
