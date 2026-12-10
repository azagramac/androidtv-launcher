package dev.azagra.tvlauncher

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import dev.azagra.tvlauncher.data.NetworkStatusRepository
import dev.azagra.tvlauncher.data.SystemClockRepository
import dev.azagra.tvlauncher.data.TvAppRepository
import dev.azagra.tvlauncher.data.TvPreviewRepository
import dev.azagra.tvlauncher.data.TvSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** DI manual (sin Hilt): arranque en frío mínimo en el Cortex-A55. Todo usa ApplicationContext. */
class TvLauncherContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = TvSettingsStore(app)
    val apps = TvAppRepository(app, scope)
    val previews = TvPreviewRepository(app)
    val network = NetworkStatusRepository(app)
    val clock = SystemClockRepository(app)
}

class TvLauncherApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: TvLauncherContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = TvLauncherContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            // Máx. 15 % de la RAM disponible del proceso.
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cache").toOkioPath())
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .allowHardware(true)
            .crossfade(150)
            .build()
}
