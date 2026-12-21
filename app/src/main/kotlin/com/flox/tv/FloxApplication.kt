package com.flox.tv

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.flox.tv.core.auth.AccountDatabase
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.CredentialCrypto
import com.flox.tv.core.auth.DeviceIdStore
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import com.flox.tv.core.data.AppUpdateManager
import com.flox.tv.core.data.BackupRestoreManager
import com.flox.tv.core.data.ContentCacheDatabase
import com.flox.tv.core.data.DanmakuRepository
import com.flox.tv.core.data.EmbyAuthInterceptor
import com.flox.tv.core.data.EmbyNetworkFactory
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.ExternalMetadataRepository
import com.flox.tv.core.data.MetadataCacheDatabase
import com.flox.tv.core.data.PlaybackStateDatabase
import com.flox.tv.core.data.SettingsRepository
import com.flox.tv.core.player.DeviceCapabilityDetector
import com.flox.tv.core.player.PlaybackSessionManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class FloxApplication : Application(), ImageLoaderFactory {

    lateinit var crashHandler: FloxCrashHandler
        private set
    lateinit var accountDatabase: AccountDatabase
        private set
    lateinit var contentCacheDatabase: ContentCacheDatabase
        private set
    lateinit var playbackStateDatabase: PlaybackStateDatabase
        private set
    lateinit var metadataCacheDatabase: MetadataCacheDatabase
        private set
    lateinit var authRepository: AuthRepository
        private set
    lateinit var embyRepository: EmbyRepository
        private set
    lateinit var externalMetadataRepository: ExternalMetadataRepository
        private set
    lateinit var danmakuRepository: DanmakuRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var backupRestoreManager: BackupRestoreManager
        private set
    lateinit var appUpdateManager: AppUpdateManager
        private set
    lateinit var tvHomeChannelPublisher: TvHomeChannelPublisher
        private set
    lateinit var playbackSessionManager: PlaybackSessionManager
        private set

    private var coilLoader: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        crashHandler = FloxCrashHandler(this).also { it.install() }

        accountDatabase = AccountDatabase.create(this)
        contentCacheDatabase = ContentCacheDatabase.create(this)
        playbackStateDatabase = PlaybackStateDatabase.create(this)
        metadataCacheDatabase = MetadataCacheDatabase.create(this)

        val deviceIdStore = DeviceIdStore(this)
        val crypto = CredentialCrypto()
        authRepository = AuthRepository(
            accountDao = accountDatabase.accountDao(),
            deviceIdStore = deviceIdStore,
            crypto = crypto,
            appVersion = BuildConfig.VERSION_NAME
        )
        val okHttp = EmbyNetworkFactory.createOkHttpClient(authRepository)
        val api = EmbyNetworkFactory.createApi(okHttp)
        embyRepository = EmbyRepository(
            api = api,
            authRepository = authRepository,
            cacheDao = contentCacheDatabase.contentCacheDao(),
            playbackStateDao = playbackStateDatabase.playbackStateDao(),
            okHttpClient = okHttp
        )
        externalMetadataRepository = ExternalMetadataRepository(
            cacheDao = metadataCacheDatabase.metadataCacheDao()
        )
        danmakuRepository = DanmakuRepository()
        settingsRepository = SettingsRepository(this)
        backupRestoreManager = BackupRestoreManager(
            context = this,
            authRepository = authRepository,
            settingsRepository = settingsRepository,
            embyRepository = embyRepository,
            playbackStateDao = playbackStateDatabase.playbackStateDao()
        )
        appUpdateManager = AppUpdateManager(this)
        tvHomeChannelPublisher = TvHomeChannelPublisher(this, embyRepository)
        playbackSessionManager = PlaybackSessionManager(
            context = this,
            embyRepository = embyRepository,
            authRepository = authRepository,
            capabilityDetector = DeviceCapabilityDetector(this),
            danmakuRepository = danmakuRepository
        )
    }

    override fun newImageLoader(): ImageLoader {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 20
        }
        val imageClient = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(okhttp3.ConnectionPool(20, 5, TimeUnit.MINUTES))
            .addInterceptor(EmbyAuthInterceptor(authRepository))
            .addInterceptor(ScopedCleartextInterceptor())
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        val loader = ImageLoader.Builder(this)
            .okHttpClient(imageClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.30)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("flox_image_cache"))
                    .maxSizeBytes(320L * 1024L * 1024L)
                    .build()
            }
            .crossfade(100)
            .respectCacheHeaders(false)
            .build()
        coilLoader = loader
        return loader
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            coilLoader?.memoryCache?.clear()
        }
    }
}
