package com.flox.tv.core.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class ActiveSession(
    val accountId: String,
    val serverId: String,
    val serverName: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarKey: String,
    val accentHex: String,
    val accessToken: String,
    val routeId: String,
    val routeLabel: String,
    val baseUrl: String,
    val deviceId: String,
    val allowSelfSignedCert: Boolean = false
)

sealed interface AuthResult {
    data class Success(val session: ActiveSession) : AuthResult
    data class Failure(val reason: AuthErrorKind, val message: String) : AuthResult
}

enum class AuthErrorKind {
    UNREACHABLE,
    TIMEOUT,
    SSL_ERROR,
    INVALID_CREDENTIALS,
    SERVER_ERROR
}

@Serializable
data class EmbyPublicSystemInfo(
    @SerialName("Id") val id: String = "",
    @SerialName("ServerName") val serverName: String = "Emby Server",
    @SerialName("Version") val version: String = ""
)

@Serializable
private data class AuthenticateRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String
)

@Serializable
private data class AuthenticateResponse(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("ServerId") val serverId: String = "",
    @SerialName("User") val user: AuthUserDto? = null
)

@Serializable
private data class AuthUserDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = ""
)

class AuthRepository(
    private val accountDao: AccountDao,
    private val deviceIdStore: DeviceIdStore,
    private val crypto: CredentialCrypto,
    private val appVersion: String = "0.2.0",
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {
    private val probeClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", FloxHttpConstants.USER_AGENT).build())
        }
        .addInterceptor(ScopedCleartextInterceptor())
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _session = MutableStateFlow<ActiveSession?>(null)
    val session: StateFlow<ActiveSession?> = _session.asStateFlow()

    private val _routeNotice = MutableStateFlow<String?>(null)
    val routeNotice: StateFlow<String?> = _routeNotice.asStateFlow()

    val accounts: Flow<List<AccountEntity>> = accountDao.observeAccounts()

    fun clearRouteNotice() {
        _routeNotice.value = null
    }

    fun observeRoutes(accountId: String): Flow<List<ServerRouteEntity>> =
        accountDao.observeRoutesForAccount(accountId)

    suspend fun hasAnyAccounts(): Boolean = withContext(Dispatchers.IO) {
        accountDao.getAllAccounts().isNotEmpty()
    }

    fun buildAuthorizationHeader(deviceId: String, token: String? = null): String {
        val base = """MediaBrowser Client="Flox", Device="Android TV", DeviceId="$deviceId", Version="$appVersion""""
        return if (!token.isNullOrBlank()) """$base, Token="$token"""" else base
    }

    suspend fun restoreSession(): ActiveSession? = withContext(Dispatchers.IO) {
        val account = accountDao.getActiveAccount() ?: return@withContext null
        activateAccountEntity(account)
    }

    suspend fun switchAccount(accountId: String): ActiveSession? = withContext(Dispatchers.IO) {
        val account = accountDao.getAccountById(accountId) ?: return@withContext null
        accountDao.clearActiveFlags()
        accountDao.markActive(accountId)
        activateAccountEntity(account.copy(isActive = true))
    }

    private suspend fun activateAccountEntity(account: AccountEntity): ActiveSession? {
        val route = accountDao.getSelectedRoute(account.id)
            ?: accountDao.getRoutesForAccount(account.id).firstOrNull()
            ?: return null
        val token = runCatching { crypto.decrypt(account.encryptedToken) }.getOrDefault("")
        if (token.isBlank()) return null

        val deviceId = deviceIdStore.getOrCreateDeviceId()
        CleartextAllowlist.allowUrl(route.baseUrl)
        val active = ActiveSession(
            accountId = account.id,
            serverId = account.serverId,
            serverName = account.serverName,
            userId = account.userId,
            username = account.username,
            displayName = account.displayName,
            avatarKey = account.avatarKey,
            accentHex = account.accentHex,
            accessToken = token,
            routeId = route.id,
            routeLabel = route.label,
            baseUrl = route.baseUrl.trimEnd('/'),
            deviceId = deviceId,
            allowSelfSignedCert = route.allowSelfSignedCert
        )
        _session.value = active
        return active
    }

    suspend fun updateAccountAppearance(
        accountId: String,
        displayName: String,
        avatarKey: String,
        accentHex: String
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanName = displayName.trim().ifBlank { "用户" }
        val rows = accountDao.updateAppearance(accountId, cleanName, avatarKey, accentHex, System.currentTimeMillis())
        if (rows == 0) return@withContext false
        val cur = _session.value
        if (cur != null && cur.accountId == accountId) {
            _session.value = cur.copy(
                displayName = cleanName,
                avatarKey = avatarKey,
                accentHex = accentHex
            )
        }
        true
    }

    suspend fun loginManual(
        rawServerAddress: String,
        username: String,
        password: String
    ): AuthResult = withContext(Dispatchers.IO) {
        val candidates = ServerUrlNormalizer.buildProbeCandidates(rawServerAddress)
        if (candidates.isEmpty()) {
            return@withContext AuthResult.Failure(AuthErrorKind.UNREACHABLE, "请输入有效的 Emby 服务器地址")
        }

        val deviceId = deviceIdStore.getOrCreateDeviceId()
        var probedUrl: String? = null
        var serverInfo: EmbyPublicSystemInfo? = null
        var lastError: AuthResult.Failure? = null

        for (candidate in candidates) {
            CleartextAllowlist.allowUrl(candidate)
            val probe = probeServer(candidate, deviceId)
            when (probe) {
                is ProbeOutcome.Ok -> {
                    probedUrl = candidate
                    serverInfo = probe.info
                    break
                }
                is ProbeOutcome.Err -> {
                    lastError = probe.failure
                    if (probe.failure.reason == AuthErrorKind.SSL_ERROR) {
                        return@withContext probe.failure
                    }
                }
            }
        }

        val resolvedUrl = probedUrl ?: return@withContext (
            lastError ?: AuthResult.Failure(AuthErrorKind.UNREACHABLE, "无法连接到 Emby 服务器，请检查地址和网络")
        )

        val authOutcome = authenticate(resolvedUrl, username.trim(), password, deviceId)
        val auth = when (authOutcome) {
            is AuthCallOutcome.Ok -> authOutcome.response
            is AuthCallOutcome.Err -> return@withContext authOutcome.failure
        }

        val userId = auth.user?.id.orEmpty()
        if (auth.accessToken.isBlank() || userId.isBlank()) {
            return@withContext AuthResult.Failure(AuthErrorKind.SERVER_ERROR, "服务器返回了不完整的登录凭据")
        }

        val serverId = auth.serverId.ifBlank { serverInfo?.id.orEmpty().ifBlank { UUID.randomUUID().toString() } }
        val serverName = serverInfo?.serverName.orEmpty().ifBlank { "Emby Server" }
        val resolvedName = auth.user?.name.orEmpty().ifBlank { username.trim() }
        val accountId = "${serverId}_${userId}"
        val existing = accountDao.getAccountById(accountId)

        val entity = AccountEntity(
            id = accountId,
            serverId = serverId,
            serverName = serverName,
            userId = userId,
            username = username.trim(),
            displayName = existing?.displayName ?: resolvedName,
            encryptedPassword = crypto.encrypt(password),
            encryptedToken = crypto.encrypt(auth.accessToken),
            avatarKey = existing?.avatarKey ?: "avatar_01",
            accentHex = existing?.accentHex ?: "#3B82F6",
            sortOrder = existing?.sortOrder ?: 0,
            isActive = true,
            updatedAtMs = System.currentTimeMillis()
        )
        val routeId = "${accountId}_primary"
        val route = ServerRouteEntity(
            id = routeId,
            accountId = accountId,
            label = "主线路",
            baseUrl = resolvedUrl,
            isSelected = true,
            lastAvailable = true
        )

        accountDao.clearActiveFlags()
        accountDao.upsertAccount(entity)
        accountDao.clearSelectedRoute(accountId)
        accountDao.upsertRoute(route)

        CleartextAllowlist.allowUrl(route.baseUrl)
        val active = ActiveSession(
            accountId = accountId,
            serverId = serverId,
            serverName = serverName,
            userId = userId,
            username = entity.username,
            displayName = entity.displayName,
            avatarKey = entity.avatarKey,
            accentHex = entity.accentHex,
            accessToken = auth.accessToken,
            routeId = routeId,
            routeLabel = route.label,
            baseUrl = resolvedUrl,
            deviceId = deviceId
        )
        _session.value = active
        AuthResult.Success(active)
    }

    // ---- Multi-Route Management & Speedtest & Automatic Failover ----

    suspend fun addRoute(accountId: String, label: String, rawAddress: String): Result<ServerRouteEntity> =
        withContext(Dispatchers.IO) {
            val candidates = ServerUrlNormalizer.buildProbeCandidates(rawAddress)
            if (candidates.isEmpty()) return@withContext Result.failure(IllegalArgumentException("线路地址无效"))
            val deviceId = deviceIdStore.getOrCreateDeviceId()

            val account = accountDao.getAccountById(accountId)
            var workingUrl: String? = null
            var latency = -1L
            var lastErr = "无法连接到目标线路"
            for (c in candidates) {
                CleartextAllowlist.allowUrl(c)
                val start = System.currentTimeMillis()
                when (val probe = probeServer(c, deviceId)) {
                    is ProbeOutcome.Ok -> {
                        // H40: Reject route pointing to a different Emby server
                        if (account != null && account.serverId.isNotBlank() &&
                            probe.info.id.isNotBlank() && probe.info.id != account.serverId
                        ) {
                            lastErr = "目标地址属于不同的 Emby 服务器（ID 不匹配）"
                            continue
                        }
                        workingUrl = c
                        latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        break
                    }
                    is ProbeOutcome.Err -> {
                        lastErr = probe.failure.message
                    }
                }
            }

            if (workingUrl == null) {
                return@withContext Result.failure(IllegalStateException(lastErr))
            }

            val route = ServerRouteEntity(
                id = "${accountId}_route_${UUID.randomUUID().toString().take(8)}",
                accountId = accountId,
                label = label.trim().ifBlank { "备用线路" },
                baseUrl = workingUrl.trimEnd('/'),
                isSelected = false,
                lastLatencyMs = latency,
                lastAvailable = true
            )
            accountDao.upsertRoute(route)
            Result.success(route)
        }

    suspend fun selectRoute(accountId: String, routeId: String): ActiveSession? = withContext(Dispatchers.IO) {
        val account = accountDao.getAccountById(accountId)
        val routes = accountDao.getRoutesForAccount(accountId)
        val target = routes.firstOrNull { it.id == routeId } ?: return@withContext null
        CleartextAllowlist.allowUrl(target.baseUrl)
        // v0.5.12 H41: Verify target route identity matches account serverId if reachable so tokens are never sent to a different server
        if (account != null && account.serverId.isNotBlank()) {
            val probe = probeServer(target.baseUrl, deviceIdStore.getOrCreateDeviceId())
            // v0.5.15: probe failure also rejects — never send the existing token to an
            // unverified host (previously only identity mismatch was rejected).
            if (probe !is ProbeOutcome.Ok) return@withContext null
            if (probe.info.id.isNotBlank() && probe.info.id != account.serverId) {
                return@withContext null
            }
        }
        accountDao.clearSelectedRoute(accountId)
        accountDao.selectRoute(routeId)
        val cur = _session.value
        if (cur != null && cur.accountId == accountId) {
            val updated = cur.copy(
                routeId = target.id,
                routeLabel = target.label,
                baseUrl = target.baseUrl.trimEnd('/')
            )
            _session.value = updated
            return@withContext updated
        }
        null
    }

    suspend fun deleteRoute(accountId: String, routeId: String): Boolean = withContext(Dispatchers.IO) {
        val routes = accountDao.getRoutesForAccount(accountId)
        if (routes.size <= 1) return@withContext false // Keep at least 1 route
        val deletingSelected = routes.firstOrNull { it.id == routeId }?.isSelected == true
        accountDao.deleteRoute(routeId)
        if (deletingSelected) {
            val next = routes.firstOrNull { it.id != routeId }
            if (next != null) selectRoute(accountId, next.id)
        }
        true
    }

    /**
     * Benchmarks all routes for an account concurrently (TTFB latency on /System/Info/Public)
     * and optionally auto-selects the fastest reachable route without losing login session.
     */
    suspend fun testAllRoutes(accountId: String, autoSelectFastest: Boolean): List<ServerRouteEntity> =
        withContext(Dispatchers.IO) {
            val routes = accountDao.getRoutesForAccount(accountId)
            val deviceId = deviceIdStore.getOrCreateDeviceId()
            val measured = coroutineScope {
                routes.map { route ->
                    async {
                        val start = System.currentTimeMillis()
                        val ok = probeServer(route.baseUrl, deviceId) is ProbeOutcome.Ok
                        val ms = if (ok) (System.currentTimeMillis() - start).coerceAtLeast(1L) else -1L
                        accountDao.updateRouteSpeed(route.id, ms, ok)
                        route.copy(lastLatencyMs = ms, lastAvailable = ok)
                    }
                }.awaitAll()
            }

            if (autoSelectFastest) {
                val fastest = measured.filter { it.lastAvailable && it.lastLatencyMs > 0 }
                    .minByOrNull { it.lastLatencyMs }
                if (fastest != null) {
                    val switched = selectRoute(accountId, fastest.id)
                    if (switched != null) {
                        _routeNotice.value = "已自动选择最快线路：${fastest.label}（${fastest.lastLatencyMs}ms）"
                    }
                }
            }
            measured.sortedWith(compareByDescending<ServerRouteEntity> { it.lastAvailable }.thenBy {
                if (it.lastLatencyMs < 0) Long.MAX_VALUE else it.lastLatencyMs
            })
        }

    /**
     * Called automatically by EmbyAuthInterceptor when the current route fails to connect.
     * Probes alternate routes for the active account and switches without losing Token/UserId.
     */
    suspend fun failoverToNextRoute(failedRouteId: String): ActiveSession? = withContext(Dispatchers.IO) {
        val current = _session.value ?: return@withContext null
        accountDao.updateRouteSpeed(failedRouteId, -1L, false)
        val candidates = accountDao.getRoutesForAccount(current.accountId)
            .filter { it.id != failedRouteId }
        if (candidates.isEmpty()) return@withContext null

        for (candidate in candidates) {
            val start = System.currentTimeMillis()
            val probe = probeServer(candidate.baseUrl, current.deviceId)
            if (probe is ProbeOutcome.Ok) {
                val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                accountDao.updateRouteSpeed(candidate.id, ms, true)
                val switched = selectRoute(current.accountId, candidate.id)
                if (switched != null) {
                    _routeNotice.value = "原线路不可达，已自动切换至「${candidate.label}」（${ms}ms）"
                    return@withContext switched
                }
            } else {
                accountDao.updateRouteSpeed(candidate.id, -1L, false)
            }
        }
        null
    }

    suspend fun reauthenticateCurrent(): ActiveSession? = withContext(Dispatchers.IO) {
        val current = _session.value ?: return@withContext null
        val account = accountDao.getAccountById(current.accountId) ?: return@withContext null
        val plainPassword = runCatching { crypto.decrypt(account.encryptedPassword) }.getOrDefault("")
        val outcome = authenticate(current.baseUrl, account.username, plainPassword, current.deviceId)
        if (outcome is AuthCallOutcome.Ok && outcome.response.accessToken.isNotBlank()) {
            val newToken = outcome.response.accessToken
            accountDao.upsertAccount(
                account.copy(
                    encryptedToken = crypto.encrypt(newToken),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            val updated = current.copy(accessToken = newToken)
            _session.value = updated
            return@withContext updated
        }
        null
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        accountDao.clearActiveFlags()
        _session.value = null
    }

    suspend fun deleteAccount(accountId: String) = withContext(Dispatchers.IO) {
        accountDao.deleteAccount(accountId)
        if (_session.value?.accountId == accountId) {
            _session.value = null
        }
    }

    private sealed interface ProbeOutcome {
        data class Ok(val info: EmbyPublicSystemInfo) : ProbeOutcome
        data class Err(val failure: AuthResult.Failure) : ProbeOutcome
    }

    private fun probeServer(baseUrl: String, deviceId: String): ProbeOutcome {
        return try {
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/System/Info/Public")
                .header("X-Emby-Authorization", buildAuthorizationHeader(deviceId))
                .get()
                .build()
            probeClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return ProbeOutcome.Err(
                        AuthResult.Failure(
                            AuthErrorKind.SERVER_ERROR,
                            "服务器探测失败（HTTP ${resp.code}）"
                        )
                    )
                }
                val body = resp.body?.string().orEmpty()
                val info = runCatching {
                    json.decodeFromString<EmbyPublicSystemInfo>(body)
                }.getOrNull()
                if (info == null || info.id.isBlank()) {
                    return ProbeOutcome.Err(
                        AuthResult.Failure(
                            AuthErrorKind.SERVER_ERROR,
                            "目标响应不是有效的 Emby 服务器（缺少 Server Id）"
                        )
                    )
                }
                ProbeOutcome.Ok(info)
            }
        } catch (e: IllegalArgumentException) {
            ProbeOutcome.Err(AuthResult.Failure(AuthErrorKind.UNREACHABLE, "服务器地址格式无效：${e.message}"))
        } catch (e: SSLException) {
            ProbeOutcome.Err(
                AuthResult.Failure(
                    AuthErrorKind.SSL_ERROR,
                    "HTTPS 证书校验失败，请检查服务器证书或改用正确协议"
                )
            )
        } catch (e: SocketTimeoutException) {
            ProbeOutcome.Err(
                AuthResult.Failure(
                    AuthErrorKind.TIMEOUT,
                    "连接服务器超时，请检查端口与网络连通性"
                )
            )
        } catch (e: UnknownHostException) {
            ProbeOutcome.Err(
                AuthResult.Failure(
                    AuthErrorKind.UNREACHABLE,
                    "无法解析服务器域名，请检查地址是否正确"
                )
            )
        } catch (e: IOException) {
            ProbeOutcome.Err(
                AuthResult.Failure(
                    AuthErrorKind.UNREACHABLE,
                    "无法连接到服务器（${e.javaClass.simpleName}）"
                )
            )
        }
    }

    private sealed interface AuthCallOutcome {
        data class Ok(val response: AuthenticateResponse) : AuthCallOutcome
        data class Err(val failure: AuthResult.Failure) : AuthCallOutcome
    }

    private fun authenticate(
        baseUrl: String,
        username: String,
        password: String,
        deviceId: String
    ): AuthCallOutcome {
        return try {
            val payload = json.encodeToString(AuthenticateRequest(username = username, pw = password))
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/Users/AuthenticateByName")
                .header("X-Emby-Authorization", buildAuthorizationHeader(deviceId))
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            probeClient.newCall(request).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> {
                        val body = resp.body?.string().orEmpty()
                        val parsed = json.decodeFromString<AuthenticateResponse>(body)
                        AuthCallOutcome.Ok(parsed)
                    }
                    401, 403 -> AuthCallOutcome.Err(
                        AuthResult.Failure(
                            AuthErrorKind.INVALID_CREDENTIALS,
                            "用户名或密码错误，请核对后重试"
                        )
                    )
                    else -> AuthCallOutcome.Err(
                        AuthResult.Failure(
                            AuthErrorKind.SERVER_ERROR,
                            "登录失败（HTTP ${resp.code}）"
                        )
                    )
                }
            }
        } catch (e: SSLException) {
            AuthCallOutcome.Err(AuthResult.Failure(AuthErrorKind.SSL_ERROR, "HTTPS 证书校验失败"))
        } catch (e: SocketTimeoutException) {
            AuthCallOutcome.Err(AuthResult.Failure(AuthErrorKind.TIMEOUT, "登录请求超时，请稍后重试"))
        } catch (e: IOException) {
            AuthCallOutcome.Err(AuthResult.Failure(AuthErrorKind.UNREACHABLE, "网络连接异常，请检查服务器状态"))
        }
    }

    suspend fun resolveSessionForAccount(accountId: String): ActiveSession? = withContext(Dispatchers.IO) {
        val acc = accountDao.getAccountById(accountId) ?: return@withContext null
        val route = accountDao.getSelectedRoute(accountId)
            ?: accountDao.getRoutesForAccount(accountId).firstOrNull()
            ?: return@withContext null
        val token = runCatching { crypto.decrypt(acc.encryptedToken) }.getOrNull().orEmpty()
        if (token.isBlank()) return@withContext null
        CleartextAllowlist.allowUrl(route.baseUrl)
        ActiveSession(
            accountId = acc.id,
            serverId = acc.serverId,
            serverName = acc.serverName,
            routeId = route.id,
            routeLabel = route.label,
            baseUrl = route.baseUrl,
            userId = acc.userId,
            username = acc.username,
            displayName = acc.displayName,
            avatarKey = acc.avatarKey,
            accentHex = acc.accentHex,
            accessToken = token,
            deviceId = deviceIdStore.getOrCreateDeviceId(),
            allowSelfSignedCert = route.allowSelfSignedCert
        )
    }

    suspend fun getAllAccountsAndRoutes(): Pair<List<AccountEntity>, Map<String, List<ServerRouteEntity>>> =
        withContext(Dispatchers.IO) {
            val accs = accountDao.getAllAccounts()
            val map = accs.associate { it.id to accountDao.getRoutesForAccount(it.id) }
            accs to map
        }

    suspend fun importAccountAndRoutes(account: AccountEntity, routes: List<ServerRouteEntity>) =
        withContext(Dispatchers.IO) {
            accountDao.upsertAccount(account)
            routes.forEach {
                CleartextAllowlist.allowUrl(it.baseUrl)
                accountDao.upsertRoute(it)
            }
        }
}
