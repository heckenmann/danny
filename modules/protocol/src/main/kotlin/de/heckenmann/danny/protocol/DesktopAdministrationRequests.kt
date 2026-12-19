/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Arguments of an explicit import of one public CA certificate. */
@Serializable
data class DesktopImportCaRequest(
    /** Local trust-store alias under which to record the certificate. */
    val alias: String,
    /** PEM text containing one public CA certificate. */
    val pem: String,
)

/** Arguments of an explicit removal, guarded by its reviewed fingerprint. */
@Serializable
data class DesktopRemoveCertificateRequest(
    /** Alias of the stored certificate to remove. */
    val alias: String,
    /** Reviewed SHA-256 fingerprint required to identify the certificate being removed. */
    val sha256: String,
)

/** Arguments of an explicit import from a reviewed endpoint. */
@Serializable
data class DesktopImportEndpointRequest(
    /** Base URL of the endpoint whose certificate chain was reviewed. */
    val baseUrl: String,
    /** Fingerprints of the certificates shown in the review. */
    val reviewedFingerprints: List<String>,
    /** Subset of reviewed certificates explicitly selected for import. */
    val selectedFingerprints: Set<String>,
)
