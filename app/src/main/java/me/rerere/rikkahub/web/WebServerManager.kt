package me.rerere.rikkahub.web

import android.content.Context
import android.util.Log
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.workspace.RpSnapshotManager
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.repository.MemoryGraphRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.web.dto.ErrorResponse
import me.rerere.rikkahub.web.routes.rpDataRoutes
import me.rerere.rikkahub.web.startWebServer
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.Base64

private const val TAG = "WebServerManager"
private const val HOST_ALL_INTERFACES = "0.0.0.0"
private const val HOST_LOOPBACK = "127.0.0.1"
private const val RP_BRIDGE_TOKEN_BYTES = 24 // Base64 URL-safe 无填充后固定 32 字符

data class WebServerState(
    val isRunning: Boolean = false,
    val isLoading: Boolean = false,
    val port: Int = 8080,
    val serviceName: String = DEFAULT_SERVICE_NAME,
    val localhostOnly: Boolean = false,
    val hostname: String? = null,
    val address: String? = null,
    val rpBridgeToken: String? = null,
    val error: String? = null
)

data class LocalRpBridgeEndpoint(
    val baseUrl: String,
    val token: String,
)

class WebServerManager(
    private val context: Context,
    private val appScope: AppScope,
    private val chatService: ChatService,
    private val conversationRepo: ConversationRepository,
    private val folderRepo: FolderRepository,
    private val settingsStore: SettingsStore,
    private val filesManager: FilesManager,
    private val memoryRepository: MemoryRepository,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val rpSnapshotManager: RpSnapshotManager,
) {
    private val secureRandom = SecureRandom()
    @Volatile
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val localBridgeMutex = Mutex()
    private var localBridgeServer: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var localBridgeEndpoint: LocalRpBridgeEndpoint? = null
    private val nsdRegistrar = NsdServiceRegistrar(context)

    private val _state = MutableStateFlow(WebServerState())
    val state: StateFlow<WebServerState> = _state.asStateFlow()

    fun start(
        port: Int = 8080,
        serviceName: String = DEFAULT_SERVICE_NAME,
        localhostOnly: Boolean = false
    ) {
        if (server != null) {
            Log.w(TAG, "Server already running")
            return
        }

        appScope.launch {
            // 仅本机模式绑定回环地址
            val host = if (localhostOnly) HOST_LOOPBACK else HOST_ALL_INTERFACES
            val baseState = WebServerState(
                port = port,
                serviceName = serviceName,
                localhostOnly = localhostOnly
            )
            try {
                _state.value = _state.value.copy(isLoading = true)
                Log.i(TAG, "Starting web server on $host:$port")
                if (!isPortAvailable(port)) {
                    Log.w(TAG, "Port $port is already in use")
                    _state.value = baseState.copy(error = "Port $port is already in use")
                    return@launch
                }
                val bridgeToken = generateRpBridgeToken()
                server = startWebServer(port = port, host = host) {
                    configureWebApi(
                        context = context,
                        chatService = chatService,
                        conversationRepo = conversationRepo,
                        folderRepo = folderRepo,
                        settingsStore = settingsStore,
                        filesManager = filesManager,
                        memoryRepository = memoryRepository,
                        memoryGraphRepository = memoryGraphRepository,
                        rpSnapshotManager = rpSnapshotManager,
                        rpBridgeToken = bridgeToken,
                    )
                }.start(wait = false)

                _state.value = baseState.copy(isRunning = true, rpBridgeToken = bridgeToken)
                // 仅局域网模式注册 mDNS
                if (!localhostOnly) {
                    runCatching {
                        nsdRegistrar.register(
                            port = port,
                            serviceName = serviceName,
                            onRegistered = { info ->
                                _state.value = _state.value.copy(
                                    serviceName = info.serviceName,
                                    hostname = info.hostname,
                                    address = info.address.hostAddress
                                )
                            }
                        )
                    }.onFailure {
                        Log.w(TAG, "NSD register failed", it)
                    }
                }
                Log.i(TAG, "Web server started successfully on $host:$port")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start web server", e)
                _state.value = baseState.copy(error = e.message)
            }
        }
    }

    fun reportError(message: String) {
        _state.value = _state.value.copy(
            isRunning = false,
            isLoading = false,
            rpBridgeToken = null,
            error = message,
        )
    }

    suspend fun ensureLocalRpBridge(): LocalRpBridgeEndpoint? = localBridgeMutex.withLock {
        val mainState = _state.value
        if (server != null && mainState.isRunning && !mainState.rpBridgeToken.isNullOrBlank()) {
            return@withLock LocalRpBridgeEndpoint(
                baseUrl = "http://$HOST_LOOPBACK:${mainState.port}",
                token = mainState.rpBridgeToken,
            )
        }
        if (localBridgeServer != null) {
            localBridgeEndpoint?.let { return@withLock it }
        }

        val token = generateRpBridgeToken()
        val bridgeServer = embeddedServer(CIO, host = HOST_LOOPBACK, port = 0) {
            install(ContentNegotiation) {
                json(JsonInstant)
            }
            install(StatusPages) {
                status(HttpStatusCode.NotFound) { call, status ->
                    call.respond(status, ErrorResponse("Not Found", status.value))
                }
                exception<ApiException> { call, cause ->
                    call.respond(cause.status, ErrorResponse(cause.message, cause.status.value))
                }
                exception<Throwable> { call, cause ->
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ErrorResponse(cause.message ?: "Internal server error", 500),
                    )
                }
            }
            routing {
                get("/health") {
                    call.respond(HttpStatusCode.OK, buildJsonObject { put("ok", true) })
                }
                route("/api") {
                    rpDataRoutes(
                        settingsStore = settingsStore,
                        conversationRepo = conversationRepo,
                        memoryRepository = memoryRepository,
                        memoryGraphRepository = memoryGraphRepository,
                        rpSnapshotManager = rpSnapshotManager,
                        rpBridgeToken = token,
                        allowJwt = false,
                    )
                }
            }
        }

        return@withLock try {
            bridgeServer.startSuspend(wait = false)
            val resolvedPort = bridgeServer.engine.resolvedConnectors().firstOrNull()?.port
                ?: error("Local RP bridge failed to bind a loopback port")
            val endpoint = LocalRpBridgeEndpoint(
                baseUrl = "http://$HOST_LOOPBACK:$resolvedPort",
                token = token,
            )
            localBridgeServer = bridgeServer
            localBridgeEndpoint = endpoint
            Log.i(TAG, "Local RP bridge started on $HOST_LOOPBACK:$resolvedPort")
            endpoint
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start local RP bridge", e)
            runCatching { bridgeServer.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 1_000) }
            null
        }
    }

    suspend fun stopLocalRpBridge() {
        localBridgeMutex.withLock {
            stopLocalRpBridgeLocked()
        }
    }

    private suspend fun stopLocalRpBridgeLocked() {
        val existing = localBridgeServer ?: return
        localBridgeServer = null
        localBridgeEndpoint = null
        runCatching {
            existing.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 1_000)
        }.onFailure {
            Log.w(TAG, "Failed to stop local RP bridge", it)
        }
        Log.i(TAG, "Local RP bridge stopped")
    }

    fun stop() {
        _state.value = _state.value.copy(
            isRunning = false,
            isLoading = true,
            hostname = null,
            address = null,
            rpBridgeToken = null,
            error = null,
        )
        appScope.launch {
            try {
                Log.i(TAG, "Stopping web server")
                server?.stop(1000, 2000)
                server = null
                stopLocalRpBridge()
                runCatching {
                    nsdRegistrar.unregister()
                }.onFailure {
                    Log.w(TAG, "NSD unregister failed", it)
                }
                _state.value = _state.value.copy(isLoading = false, rpBridgeToken = null)
                Log.i(TAG, "Web server stopped")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stop web server", e)
                _state.value = _state.value.copy(isLoading = false, rpBridgeToken = null, error = e.message)
            }
        }
    }

    private fun generateRpBridgeToken(): String {
        val bytes = ByteArray(RP_BRIDGE_TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun restart(
        port: Int = _state.value.port,
        serviceName: String = _state.value.serviceName,
        localhostOnly: Boolean = _state.value.localhostOnly
    ) {
        stop()
        start(port, serviceName, localhostOnly)
    }

    private fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use { true }
        } catch (e: Exception) {
            false
        }
    }
}
