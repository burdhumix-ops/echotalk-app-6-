package co.znxdnd.echotalk

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import co.znxdnd.echotalk.utils.PerformanceManager

/**
 * EchoTalkApplication:
 * Configures global bounded Coil image caching (memory + disk) and RGB_565 decoding
 * so mid-tier and budget Android devices scroll rich avatars, banners, and stickers
 * without OutOfMemoryErrors or frame drops.
 */
class EchoTalkApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        co.znxdnd.echotalk.utils.ResilienceGuardian.installCrashShield(this)
        PerformanceManager.getInstance(this)
    }

    override fun newImageLoader(): ImageLoader {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        val memoryFraction = if (isLowRam) 0.12 else 0.18
        val diskCacheBytes = if (isLowRam) 25L * 1024L * 1024L else 50L * 1024L * 1024L

        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(memoryFraction)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("echotalk_image_cache"))
                    .maxSizeBytes(diskCacheBytes)
                    .build()
            }
            .allowRgb565(true)
            .crossfade(true)
            .build()
    }
}
