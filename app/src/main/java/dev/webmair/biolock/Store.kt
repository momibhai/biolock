package dev.webmair.biolock

import android.content.Context

/** Tiny local store for the enrolled face signature. Everything stays on the phone. */
object Store {
    private const val PREF = "biolock"
    private const val KEY_FACE = "face_embedding"

    fun saveFace(ctx: Context, embedding: FloatArray) {
        val text = embedding.joinToString(",")
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY_FACE, text).apply()
    }

    fun loadFace(ctx: Context): FloatArray? {
        val text = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_FACE, null) ?: return null
        if (text.isEmpty()) return null
        return try {
            text.split(",").map { it.toFloat() }.toFloatArray()
        } catch (e: Exception) {
            null
        }
    }

    fun isRegistered(ctx: Context): Boolean = loadFace(ctx) != null

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
