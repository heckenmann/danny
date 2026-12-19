/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.update

import de.heckenmann.danny.agent.provider.ServerTrustManagerProvider
import org.junit.jupiter.api.Test
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import kotlin.test.assertTrue

class GitHubReleaseClientTlsTest {
    @Test
    fun `release metadata and artifact client uses server trust manager`() {
        var requested = false
        val provider =
            ServerTrustManagerProvider {
                requested = true
                testTrustManager()
            }

        GitHubReleaseHttpClient(serverTrustManagerProvider = provider)

        assertTrue(requested)
    }

    private fun testTrustManager() =
        object : X509TrustManager {
            override fun checkClientTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
            ) = Unit

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
            ) = Unit

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
}
