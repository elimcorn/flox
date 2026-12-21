package com.flox.tv.core.auth

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread

class CleartextAllowlistTest {

    @Test
    fun blocksUnconfiguredHttpHostAndAllowsConfiguredHost() {
        assertFalse(CleartextAllowlist.isHostAllowed("192.168.99.50"))
        assertTrue(CleartextAllowlist.isHostAllowed("127.0.0.1"))
        assertTrue(CleartextAllowlist.isHostAllowed("localhost"))

        CleartextAllowlist.allowUrl("http://192.168.99.50:8096")
        assertTrue(CleartextAllowlist.isHostAllowed("192.168.99.50"))
    }

    @Test
    fun interceptorBlocksUnregisteredHttpAllowsHttpsAndServesAllowlistedHttpViaSocket() {
        val client = OkHttpClient.Builder()
            .addInterceptor(ScopedCleartextInterceptor())
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody())
                    .build()
            }
            .build()

        // 1. Unregistered HTTP must be rejected immediately
        try {
            client.newCall(Request.Builder().url("http://untrusted.example.com/test").build()).execute()
            fail("Expected IOException for unconfigured cleartext host")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("已拦截未授权的明文 HTTP 请求"))
        }

        // 2. HTTPS always passes through to OkHttp chain
        val httpsResp = client.newCall(Request.Builder().url("https://emby.example.com/test").build()).execute()
        assertEquals(200, httpsResp.code)
        httpsResp.close()

        // 3. Registered HTTP executes over AllowlistedHttp1Transport even when OS cleartext is disabled
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(start = true) {
            server.use { ss ->
                val sock = ss.accept()
                sock.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val body = """{"ServerName":"FloxTest"}"""
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    s.getOutputStream().write(resp.toByteArray())
                    s.getOutputStream().flush()
                }
            }
        }

        // 3a. Localhost passes through interceptor
        val localResp = client.newCall(Request.Builder().url("http://127.0.0.1:$port/ping").build()).execute()
        assertEquals(200, localResp.code)
        localResp.close()

        // 3b. AllowlistedHttp1Transport serves real HTTP/1.1 over raw Socket
        val rawReq = Request.Builder().url("http://127.0.0.1:$port/emby/System/Info").build()
        val socketResp = AllowlistedHttp1Transport.execute(rawReq, 3000, 3000)
        assertEquals(200, socketResp.code)
        assertTrue(socketResp.body?.string().orEmpty().contains("FloxTest"))
        socketResp.close()
        serverThread.join(2000)
    }
}
