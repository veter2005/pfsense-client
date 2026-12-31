package cc.vmukha.pfsense

import cc.vmukha.pfsense.data.pfrest.PfRestActions
import cc.vmukha.pfsense.data.pfrest.PfRestBackend
import cc.vmukha.pfsense.data.pfrest.PfRestClient
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

const val TEST_KEY = "test-key"

fun json(body: String, code: Int = 200): MockResponse =
    MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()

/** Клиент приложения, который дополнительно доверяет сертификату тестового сервера. */
fun testClient(): OkHttpClient {
    val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    return PfRestClient.okHttp(TEST_KEY).newBuilder()
        .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
}

fun withServer(client: OkHttpClient = testClient(), block: (MockWebServer, PfRestBackend) -> Unit) {
    MockWebServer().use { server ->
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.start()
        block(server, PfRestBackend(PfRestClient.api(server.url("/"), client)))
    }
}

/** Клиент действий приложения с доверием к тестовому сертификату. */
fun actionsTestClient(): OkHttpClient {
    val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    return PfRestClient.actionsOkHttp(TEST_KEY).newBuilder()
        .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
}

fun withActions(block: (MockWebServer, PfRestActions) -> Unit) {
    MockWebServer().use { server ->
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.start()
        block(server, PfRestActions(PfRestClient.actionsApi(server.url("/"), actionsTestClient()), applyPollMillis = 0, applyPolls = 3))
    }
}
