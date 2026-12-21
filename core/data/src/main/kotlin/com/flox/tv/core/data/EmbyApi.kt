package com.flox.tv.core.data

import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.auth.FloxHttpConstants
import com.flox.tv.core.auth.CleartextAllowlist
import com.flox.tv.core.auth.ScopedCleartextInterceptor
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.IOException
import java.util.concurrent.TimeUnit

interface EmbyApi {
    @GET("Users/{userId}/Views")
    suspend fun getViews(@Path("userId") userId: String): QueryResultDto<BaseItemDto>

    @GET("Users/{userId}/Items/Resume")
    suspend fun getResumeItems(
        @Path("userId") userId: String,
        @Query("Limit") limit: Int = 20,
        @Query("Recursive") recursive: Boolean = true,
        @Query("MediaTypes") mediaTypes: String = "Video",
        @Query("ImageTypeLimit") imageTypeLimit: Int = 1,
        @Query("EnableImageTypes") enableImageTypes: String = ENABLE_IMAGE_TYPES,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Users/{userId}/Items/Latest")
    suspend fun getLatestItems(
        @Path("userId") userId: String,
        @Query("ParentId") parentId: String? = null,
        @Query("IncludeItemTypes") includeItemTypes: String? = null,
        @Query("Limit") limit: Int = 20,
        @Query("ImageTypeLimit") imageTypeLimit: Int = 1,
        @Query("EnableImageTypes") enableImageTypes: String = ENABLE_IMAGE_TYPES,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): List<BaseItemDto>

    @GET("Users/{userId}/Items")
    suspend fun getItems(
        @Path("userId") userId: String,
        @Query("ParentId") parentId: String? = null,
        @Query("IncludeItemTypes") includeItemTypes: String? = null,
        @Query("Filters") filters: String? = null,
        @Query("Years") years: String? = null,
        @Query("Genres") genres: String? = null,
        @Query("SearchTerm") searchTerm: String? = null,
        @Query("PersonIds") personIds: String? = null,
        @Query("Recursive") recursive: Boolean = true,
        @Query("SortBy") sortBy: String = "DateCreated,SortName",
        @Query("SortOrder") sortOrder: String = "Descending",
        @Query("StartIndex") startIndex: Int = 0,
        @Query("Limit") limit: Int = 60,
        @Query("ImageTypeLimit") imageTypeLimit: Int = 1,
        @Query("EnableImageTypes") enableImageTypes: String = ENABLE_IMAGE_TYPES,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Items/{itemId}/Similar")
    suspend fun getSimilarItems(
        @Path("itemId") itemId: String,
        @Query("UserId") userId: String,
        @Query("Limit") limit: Int = 20,
        @Query("ImageTypeLimit") imageTypeLimit: Int = 1,
        @Query("EnableImageTypes") enableImageTypes: String = ENABLE_IMAGE_TYPES,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Users/{userId}/Items/{itemId}")
    suspend fun getItemDetail(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @Query("Fields") fields: String = DETAIL_FIELDS
    ): BaseItemDto

    // MITNC-1.0 v0.5.16: NextUp + SpecialFeatures (Flow behaviour parity)
    @GET("Shows/NextUp")
    suspend fun getNextUp(
        @Query("UserId") userId: String,
        @Query("Limit") limit: Int = 20,
        @Query("ImageTypeLimit") imageTypeLimit: Int = 1,
        @Query("EnableImageTypes") enableImageTypes: String = ENABLE_IMAGE_TYPES,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Users/{userId}/Items/{itemId}/SpecialFeatures")
    suspend fun getSpecialFeatures(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): List<BaseItemDto>

    // MITNC-1.0 v0.5.16
    @GET("Videos/{itemId}/AdditionalParts")
    suspend fun getAdditionalParts(
        @Path("itemId") itemId: String,
        @Query("UserId") userId: String
    ): QueryResultDto<BaseItemDto>

    @GET("Persons")
    suspend fun getPersons(
        @Query("UserId") userId: String,
        @Query("SearchTerm") searchTerm: String? = null,
        @Query("Limit") limit: Int = 60,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Users/{userId}/Items/{itemId}/LocalTrailers")
    suspend fun getLocalTrailers(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): List<BaseItemDto>

    @GET("Items/{itemId}/MediaSegments")
    suspend fun getMediaSegments(
        @Path("itemId") itemId: String
    ): MediaSegmentsResponseDto

    @GET("Shows/{seriesId}/Seasons")
    suspend fun getSeasons(
        @Path("seriesId") seriesId: String,
        @Query("UserId") userId: String,
        @Query("Fields") fields: String = DEFAULT_FIELDS
    ): QueryResultDto<BaseItemDto>

    @GET("Shows/{seriesId}/Episodes")
    suspend fun getEpisodes(
        @Path("seriesId") seriesId: String,
        @Query("SeasonId") seasonId: String,
        @Query("UserId") userId: String,
        @Query("StartIndex") startIndex: Int = 0,
        @Query("Limit") limit: Int = 100,
        @Query("Fields") fields: String = DETAIL_FIELDS
    ): QueryResultDto<BaseItemDto>

    @POST("Users/{userId}/FavoriteItems/{itemId}")
    suspend fun markFavorite(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): UserDataDto

    @DELETE("Users/{userId}/FavoriteItems/{itemId}")
    suspend fun unmarkFavorite(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): UserDataDto

    @POST("Users/{userId}/PlayedItems/{itemId}")
    suspend fun markPlayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): UserDataDto

    @DELETE("Users/{userId}/PlayedItems/{itemId}")
    suspend fun unmarkPlayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String
    ): UserDataDto

    @POST("Items/{itemId}/PlaybackInfo")
    suspend fun getPlaybackInfo(
        @Path("itemId") itemId: String,
        @Body body: PlaybackInfoRequestDto
    ): PlaybackInfoResponseDto

    @POST("Sessions/Playing")
    suspend fun reportPlaying(@Body body: PlaybackStartInfoDto)

    @POST("Sessions/Playing/Progress")
    suspend fun reportProgress(@Body body: PlaybackProgressInfoDto)

    @POST("Sessions/Playing/Stopped")
    suspend fun reportStopped(@Body body: PlaybackStopInfoDto)

    @DELETE("Videos/ActiveEncodings")
    suspend fun stopActiveEncodings(
        @Query("deviceId") deviceId: String,
        @Query("playSessionId") playSessionId: String
    )

    companion object {
        const val ENABLE_IMAGE_TYPES = "Primary,Backdrop,Thumb"
        const val DEFAULT_FIELDS = "Overview,Genres,CommunityRating,OfficialRating,ProductionYear,RunTimeTicks,PrimaryImageAspectRatio,UserData,MediaSources"
        const val DETAIL_FIELDS = "Overview,Genres,CommunityRating,OfficialRating,ProductionYear,RunTimeTicks,PrimaryImageAspectRatio,UserData,MediaSources,People,Studios,ProviderIds,Chapters,PremiereDate,ProductionLocations"
    }
}

/**
 * Rewrites placeholder host to the active Emby route base URL, injects Emby auth
 * headers ONLY for the active Emby host, automatically retries 5xx (including 520)
 * up to 2 times with increasing backoff, fails over to another working route on
 * connection errors or any 5xx status code (500..599) without losing login session,
 * and silently re-authenticates once on HTTP 401.
 */
class EmbyAuthInterceptor(
    private val authRepository: AuthRepository,
    private val retryDelaysMs: List<Long> = listOf(600L, 1500L),
    private val sleepFn: (Long) -> Unit = { Thread.sleep(it) }
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val session = authRepository.session.value
        val original = chain.request()
        if (session == null) {
            if (original.url.host.equals(PLACEHOLDER_HOST, ignoreCase = true)) {
                throw IOException("未登录 Emby 账号，已中止请求")
            }
            return chain.proceed(original)
        }

        CleartextAllowlist.allowUrl(session.baseUrl)
        val initialReq = buildRequestForBase(original, session.baseUrl, session.deviceId, session.accessToken)
            ?: if (original.url.host.equals(PLACEHOLDER_HOST, ignoreCase = true)) {
                throw IOException("当前 Emby 服务器地址无效：${session.baseUrl}")
            } else {
                return chain.proceed(original)
            }

        val isIdempotent = original.method.equals("GET", ignoreCase = true) ||
            original.method.equals("HEAD", ignoreCase = true)

        var response = try {
            if (isIdempotent) proceedWith5xxRetry(chain, initialReq) else chain.proceed(initialReq)
        } catch (ioe: IOException) {
            val canFailover = isIdempotent ||
                ioe is java.net.ConnectException ||
                ioe is java.net.UnknownHostException
            if (canFailover) {
                val switched = runBlocking { authRepository.failoverToNextRoute(session.routeId) }
                if (switched != null) {
                    CleartextAllowlist.allowUrl(switched.baseUrl)
                    val retryReq = buildRequestForBase(original, switched.baseUrl, switched.deviceId, switched.accessToken)
                    if (retryReq != null) {
                        return if (isIdempotent) proceedWith5xxRetry(chain, retryReq) else chain.proceed(retryReq)
                    }
                }
            }
            throw ioe
        }

        // H35: Fail over across 5xx ONLY for idempotent GET/HEAD requests (never replay POST/PUT/DELETE)
        if (isIdempotent && response.code in 500..599) {
            val switched = runBlocking { authRepository.failoverToNextRoute(session.routeId) }
            if (switched != null) {
                CleartextAllowlist.allowUrl(switched.baseUrl)
                val retryReq = buildRequestForBase(original, switched.baseUrl, switched.deviceId, switched.accessToken)
                if (retryReq != null) {
                    response.close()
                    response = proceedWith5xxRetry(chain, retryReq)
                }
            }
        }

        if (response.code == 401) {
            val refreshed = runBlocking { authRepository.reauthenticateCurrent() }
            if (refreshed != null) {
                CleartextAllowlist.allowUrl(refreshed.baseUrl)
                val retryReq = buildRequestForBase(original, refreshed.baseUrl, refreshed.deviceId, refreshed.accessToken)
                if (retryReq != null) {
                    response.close()
                    response = chain.proceed(retryReq)
                }
            }
        }
        return response
    }

    private fun proceedWith5xxRetry(chain: Interceptor.Chain, request: Request): Response {
        var attempt = 0
        var resp = chain.proceed(request)
        while (resp.code in 500..599 && attempt < retryDelaysMs.size) {
            val delayMs = retryDelaysMs[attempt]
            attempt++
            resp.close()
            sleepFn(delayMs)
            resp = chain.proceed(request)
        }
        return resp
    }

    private fun buildRequestForBase(
        original: Request,
        baseUrl: String,
        deviceId: String,
        token: String
    ): Request? {
        val targetBase = baseUrl.toHttpUrlOrNull() ?: return null
        val rewrittenUrl: HttpUrl = if (original.url.host == PLACEHOLDER_HOST) {
            val basePathSegments = targetBase.encodedPathSegments.filter { it.isNotEmpty() }
            val reqPathSegments = original.url.encodedPathSegments.filter { it.isNotEmpty() }
            val builder = original.url.newBuilder()
                .scheme(targetBase.scheme)
                .host(targetBase.host)
                .port(targetBase.port)
                .encodedPath("/")
            (basePathSegments + reqPathSegments).forEach { seg ->
                builder.addEncodedPathSegment(seg)
            }
            builder.build()
        } else {
            original.url
        }

        val basePrefix = targetBase.encodedPath.trimEnd('/')
        val isEmbyHost = rewrittenUrl.scheme.equals(targetBase.scheme, ignoreCase = true) &&
            rewrittenUrl.host.equals(targetBase.host, ignoreCase = true) &&
            rewrittenUrl.port == targetBase.port &&
            (basePrefix.isEmpty() || rewrittenUrl.encodedPath.startsWith(basePrefix))

        val reqBuilder = original.newBuilder().url(rewrittenUrl)
            .header("User-Agent", FloxHttpConstants.USER_AGENT)
        if (isEmbyHost) {
            reqBuilder
                .header("X-Emby-Authorization", authRepository.buildAuthorizationHeader(deviceId, token))
                .header("X-Emby-Token", token)
        }
        return reqBuilder.build()
    }

    companion object {
        const val PLACEHOLDER_HOST = "emby.flox.local"
        const val PLACEHOLDER_BASE_URL = "http://$PLACEHOLDER_HOST/"
    }
}

object EmbyNetworkFactory {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun createOkHttpClient(authRepository: AuthRepository): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .addInterceptor(EmbyAuthInterceptor(authRepository))
            .addInterceptor(ScopedCleartextInterceptor())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        // MITNC-1.0 v0.5.16: 自签名证书真实现——仅当当前线路开启 allowSelfSignedCert 时
        // 放宽校验（局域网自签 Emby 常见）；未开启时走系统默认校验。
        val trustAll = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {
                if (authRepository.session.value?.allowSelfSignedCert != true) {
                    // 未开启自签放行：交回系统默认校验
                    val tmf = javax.net.ssl.TrustManagerFactory.getInstance(
                        javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()
                    )
                    tmf.init(null as java.security.KeyStore?)
                    val def = tmf.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
                    def.checkServerTrusted(chain, authType)
                }
            }
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        val sslContext = javax.net.ssl.SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustAll), java.security.SecureRandom())
        builder.sslSocketFactory(sslContext.socketFactory, trustAll)
        builder.hostnameVerifier { hostname, session ->
            if (authRepository.session.value?.allowSelfSignedCert == true) true
            else javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
        }
        return builder.build()
    }

    fun createApi(okHttpClient: OkHttpClient): EmbyApi {
        return Retrofit.Builder()
            .baseUrl(EmbyAuthInterceptor.PLACEHOLDER_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EmbyApi::class.java)
    }
}
