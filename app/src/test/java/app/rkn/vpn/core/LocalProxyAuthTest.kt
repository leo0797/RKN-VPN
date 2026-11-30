package app.rkn.vpn.core

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Authenticator
import java.net.InetAddress
import java.net.PasswordAuthentication
import java.net.ServerSocket
import java.net.Socket
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalProxyAuthTest {

    @Before
    fun setUp() {
        LocalProxy.configureAuth()
        LocalProxyAuth.clear()
    }

    @After
    fun tearDown() {
        LocalProxyAuth.clear()
        Authenticator.setDefault(null)
    }

    @Test
    fun returnsCredentialsOnlyForCurrentLoopbackProxy() {
        LocalProxyAuth.configure(41_000, "user", "secret")

        val auth = request("127.0.0.1", 41_000)
        assertNotNull(auth)
        assertEquals("user", auth!!.userName)
        assertEquals("secret", String(auth.password))

        assertNull(request("127.0.0.1", 41_001))
        assertNull(request("example.com", 41_000))

        // Concurrent sessions keep their own credentials, keyed by proxy port.
        LocalProxyAuth.configure(41_001, "other-user", "other-secret")
        assertEquals("other-user", request("127.0.0.1", 41_001)!!.userName)
        assertEquals("user", request("127.0.0.1", 41_000)!!.userName)

        LocalProxyAuth.clear()
        assertNull(request("127.0.0.1", 41_000))
        assertNull(request("127.0.0.1", 41_001))
    }

    @Test
    fun openConfiguresAuthForItsSession() {
        val connection = LocalProxy(42_000, "session-user", "session-pass")
            .open(URL("http://127.0.0.1:1/"))

        // HTTPS via HTTP proxy loses this header on CONNECT, so auth now goes
        // through Authenticator instead of an ineffective request property.
        assertNull(connection.getRequestProperty("Proxy-Authorization"))
        connection.disconnect()

        val auth = request("127.0.0.1", 42_000)
        assertNotNull(auth)
        assertEquals("session-user", auth!!.userName)
        assertEquals("session-pass", String(auth.password))
    }

    @Test
    fun requestGoesThroughAuthenticatedSocks5Proxy() {
        val upstream = MockWebServer()
        upstream.enqueue(MockResponse().setBody("proxied"))
        upstream.start()

        AuthSocks5Proxy("proxy-user", "proxy-pass").use { proxy ->
            val connection = LocalProxy(proxy.port, "proxy-user", "proxy-pass")
                .open(URL(upstream.url("/").toString()))
            try {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                assertEquals("proxied", body)
            } finally {
                connection.disconnect()
            }
        }
        upstream.shutdown()
    }

    private fun request(host: String, port: Int): PasswordAuthentication? =
        Authenticator.requestPasswordAuthentication(
            host,
            InetAddress.getByName(host),
            port,
            "https",
            "proxy",
            null,
            null,
            Authenticator.RequestorType.SERVER
        )

    /** Minimal SOCKS5 proxy that rejects requests without the session credentials. */
    private class AuthSocks5Proxy(
        private val expectedUser: String,
        private val expectedPassword: String
    ) : Closeable {

        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort

        private val acceptor = Thread {
            try {
                while (!server.isClosed) {
                    val client = server.accept()
                    Thread { handle(client) }.apply { isDaemon = true; start() }
                }
            } catch (_: Exception) {
                // Server closed.
            }
        }.apply { isDaemon = true; start() }

        private fun handle(client: Socket) {
            try {
                val input = client.getInputStream()
                val output = client.getOutputStream()

                val greetingVersion = input.read()
                val methodCount = input.read()
                if (greetingVersion != 5 || methodCount <= 0) return
                readFully(input, ByteArray(methodCount))

                // Username/password auth (RFC 1929).
                output.write(byteArrayOf(5, 2))
                output.flush()

                val authVersion = input.read()
                val userLength = input.read()
                if (authVersion != 1 || userLength < 0) return
                val user = ByteArray(userLength).also { readFully(input, it) }
                val passwordLength = input.read()
                if (passwordLength < 0) return
                val password = ByteArray(passwordLength).also { readFully(input, it) }

                val authenticated = authVersion == 1 &&
                    String(user) == expectedUser &&
                    String(password) == expectedPassword
                output.write(byteArrayOf(1, if (authenticated) 0 else 1))
                output.flush()
                if (!authenticated) return

                val connectVersion = input.read()
                val command = input.read()
                input.read() // reserved
                val addressType = input.read()
                if (connectVersion != 5 || command != 1) return

                val host = when (addressType) {
                    1 -> ByteArray(4).also { readFully(input, it) }
                        .joinToString(".") { (it.toInt() and 0xff).toString() }
                    3 -> {
                        val length = input.read()
                        if (length <= 0) return
                        ByteArray(length).also { readFully(input, it) }.toString(Charsets.UTF_8)
                    }
                    else -> return
                }
                val targetPort = (input.read() shl 8) or input.read()

                val upstream = Socket(host, targetPort)
                output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                output.flush()

                val toUpstream = pipe(input, upstream.getOutputStream())
                val fromUpstream = pipe(upstream.getInputStream(), output)
                toUpstream.join(5_000)
                fromUpstream.join(5_000)
                upstream.close()
            } catch (_: Exception) {
                // Client disconnected; let the socket close in finally.
            } finally {
                runCatching { client.close() }
            }
        }

        private fun pipe(from: InputStream, to: OutputStream): Thread = Thread {
            try {
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = from.read(buffer)
                    if (read < 0) break
                    to.write(buffer, 0, read)
                    to.flush()
                }
            } catch (_: Exception) {
                // Connection closed.
            }
        }.apply { isDaemon = true; start() }

        private fun readFully(input: InputStream, target: ByteArray) {
            var offset = 0
            while (offset < target.size) {
                val read = input.read(target, offset, target.size - offset)
                if (read < 0) throw EOFException()
                offset += read
            }
        }

        override fun close() {
            server.close()
            acceptor.interrupt()
        }
    }
}
