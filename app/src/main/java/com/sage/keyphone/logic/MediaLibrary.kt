package com.sage.keyphone.logic

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.Locale

/**
 * 媒体库条目：图库的一张图、音乐的一首、视频的一个，都退化成这四样。
 * uri 交给 MediaPlayer / VideoView / BitmapFactory 直接消费，不需要再拼路径。
 */
data class MediaItem(
    val uri: Uri,
    /** 图片是文件名，音乐是歌名，视频是文件名 */
    val name: String,
    /** 图片与视频显示日期，音乐显示艺术家 */
    val detail: String,
    /** 音乐与视频的时长；图片为 0 */
    val durationMs: Long = 0L
)

/**
 * 系统媒体库的读取层。
 *
 * 全部走 MediaStore，不扫文件系统：MediaStore 由系统维护索引，
 * 查询比遍历目录快得多，也不会因为权限模型变化（分区存储）而失效。
 *
 * 这里不再截断条数。早先担心老人翻不到底、列表吃内存，只取前 200 条，
 * 结果是「第 201 张照片 / 第 201 首歌」在应用里根本不存在——数据不全比列表长更糟。
 * 列表用 LazyColumn 只渲染屏幕内的几行，一条记录只有 Uri 加几个字符串（约 100 字节），
 * 一万条也才 1MB，整库读入对现在的机器没有压力。
 */
object MediaLibrary {

    /** 三种媒体，权限与查询各走一条 */
    enum class Kind { IMAGE, VIDEO, AUDIO }

    /**
     * 这一类媒体现在能不能读。
     * Android 13 起按类型分开授权；Android 14 起用户还可能只给「部分照片/视频」，
     * 那时 IMAGES/VIDEO 是拒绝的，只有 VISUAL_USER_SELECTED 是授予的，同样算能读。
     */
    fun isGranted(context: Context, kind: Kind): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val primary = when (kind) {
                Kind.IMAGE -> Manifest.permission.READ_MEDIA_IMAGES
                Kind.VIDEO -> Manifest.permission.READ_MEDIA_VIDEO
                Kind.AUDIO -> Manifest.permission.READ_MEDIA_AUDIO
            }
            if (granted(context, primary)) return true
            // 部分访问只覆盖图片与视频，音频没有这个概念
            return kind != Kind.AUDIO &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
        return granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** 图片：最新在前，界面上先看到刚拍的 */
    fun images(context: Context): List<MediaItem> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        return query(context, collection, projection, MediaStore.Images.Media.DATE_ADDED + " DESC") { cursor ->
            val id = cursor.getLong(0)
            val name = cursor.getString(1).orEmpty().ifBlank { "图片" }
            val added = cursor.getLong(2) * 1000L
            MediaItem(
                uri = ContentUris.withAppendedId(collection, id),
                name = name,
                detail = formatDate(added)
            )
        }
    }

    /** 某个文件夹里的全部图片，最新在前；bucket 为 "所有照片" 时不过滤 */
    fun imagesInFolder(context: Context, bucket: String): List<MediaItem> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        val selection = if (bucket == "所有照片") null else "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?"
        val args = if (bucket == "所有照片") null else arrayOf(bucket)
        return queryWithArgs(
            context, collection, projection, selection, args,
            MediaStore.Images.Media.DATE_ADDED + " DESC"
        ) { cursor ->
            val id = cursor.getLong(0)
            val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val dateIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
            val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
            val added = if (dateIdx >= 0) cursor.getLong(dateIdx) * 1000L else 0L
            MediaItem(
                uri = ContentUris.withAppendedId(collection, id),
                name = name.ifBlank { "图片" },
                detail = formatDate(added)
            )
        }
    }

    /**
     * 图片按文件夹（BUCKET_DISPLAY_NAME）分组，每组带一张封面和张数。
     * 与 [images] 共用一次查询，文件夹名从 CURSOR 的 BUCKET_DISPLAY_NAME 列取；
     * 没有这一列（个别 ROM）时退回 "所有照片" 一组，不让图库变空。
     */
    fun imageFolders(context: Context): List<com.sage.keyphone.logic.GalleryFolder> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        val items = runCatching {
            context.contentResolver.query(
                collection, projection, null, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val dateIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val bucketIdx = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val out = ArrayList<Pair<String, MediaItem>>(cursor.count.coerceAtMost(256))
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val added = if (dateIdx >= 0) cursor.getLong(dateIdx) * 1000L else 0L
                    val bucket = if (bucketIdx >= 0) cursor.getString(bucketIdx).orEmpty() else ""
                    out.add(
                        bucket.ifBlank { "所有照片" } to MediaItem(
                            uri = ContentUris.withAppendedId(collection, id),
                            name = name.ifBlank { "图片" },
                            detail = formatDate(added)
                        )
                    )
                }
                out
            }
        }.getOrNull().orEmpty()

        // 按文件夹聚合，封面取第一张（查询已按时间倒序，第一张就是最新的）
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        items.forEach { (bucket, item) -> grouped.getOrPut(bucket) { ArrayList() }.add(item) }
        return grouped.map { (name, list) ->
            com.sage.keyphone.logic.GalleryFolder(name, list.size, list.first())
        }.sortedByDescending { it.count }
    }

    /** 视频：最新在前，带时长 */
    fun videos(context: Context): List<MediaItem> {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION
        )
        return query(context, collection, projection, MediaStore.Video.Media.DATE_ADDED + " DESC") { cursor ->
            val id = cursor.getLong(0)
            val name = cursor.getString(1).orEmpty().ifBlank { "视频" }
            val added = cursor.getLong(2) * 1000L
            MediaItem(
                uri = ContentUris.withAppendedId(collection, id),
                name = name,
                detail = formatDate(added),
                durationMs = cursor.getLong(3)
            )
        }
    }

    /** 音乐：按歌名排序，老人找歌是照名字找而不是照时间找 */
    fun audio(context: Context): List<MediaItem> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        return query(context, collection, projection, MediaStore.Audio.Media.TITLE + " ASC") { cursor ->
            val id = cursor.getLong(0)
            // 标题为空时退回文件名，列表不能出现空白行
            val title = cursor.getString(1).orEmpty().ifBlank {
                cursor.getString(2).orEmpty().ifBlank { "未知曲目" }
            }
            val artist = cursor.getString(2).orEmpty().ifBlank { "未知艺术家" }
            MediaItem(
                uri = ContentUris.withAppendedId(collection, id),
                name = title,
                detail = artist,
                durationMs = cursor.getLong(3)
            )
        }
    }

    /**
     * 解码一张图给「看图」界面用。
     *
     * 先只读图片尺寸（inJustDecodeBounds）再按目标边长算采样率：
     * 手机相册里一张 4000×3000 的原图直接解码要 48MB，按键机的小屏幕根本用不上，
     * 采样后通常只有几百 KB，翻图不会卡也不会 OOM。
     */
    fun loadBitmap(context: Context, uri: Uri, maxPx: Int): Bitmap? {
        // inJustDecodeBounds 时 decodeStream 必定返回 null，尺寸只写在 options 里
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }.getOrNull()
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 统一查询：任何异常都收敛成空列表。
     * 权限刚被撤销、媒体库正在重建索引、某些 ROM 的 provider 抛 SecurityException，
     * 这些都不该让界面崩掉——宁可显示「没有找到」也不能闪退。
     */
    private fun query(
        context: Context,
        collection: Uri,
        projection: Array<String>,
        sortOrder: String,
        map: (android.database.Cursor) -> MediaItem
    ): List<MediaItem> = runCatching {
        context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
            // 预分配按实际条数，但不一次要太多：cursor.count 可能上万，
            // ArrayList 直接按它开数组会先占一大片内存
            val out = ArrayList<MediaItem>(cursor.count.coerceAtMost(256))
            while (cursor.moveToNext()) {
                out.add(map(cursor))
            }
            out
        }
    }.getOrNull() ?: emptyList()

    /** 带 selection 参数的查询，异常同样收敛成空列表 */
    private fun queryWithArgs(
        context: Context,
        collection: Uri,
        projection: Array<String>,
        selection: String?,
        args: Array<String>?,
        sortOrder: String,
        map: (android.database.Cursor) -> MediaItem
    ): List<MediaItem> = runCatching {
        context.contentResolver.query(
            collection, projection, selection, args, sortOrder
        )?.use { cursor ->
            val out = ArrayList<MediaItem>(cursor.count.coerceAtMost(256))
            while (cursor.moveToNext()) out.add(map(cursor))
            out
        }
    }.getOrNull() ?: emptyList()

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** 列表里只显示到日，不显示时分：老人关心「哪天拍的」，不关心几点 */
    private fun formatDate(timeMs: Long): String {
        if (timeMs <= 0L) return ""
        val calendar = Calendar.getInstance().apply { timeInMillis = timeMs }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }
}
