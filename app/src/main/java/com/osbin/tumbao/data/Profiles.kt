package com.osbin.tumbao.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Profile(
    val id: String,
    val name: String,
    val avatarPath: String? = null,
    val color: Long = 0xFF6E6A50,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val initial get() = name.trim().firstOrNull()?.uppercase() ?: "?"
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("avatar", avatarPath ?: JSONObject.NULL).put("color", color).put("createdAt", createdAt)

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            o.getString("id"), o.optString("name", "Yo"),
            o.optString("avatar").takeIf { !o.isNull("avatar") && it.isNotBlank() },
            o.optLong("color", 0xFF6E6A50), o.optLong("createdAt"),
        )
    }
}

/** Perfiles del teléfono ("¿Quién escucha?"). Cada uno tiene su propia biblioteca, playlists e historial. */
class Profiles(private val context: Context, private val library: Library) {
    private val p = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val avatarDir = File(context.filesDir, "avatars").apply { mkdirs() }

    private val _all = MutableStateFlow(load())
    val all: StateFlow<List<Profile>> = _all.asStateFlow()
    private val _current = MutableStateFlow(_all.value.firstOrNull { it.id == p.getString("current", MAIN_ID) } ?: _all.value.first())
    val current: StateFlow<Profile> = _current.asStateFlow()

    init { library.loadProfile(_current.value.id) }

    private fun load(): List<Profile> {
        val list = runCatching {
            val a = JSONArray(p.getString("list", "[]"))
            (0 until a.length()).map { Profile.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        return list.ifEmpty { listOf(Profile(MAIN_ID, "Yo", color = COLORS.first())) }
    }

    private fun save() {
        p.edit().putString("list", JSONArray().apply { _all.value.forEach { put(it.toJson()) } }.toString())
            .putString("current", _current.value.id).apply()
    }

    fun switchTo(id: String) {
        val prof = _all.value.firstOrNull { it.id == id } ?: return
        _current.value = prof
        library.loadProfile(id)
        save()
    }

    fun create(name: String, avatar: Uri? = null): Profile {
        val id = UUID.randomUUID().toString().take(10)
        var prof = Profile(id, name.ifBlank { "Perfil ${_all.value.size + 1}" }, color = COLORS[_all.value.size % COLORS.size])
        _all.value = _all.value + prof
        avatar?.let { saveAvatar(id, it)?.let { path -> prof = prof.copy(avatarPath = path); replace(prof) } }
        save()
        return prof
    }

    fun rename(id: String, name: String) = _all.value.firstOrNull { it.id == id }?.let { replace(it.copy(name = name.ifBlank { it.name })) }

    fun setAvatar(id: String, uri: Uri?): Boolean {
        val prof = _all.value.firstOrNull { it.id == id } ?: return false
        prof.avatarPath?.let { File(it).delete() }
        val path = uri?.let { saveAvatar(id, it) ?: return false }
        replace(prof.copy(avatarPath = path))
        return true
    }

    fun delete(id: String) {
        if (id == MAIN_ID || _all.value.size <= 1) return
        _all.value.firstOrNull { it.id == id }?.avatarPath?.let { File(it).delete() }
        _all.value = _all.value.filterNot { it.id == id }
        library.wipeProfile(id)
        if (_current.value.id == id) switchTo(MAIN_ID) else save()
    }

    private fun replace(prof: Profile) {
        _all.value = _all.value.map { if (it.id == prof.id) prof else it }
        if (_current.value.id == prof.id) _current.value = prof
        save()
    }

    /** Guarda una foto como cuadrado de 512 px (recorte al centro, respetando la rotación EXIF). */
    private fun saveAvatar(id: String, uri: Uri): String? =
        saveSquareImage(context, uri, File(avatarDir, "${id}_${System.currentTimeMillis()}.jpg"), 512)

    companion object {
        const val MAIN_ID = "principal"
        val COLORS = listOf(0xFF6E6A50, 0xFF4F6B57, 0xFF59647A, 0xFF6F454B, 0xFF5A527A, 0xFF6B5B3F, 0xFF3C7A8C)
    }
}

/** Copia una imagen elegida por el usuario a [dest], recortada en cuadrado y reducida. */
fun saveSquareImage(context: Context, uri: Uri, dest: File, size: Int): String? = runCatching {
    val cr = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
    var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: return null
    val rot = cr.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    if (rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
    val side = minOf(bmp.width, bmp.height)
    var sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
    if (side > size) sq = Bitmap.createScaledBitmap(sq, size, size, true)
    dest.parentFile?.mkdirs()
    dest.outputStream().use { sq.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    dest.absolutePath
}.getOrNull()
