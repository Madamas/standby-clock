package app.standbyclock.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import app.standbyclock.model.AppPermission
import app.standbyclock.model.Albums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

/** Photos for the Photos page, read from the phone's media library. */
object PhotoSource {

    /** Folder ("bucket") names that contain photos, for the album picker. */
    suspend fun albums(ctx: Context): List<String> = withContext(Dispatchers.IO) {
        if (!Permissions.isGranted(ctx, AppPermission.Photos)) return@withContext emptyList()
        val names = sortedSetOf<String>()
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media.BUCKET_DISPLAY_NAME), null, null, null,
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.let(names::add) }
        names.toList()
    }

    /** Up to 200 recent photos from the album, shuffled. */
    suspend fun photos(ctx: Context, album: String): List<Uri> = withContext(Dispatchers.IO) {
        if (!Permissions.isGranted(ctx, AppPermission.Photos)) return@withContext emptyList()
        val args = Bundle().apply {
            putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_TAKEN))
            putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 200)
            when (album) {
                Albums.FAVOURITES -> putInt(MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_ONLY)
                Albums.ALL -> Unit
                else -> {
                    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?")
                    putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(album))
                }
            }
        }
        ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID), args, null)
            ?.use { c ->
                buildList {
                    while (c.moveToNext()) add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)))
                }
            }.orEmpty().shuffled()
    }

    /** Decodes a photo scaled down to roughly the screen size. */
    suspend fun load(ctx: Context, uri: Uri, target: Size): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
                // Scale so the photo still covers the whole screen (it's cropped to fill).
                val scale = min(info.size.width / target.width.toFloat(), info.size.height / target.height.toFloat())
                if (scale > 1f) decoder.setTargetSize((info.size.width / scale).toInt(), (info.size.height / scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }
}
