package com.drdisagree.glasslayer.xposed.systemui

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.drdisagree.glasslayer.xposed.glass.ClockBlur

internal object ClockWallpaper {

    /** One UI Home sits on the home wallpaper; its glass refracts that instead of the lock one. */
    @Volatile
    var preferHome = false

    private const val SAMPLE_SIZE = 640
    private const val SHARP_SAMPLE_SIZE = 720

    fun load(manager: WallpaperManager, request: ClockWallpaperRequest): Bitmap? {
        val which = if (!preferHome && manager.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
        com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiLog.once("clock.wallpaper") {
            "which=$which live=${manager.getWallpaperInfo(which) != null} file=${runCatching { manager.getWallpaperFile(which) != null }.getOrNull()} tracked=${LockWallpaperTracker.source != null}"
        }
        // One UI reports its lock screen service as a live wallpaper even for a still image; trust the file when there is one.
        if (manager.getWallpaperInfo(which) != null && runCatching { manager.getWallpaperFile(which) }.getOrNull() == null) return null
        val tracked = LockWallpaperTracker.source
        val placement = LockWallpaperTracker.placement
        if (tracked != null && placement != null) return ClockBlur.apply(tracked, request.blurPx, placement.width())
        val target = if (request.blurPx <= 0f) SHARP_SAMPLE_SIZE else SAMPLE_SIZE
        val image = manager.getWallpaperFile(which)?.use { file ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= target) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)
        }
            // One UI keeps the lock wallpaper outside the file WallpaperManager hands out; ask for its drawable instead.
            ?: (runCatching { manager.getDrawable(which) }.getOrNull() as? android.graphics.drawable.BitmapDrawable)?.bitmap
            ?: return null
        val coverWidth = maxOf(request.width.toFloat(), request.height.toFloat() * image.width / image.height)
        return ClockBlur.apply(image, request.blurPx, coverWidth)
    }
}
