/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Maximum size of one public PEM certificate accepted by the managed trust store. */
const val MAX_TRUST_CERTIFICATE_PEM_BYTES = 128 * 1024

private const val CERTIFICATE_BEGIN = "-----BEGIN CERTIFICATE-----"
private const val CERTIFICATE_END = "-----END CERTIFICATE-----"

/** Checks the envelope before transferring a file. Only the server validates X.509 and CA constraints. */
fun isSinglePublicCertificatePem(input: String): Boolean {
    if (input.length > MAX_TRUST_CERTIFICATE_PEM_BYTES || input.any { it.code !in 0x20..0x7e && it !in "\r\n\t" }) return false
    val pem = input.trim()
    return pem.startsWith(CERTIFICATE_BEGIN) &&
        pem.endsWith(CERTIFICATE_END) &&
        '-' !in pem.removePrefix(CERTIFICATE_BEGIN).removeSuffix(CERTIFICATE_END)
}

/** Public identity of a certificate stored on the connected Danny server. */
@Serializable
data class TrustedCertificate(
    /** Identifier used to look up this certificate in the managed trust store. */
    val alias: String,
    /** Distinguished name of the certificate subject. */
    val subject: String,
    /** Distinguished name of the certificate issuer. */
    val issuer: String,
    /** Beginning of the certificate's validity period. */
    val notBefore: String,
    /** End of the certificate's validity period. */
    val notAfter: String,
    /** SHA-256 fingerprint of the public certificate. */
    val sha256: String,
    /** Endpoint associated with the certificate, when one is known. */
    val endpoint: String? = null,
)

/** Role of a public certificate in a provider's presented TLS chain. */
enum class PresentedCertificateKind {
    SERVER,
    INTERMEDIATE_CA,
    ROOT_CA,
}

/** Certificate metadata for explicit trust review. */
@Serializable
data class PresentedCertificate(
    /** Public certificate metadata shown during the review. */
    val certificate: TrustedCertificate,
    /** Role of this certificate in the presented TLS chain. */
    val kind: PresentedCertificateKind,
    /** Whether the review permits selecting this certificate for import. */
    val canImport: Boolean,
)

/** Public certificates presented by the named HTTPS endpoint. */
@Serializable
data class PresentedCertificateChain(
    /** HTTPS endpoint from which the public chain was read. */
    val endpoint: String,
    /** Public certificates returned for the explicit trust review. */
    val certificates: List<PresentedCertificate>,
)

/** Administrative access to the connected server's additive certificate trust store. */
interface CertificateTrustPort {
    /** Lists public metadata for the managed trust anchors. */
    fun list(): List<TrustedCertificate>

    /** Imports one public X.509 CA certificate encoded as PEM. */
    fun importCa(
        alias: String,
        pem: String,
    ): TrustedCertificate

    /** Exports the public PEM for a managed trust alias, if present. */
    fun exportCertificate(alias: String): String?

    /** Removes the confirmed certificate only if its fingerprint still matches. */
    fun removeCertificate(
        alias: String,
        sha256: String,
    ): Boolean

    /** Reads the public chain without sending provider credentials. */
    fun reviewEndpoint(baseUrl: String): PresentedCertificateChain

    /** Imports the selected entries only while the endpoint still presents the reviewed chain. */
    fun importEndpointCertificates(
        baseUrl: String,
        reviewedFingerprints: List<String>,
        selectedFingerprints: Set<String>,
    )
}
