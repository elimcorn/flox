package com.flox.tv.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class LanQrSetupServerTest {

    private fun fakeSession() = ActiveSession(
        accountId = "acc-1",
        serverId = "srv-1",
        serverName = "客厅 Emby",
        baseUrl = "http://192.168.1.10:8096",
        routeId = "route-1",
        routeLabel = "默认线路",
        userId = "u-1",
        username = "demo",
        displayName = "Demo",
        avatarKey = "avatar_01",
        accentHex = "#3B82F6",
        accessToken = "tok-123",
        deviceId = "dev-1"
    )

    @Test
    fun qrSetup_validSubmit_succeedsWithoutCrashAndInvokesCallback() {
        val successLatch = CountDownLatch(1)
        val capturedCreds = AtomicReference<Triple<String, String, String>>()
        val server = LanQrSetupServer(
            loginHandler = { srv, user, pass ->
                capturedCreds.set(Triple(srv, user, pass))
                AuthResult.Success(fakeSession())
            },
            onLoginSucceeded = { successLatch.countDown() }
        )

        try {
            server.start()
            val url = server.buildSetupUrl("127.0.0.1")

            // 1. GET form page
            val getConn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, getConn.responseCode)
            getConn.disconnect()

            // 2. POST credentials including special characters
            val body = "server=${URLEncoder.encode("http://192.168.1.10:8096", "UTF-8")}" +
                "&username=${URLEncoder.encode("alice", "UTF-8")}" +
                "&password=${URLEncoder.encode("p@ss%word!", "UTF-8")}"
            val postConn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, postConn.responseCode)
            val resp = BufferedReader(InputStreamReader(postConn.inputStream, Charsets.UTF_8)).readText()
            assertTrue(resp.contains("登录成功"))
            postConn.disconnect()

            assertTrue("onLoginSucceeded must be invoked without crashing", successLatch.await(3, TimeUnit.SECONDS))
            assertEquals(Triple("http://192.168.1.10:8096", "alice", "p@ss%word!"), capturedCreds.get())
        } finally {
            server.stop()
        }
    }

    @Test
    fun qrSetup_malformedPercentAndLoginFailure_returnsErrorHtmlWithoutCrashing() {
        val statusRef = AtomicReference<String?>()
        val server = LanQrSetupServer(
            loginHandler = { _, _, _ ->
                AuthResult.Failure(AuthErrorKind.INVALID_CREDENTIALS, "用户名或密码错误")
            },
            onStatusChanged = { statusRef.set(it) },
            onLoginSucceeded = { throw AssertionError("Should not succeed on failure") }
        )

        try {
            server.start()
            val url = server.buildSetupUrl("127.0.0.1")
            // Deliberately send raw unescaped '%' in password (previously crashed URLDecoder!)
            val rawBody = "server=http://192.168.1.10:8096&username=bob&password=bad%ZZpass"
            val postConn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write(rawBody.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, postConn.responseCode)
            val resp = BufferedReader(InputStreamReader(postConn.inputStream, Charsets.UTF_8)).readText()
            assertTrue("Must display friendly error message", resp.contains("用户名或密码错误"))
            postConn.disconnect()
        } finally {
            server.stop()
        }
    }

    @Test
    fun qrInputServer_submitsTextToCallbackSafely() {
        val latch = CountDownLatch(1)
        val received = AtomicReference<String>()
        val inputServer = LanQrInputServer(
            fieldTitle = "全局搜索",
            placeholder = "输入片名",
            onTextSubmitted = {
                received.set(it)
                latch.countDown()
            }
        )
        try {
            inputServer.start()
            val url = inputServer.buildInputUrl("127.0.0.1")
            val body = "value=${URLEncoder.encode("沙丘 2", "UTF-8")}"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, conn.responseCode)
            conn.disconnect()
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals("沙丘 2", received.get())
        } finally {
            inputServer.stop()
        }
    }
}
