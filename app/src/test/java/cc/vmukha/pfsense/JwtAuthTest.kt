package cc.vmukha.pfsense

import cc.vmukha.pfsense.data.pfrest.*
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.Credentials
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class JwtAuthTest {
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val user = Credentials.Password("android", "pässword")
    private val version = """{"data":{"version":"2.9.2-RELEASE"}}"""

    private fun jwt(expSeconds: Long, n: Int = 1): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return listOf("""{"alg":"HS256"}""", """{"exp":$expSeconds,"n":$n}""").joinToString(".") { enc.encodeToString(it.toByteArray()) } + ".sig"
    }

    private fun token(t: String) = json("""{"data":{"token":"$t"}}""")

    private fun trusted(b: OkHttpClient.Builder) = b.sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)

    private fun run(clock: () -> Long = { 0L }, block: (MockWebServer, PfRestBackend) -> Unit) {
        MockWebServer().use { server ->
            server.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory())
            server.start()
            val base = server.url("/")
            val auth = JwtAuth(base, user, trusted(OkHttpClient.Builder()).build(), now = clock)
            val client = trusted(OkHttpClient.Builder()).addInterceptor(PfRestInterceptor(auth)).build()
            block(server, PfRestBackend(PfRestClient.api(base, client)))
        }
    }

    @Test fun tokenIsFetchedOnceAndSentAsBearer() = run { server, backend ->
        val t = jwt(3600)
        server.enqueue(token(t)); server.enqueue(json(version)); server.enqueue(json(version))
        runBlocking { backend.version(); backend.version() }
        val login = server.takeRequest()
        assertEquals("POST", login.method)
        assertEquals("/api/v2/auth/jwt", login.target)
        assertEquals(okhttp3.Credentials.basic("android", "pässword", Charsets.UTF_8), login.headers["Authorization"])
        repeat(2) {
            val r = server.takeRequest()
            assertEquals("Bearer $t", r.headers["Authorization"])
            assertNull(r.headers["X-API-Key"])
        }
        assertEquals(3, server.requestCount)
    }

    @Test fun tokenIsRenewedBeforeExpiry() {
        var now = 0L
        run({ now }) { server, backend ->
            server.enqueue(token(jwt(600, 1))); server.enqueue(json(version))
            server.enqueue(token(jwt(1200, 2))); server.enqueue(json(version))
            runBlocking { backend.version() }
            now = 550_000 // До конца срока меньше минуты.
            runBlocking { backend.version() }
            val paths = (0 until server.requestCount).map { server.takeRequest().target }
            assertEquals(listOf("/api/v2/auth/jwt", "/api/v2/system/version", "/api/v2/auth/jwt", "/api/v2/system/version"), paths)
        }
    }

    @Test fun expiredTokenIsRenewedAfter401() = run { server, backend ->
        server.enqueue(token(jwt(3600, 1)))
        server.enqueue(json("""{"response_id":"AUTH_AUTHENTICATION_FAILED"}""", 401))
        server.enqueue(token(jwt(3600, 2)))
        server.enqueue(json(version))
        assertEquals("2.9.2-RELEASE", runBlocking { backend.version() })
        assertEquals(4, server.requestCount)
    }

    @Test fun rejectedPasswordStopsAllRequests() = run { server, backend ->
        server.enqueue(json("""{"response_id":"AUTH_AUTHENTICATION_FAILED"}""", 401))
        assertThrows(BackendException.Unauthorized::class.java) { runBlocking { backend.version() } }
        assertThrows(BackendException.Unauthorized::class.java) { runBlocking { backend.system() } }
        assertEquals(1, server.requestCount)
    }

    @Test fun missingJwtPrivilegeIsNamed() = run { server, backend ->
        server.enqueue(json("""{"response_id":"AUTH_AUTHORIZATION_FAILED"}""", 403))
        val e = assertThrows(BackendException.Forbidden::class.java) { runBlocking { backend.version() } }
        assertEquals("api-v2-auth-jwt-post", e.privilege)
    }

    @Test fun readClientStillSendsOnlyGet() = run { server, _ ->
        val client = PfRestClient.okHttp(user, server.url("/")) { trusted(this) }
        val request = okhttp3.Request.Builder().url(server.url("/api/v2/firewall/rule"))
            .method("DELETE", null).build()
        assertThrows(java.io.IOException::class.java) { client.newCall(request).execute() }
        assertEquals(0, server.requestCount)
    }

    @Test fun expiryIsReadFromToken() {
        assertEquals(1_700_000_000_000, JwtAuth.expiry(jwt(1_700_000_000)))
        assertNull(JwtAuth.expiry("not-a-jwt"))
    }

    @Test fun credentialsRoundTrip() {
        for (c in listOf(Credentials.ApiKey("abc123"), Credentials.Password("u", "p:ä \"x\""))) {
            assertEquals(c, Credentials.decode(Credentials.encode(c)))
        }
        // Так хранила ключ версия 0.1.
        assertEquals(Credentials.ApiKey("legacykey"), Credentials.decode("legacykey".toByteArray()))
        assertFalse(Credentials.Password("u", "secret").toString().contains("secret"))
    }
}
