package u9521.mioBox.ui.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.zhanghai.android.appiconloader.AppIconLoader
import java.util.concurrent.ConcurrentHashMap

/** LRU cache of hardware-backed app icon bitmaps, decoded on `Dispatchers.IO` with bounded concurrency. */
object AppIconCache {
    private const val TAG = "AppIconCache"
    private val maxMemory = Runtime.getRuntime().maxMemory() / 1024
    private val cacheSize = (maxMemory / 8).toInt()
    private val loadSemaphore = Semaphore(4)
    private val iconLoaders = ConcurrentHashMap<Int, AppIconLoader>()
    private val appInfoCache = ConcurrentHashMap<String, ApplicationInfo>()

    private val lruCache = object : LruCache<String, Bitmap>(cacheSize) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount / 1024
    }

    private fun buildKey(applicationInfo: ApplicationInfo, size: Int): String =
        "${applicationInfo.packageName}:${applicationInfo.uid}:${applicationInfo.sourceDir}:$size"

    fun getCached(applicationInfo: ApplicationInfo, size: Int): Bitmap? {
        val key = buildKey(applicationInfo, size)
        return lruCache.get(key)?.takeIf { !it.isRecycled }
    }

    /** Resolved ApplicationInfo for the package, or null when it is not installed. */
    fun getApplicationInfo(context: Context, packageName: String): ApplicationInfo? =
        appInfoCache.getOrPut(packageName) {
            runCatching { context.packageManager.getApplicationInfo(packageName, 0) }
                .getOrNull() ?: return null
        }

    private fun loadIconBitmap(
        context: Context,
        applicationInfo: ApplicationInfo,
        size: Int,
    ): Bitmap {
        val loader = iconLoaders.getOrPut(size) {
            AppIconLoader(size, false, context.applicationContext)
        }
        return loader.loadIcon(applicationInfo)
    }

    suspend fun loadIcon(context: Context, applicationInfo: ApplicationInfo, size: Int): Bitmap {
        val key = buildKey(applicationInfo, size)

        lruCache.get(key)?.let {
            if (!it.isRecycled) return it
            lruCache.remove(key)
        }

        return loadSemaphore.withPermit {
            lruCache.get(key)?.let {
                if (!it.isRecycled) return@withPermit it
                lruCache.remove(key)
            }

            withContext(Dispatchers.IO) {
                val bitmap = loadIconBitmap(context, applicationInfo, size)

                val gpuBitmap = try {
                    bitmap.copy(Bitmap.Config.HARDWARE, false)?.also { bitmap.recycle() }
                        ?: bitmap.also { it.prepareToDraw() }
                } catch (_: Exception) {
                    bitmap.also { it.prepareToDraw() }
                }

                lruCache.put(key, gpuBitmap)
                gpuBitmap
            }
        }
    }
}
