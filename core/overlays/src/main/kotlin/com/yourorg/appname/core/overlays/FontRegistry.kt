package com.yourorg.appname.core.overlays

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Metadata describing a built-in or user-imported offline font. */
data class FontSpec(
    val id: String,
    val displayName: String,
    val isCustom: Boolean,
    val filePath: String? = null,
)

/**
 * Offline-first font registry supporting built-in Android/bundled OFL typefaces
 * and user-imported `.ttf` / `.otf` files stored in app-private `filesDir/fonts/`.
 *
 * Zero network fetches; safe for both GL thread reads and IO thread imports.
 */
class FontRegistry(context: Context) {

    private val appContext = context.applicationContext
    private val fontsDir = File(appContext.filesDir, FONTS_DIR_NAME)
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    fun listFonts(): List<FontSpec> = builtInFonts() + listCustomFonts()

    fun listCustomFonts(): List<FontSpec> {
        if (!fontsDir.exists()) return emptyList()
        val files = fontsDir.listFiles { file ->
            file.isFile && (file.extension.equals("ttf", true) || file.extension.equals("otf", true))
        } ?: return emptyList()

        return files
            .sortedBy { it.nameWithoutExtension.lowercase(Locale.US) }
            .map { file ->
                val id = file.nameWithoutExtension
                FontSpec(
                    id = id,
                    displayName = formatDisplayName(id),
                    isCustom = true,
                    filePath = file.absolutePath,
                )
            }
    }

    fun loadTypeface(fontId: String): Typeface {
        val resolvedId = if (fontId == "default") "sans_regular" else fontId
        typefaceCache[resolvedId]?.let { return it }

        val loaded = loadBundledAssetFont(resolvedId)
            ?: loadBuiltInTypeface(resolvedId)
            ?: loadCustomTypeface(resolvedId)
            ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        typefaceCache[resolvedId] = loaded
        return loaded
    }

    suspend fun importFont(
        uri: Uri,
        displayName: String? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): FontSpec = withContext(ioDispatcher) {
        if (!fontsDir.exists() && !fontsDir.mkdirs()) {
            throw IllegalStateException("Could not create fonts directory")
        }

        val rawName = displayName?.takeIf { it.isNotBlank() }
            ?: resolveDisplayName(uri)
            ?: "custom_font"
        val ext = rawName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(Locale.US)
            .let { candidate ->
                when (candidate) {
                    "ttf", "otf" -> candidate
                    else -> resolveExtensionFromMime(uri) ?: "ttf"
                }
            }
        val baseId = sanitizeFontId(rawName.substringBeforeLast('.'))
        val destFile = File(fontsDir, "$baseId.$ext")
        val tempFile = File(fontsDir, "$baseId.$ext.tmp")

        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Could not open selected font file")
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    src.copyTo(dst)
                    dst.flush()
                    dst.fd.sync()
                }
            }
            if (tempFile.length() <= 0L) {
                throw IllegalArgumentException("Selected font file is empty")
            }

            // Validate by loading with Android Typeface before committing
            val validated = runCatching { Typeface.createFromFile(tempFile) }.getOrNull()
                ?: throw IllegalArgumentException("Invalid or corrupt font file")

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                throw IllegalStateException("Failed to save imported font")
            }

            typefaceCache[baseId] = validated
            FontSpec(
                id = baseId,
                displayName = formatDisplayName(baseId),
                isCustom = true,
                filePath = destFile.absolutePath,
            )
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun deleteCustomFont(fontId: String): Boolean {
        val ttf = File(fontsDir, "$fontId.ttf")
        val otf = File(fontsDir, "$fontId.otf")
        val deletedTtf = ttf.exists() && ttf.delete()
        val deletedOtf = otf.exists() && otf.delete()
        if (deletedTtf || deletedOtf) {
            typefaceCache.remove(fontId)
            return true
        }
        return false
    }

    private fun loadBundledAssetFont(fontId: String): Typeface? {
        val candidates = listOf("fonts/$fontId.ttf", "fonts/$fontId.otf")
        for (path in candidates) {
            val loaded = runCatching { Typeface.createFromAsset(appContext.assets, path) }.getOrNull()
            if (loaded != null) return loaded
        }
        return null
    }

    private fun loadBuiltInTypeface(fontId: String): Typeface? = when (fontId) {
        FONT_ID_SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        FONT_ID_SANS_REGULAR -> Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        FONT_ID_SERIF -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        FONT_ID_MONOSPACE -> Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        FONT_ID_CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        else -> null
    }

    private fun loadCustomTypeface(fontId: String): Typeface? {
        if (!fontsDir.exists()) return null
        val ttf = File(fontsDir, "$fontId.ttf")
        val otf = File(fontsDir, "$fontId.otf")
        val file = when {
            ttf.exists() -> ttf
            otf.exists() -> otf
            else -> return null
        }
        return runCatching { Typeface.createFromFile(file) }.getOrNull()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val name = runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            if (!name.isNullOrBlank()) return name
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun resolveExtensionFromMime(uri: Uri): String? {
        val mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()?.lowercase(Locale.US)
        return when {
            mime == null -> null
            mime.contains("otf") || mime.contains("opentype") -> "otf"
            mime.contains("ttf") || mime.contains("truetype") -> "ttf"
            else -> null
        }
    }

    private fun sanitizeFontId(raw: String): String {
        val cleaned = raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(36)
        val builtInIds = builtInFonts().mapTo(HashSet()) { it.id }
        val base = cleaned.ifBlank { "custom_font" }
        return if (base in builtInIds) "custom_$base" else base
    }

    private fun formatDisplayName(id: String): String =
        id.split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
            }
            .ifBlank { id }

    companion object {
        private const val FONTS_DIR_NAME = "fonts"

        const val FONT_ID_SANS_BOLD = "sans_bold"
        const val FONT_ID_SANS_REGULAR = "sans_regular"
        const val FONT_ID_SERIF = "serif"
        const val FONT_ID_MONOSPACE = "monospace"
        const val FONT_ID_CONDENSED = "condensed"

        fun builtInFonts(): List<FontSpec> = listOf(
            FontSpec(FONT_ID_SANS_BOLD, "Bold Sans", isCustom = false),
            FontSpec(FONT_ID_SANS_REGULAR, "Clean Sans", isCustom = false),
            FontSpec(FONT_ID_SERIF, "Editorial Serif", isCustom = false),
            FontSpec(FONT_ID_MONOSPACE, "Mono", isCustom = false),
            FontSpec(FONT_ID_CONDENSED, "Condensed", isCustom = false),
        )
    }
}
