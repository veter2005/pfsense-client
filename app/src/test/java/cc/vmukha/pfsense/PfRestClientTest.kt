package cc.vmukha.pfsense

import cc.vmukha.pfsense.data.pfrest.PfRestClient
import cc.vmukha.pfsense.domain.BackendException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.Dns
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class PfRestClientTest {
    private inline fun <reified E : Throwable> failure(crossinline block: suspend () -> Unit): E =
        assertThrows(E::class.java) { runBlocking { block() } }

    @Test fun keyIsSentInHeaderOnly() = withServer { server, backend ->
        server.enqueue(json("""{"data":{"version":"2.9.2-RELEASE"}}"""))
        assertEquals("2.9.2-RELEASE", runBlocking { backend.version() })
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals(TEST_KEY, r.headers["X-API-Key"])
        assertEquals("/api/v2/system/version", r.target)
    }

    @Test fun nonGetRequestsAreBlocked() = withServer { server, _ ->
        val client = testClient()
        for (method in listOf("POST", "PATCH", "PUT", "DELETE")) {
            val request = Request.Builder().url(server.url("/api/v2/firewall/rule")).method(method, "{}".toRequestBody()).build()
            assertThrows(IOException::class.java) { client.newCall(request).execute() }
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun stopsAfterFirst401() = withServer { server, backend ->
        server.enqueue(json("""{"response_id":"AUTH_AUTHENTICATION_FAILED"}""", 401))
        failure<BackendException.Unauthorized> { backend.version() }
        failure<BackendException.Unauthorized> { backend.system() }
        assertEquals(1, server.requestCount)
    }

    @Test fun redirectIsNotFollowed() = withServer { server, backend ->
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", server.url("/other")).build())
        failure<BackendException.Server> { backend.version() }
        assertEquals(1, server.requestCount)
    }

    @Test fun untrustedCertificateIsRejected() = withServer(PfRestClient.okHttp(TEST_KEY)) { server, backend ->
        val e = failure<BackendException.Network> { backend.version() }
        assertTrue(e.message!!, "сертификат" in e.message!!)
        assertEquals(0, server.requestCount)
    }

    @Test fun certificateErrorIsReportedWhenAnotherAddressIsDown() {
        // 127.0.0.2 никто не слушает: так ведёт себя имя с недоступным IPv6 и рабочим IPv4.
        val dns = Dns { listOf("127.0.0.2", "127.0.0.1").map(InetAddress::getByName) }
        withServer(PfRestClient.okHttp(TEST_KEY).newBuilder().dns(dns).build()) { server, backend ->
            val e = failure<BackendException.Network> { backend.version() }
            assertTrue(e.message!!, "сертификат" in e.message!!)
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun apiErrorsAreMapped() = withServer { server, backend ->
        server.enqueue(json("""{"response_id":"DISPATCHER_MISSING_REQUIRED_PACKAGE"}""", 424))
        failure<BackendException.MissingPackage> { backend.wireGuardTunnels() }
        server.enqueue(json("""{"response_id":"SOME_ACL_ERROR"}""", 403))
        assertNull(failure<BackendException.Forbidden> { backend.rules() }.privilege)
        server.enqueue(MockResponse.Builder().code(404).body("<html>").build())
        failure<BackendException.NotFound> { backend.rules() }
        server.enqueue(json("""{"message":"boom"}""", 500))
        assertTrue("boom" in failure<BackendException.Server> { backend.rules() }.message!!)
        server.enqueue(MockResponse.Builder().body("<html>login</html>").build())
        failure<BackendException.Server> { backend.rules() }
    }

    @Test fun urlIsNormalizedAndHttpsOnly() {
        fun n(s: String) = PfRestClient.normalizeUrl(s)?.toString()
        assertEquals("https://pfsense.example.com/", n(" pfsense.example.com "))
        assertEquals("https://pfsense.example.com:8443/", n("https://pfsense.example.com:8443/api/v2?x=1#y"))
        assertEquals("https://[2001:db8::1]/", n("[2001:db8::1]"))
        for (bad in listOf("", "http://pfsense.example.com", "ftp://pfsense.example.com", "https://u:p@pfsense.example.com", "https://"))
            assertNull(bad, n(bad))
    }

    @Test fun interfaceStateComesFromConfig() = withServer { server, backend ->
        // status/interfaces в pfREST 2.11.2 всегда отдаёт enable=false.
        server.enqueue(json("""{"data":[{"name":"wan","enable":false,"status":"up"},{"name":"opt1","enable":false,"status":"down"}]}"""))
        server.enqueue(json("""{"data":[{"id":"wan","enable":true},{"id":"opt1","enable":false}]}"""))
        val list = runBlocking { backend.interfaces() }
        assertEquals(listOf(true, false), list.map { it.enabled })
        assertEquals(cc.vmukha.pfsense.domain.Health.OK, list[0].health)
    }

    @Test fun interfaceStateUnknownWithoutConfigPrivilege() = withServer { server, backend ->
        server.enqueue(json("""{"data":[{"name":"wan","enable":false,"status":"up"}]}"""))
        server.enqueue(json("""{"response_id":"AUTH_AUTHORIZATION_FAILED"}""", 403))
        val list = runBlocking { backend.interfaces() }
        assertNull(list.single().enabled)
        assertEquals(cc.vmukha.pfsense.domain.Health.OK, list.single().health)
    }
}
