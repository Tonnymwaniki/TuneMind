package com.tunemind.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tunemind.app.data.auth.TuneMindAccountStorage
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class UserProfileCustomData(
    val avatarFilePath: String = "",
    val bio: String = "",
    val favoriteGenres: List<String> = emptyList(),
    val displayName: String = "",
    val archetype: String = ""
)

object ProfileCustomizationStore {
    private const val LEGACY_PREFS = "tunemind_profile_custom"
    private const val SECURE_PREFS = "tunemind_private_profile"
    private const val PROFILE = "profile"
    private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
    private val stores = ConcurrentHashMap<String, SharedPreferences>()

    private fun prefs(context: Context, partition: String): SharedPreferences =
        stores.computeIfAbsent(partition) {
            val app = context.applicationContext
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                app, "${SECURE_PREFS}__${partition}", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

    @Synchronized
    fun load(
        context: Context,
        partition: String = TuneMindAccountStorage.resolveActivePartitionKey(context)
    ): UserProfileCustomData {
        val legacy = context.getSharedPreferences("${LEGACY_PREFS}__${partition}", Context.MODE_PRIVATE)
        val profile = runCatching {
            val secure = prefs(context, partition)
            val stored = secure.getString(PROFILE, null)
            if (stored != null) {
                val row = JSONObject(stored)
                val genres = row.optJSONArray("genres") ?: JSONArray()
                return@runCatching UserProfileCustomData(
                    row.optString("avatar"), row.optString("bio"),
                    (0 until genres.length()).map { genres.optString(it) }.filter { it.isNotBlank() },
                    row.optString("name"), row.optString("archetype")
                )
            }
            val old = UserProfileCustomData(
                legacy.getString("avatar_file_path", "").orEmpty(),
                legacy.getString("profile_bio", "").orEmpty(),
                legacy.getString("favorite_genres", "").orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() }
            )
            if (legacy.all.isNotEmpty() && write(secure, old)) legacy.edit().clear().commit()
            old
        }.getOrDefault(UserProfileCustomData())
        return profile.copy(avatarFilePath = ownedAvatar(context, profile.avatarFilePath)?.takeIf { it.isFile }?.absolutePath.orEmpty())
    }

    @Synchronized
    fun save(
        context: Context,
        data: UserProfileCustomData,
        expectedPartition: String = TuneMindAccountStorage.resolveActivePartitionKey(context)
    ): Boolean {
        if (TuneMindAccountStorage.resolveActivePartitionKey(context) != expectedPartition) return false
        return runCatching { write(prefs(context, expectedPartition), data) }.getOrDefault(false)
    }

    private fun write(prefs: SharedPreferences, data: UserProfileCustomData): Boolean {
        val row = JSONObject()
            .put("avatar", data.avatarFilePath)
            .put("bio", data.bio.trim().take(280))
            .put("genres", JSONArray(data.favoriteGenres.map { it.trim().take(40) }
                .filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(12)))
            .put("name", data.displayName.trim().take(48))
            .put("archetype", data.archetype.trim().take(48))
        return prefs.edit().putString(PROFILE, row.toString()).commit()
    }

    fun saveAvatarFromUri(context: Context, uri: Uri, partition: String): String? {
        if (uri.scheme != "content") return null
        return runCatching {
            val data = context.contentResolver.openInputStream(uri)?.use { input ->
                ByteArrayOutputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var count = input.read(buffer)
                    while (count > 0) {
                        if (output.size() + count > MAX_IMAGE_BYTES) return null
                        output.write(buffer, 0, count)
                        count = input.read(buffer)
                    }
                    output.toByteArray()
                }
            } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || longest > 16000) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (longest / inSampleSize > 1024) inSampleSize *= 2
            }
            val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
            val folder = File(context.filesDir, "profile_avatars").apply { mkdirs() }
            val file = File(folder, "avatar_${partition}_${UUID.randomUUID()}.jpg")
            try {
                check(file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) })
                file.absolutePath
            } catch (error: Exception) {
                file.delete()
                throw error
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    fun removeAvatar(context: Context, path: String) {
        ownedAvatar(context, path)?.delete()
    }

    private fun ownedAvatar(context: Context, path: String): File? {
        if (path.isBlank()) return null
        return runCatching {
            File(path).canonicalFile.takeIf { it.parentFile == File(context.filesDir, "profile_avatars").canonicalFile }
        }.getOrNull()
    }

    @Synchronized
    fun wipe(context: Context, partition: String) {
        runCatching {
            val path = prefs(context, partition).getString(PROFILE, null)?.let { JSONObject(it).optString("avatar") }
            path?.let { removeAvatar(context, it) }
        }
        val legacyName = "${LEGACY_PREFS}__${partition}"
        val legacy = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
        legacy.getString("avatar_file_path", null)?.let { removeAvatar(context, it) }
        context.deleteSharedPreferences(legacyName)
        stores.remove(partition)
        context.deleteSharedPreferences("${SECURE_PREFS}__${partition}")
    }
}
