package com.example.data

import org.json.JSONObject

/** The exact text and identities bound to a single captured signature. */
internal data class SignedConsentArchive(
    val documentId: String,
    val patientSyncId: String,
    val patientName: String,
    val templateId: String,
    val templateVersion: Int,
    val title: String,
    val text: String,
    val signerName: String,
    val signerNationalId: String,
    val signerFatherName: String,
    val signerRole: String,
    val formCreatedAt: Long,
    val signedAt: Long,
    val signatureSha256: String
) {
    fun encode(): String = JSONObject()
        .put("schema", 1)
        .put("documentId", documentId)
        .put("patientSyncId", patientSyncId)
        .put("patientName", patientName)
        .put("templateId", templateId)
        .put("templateVersion", templateVersion)
        .put("title", title)
        .put("text", text)
        .put("signerName", signerName)
        .put("signerNationalId", signerNationalId)
        .put("signerFatherName", signerFatherName)
        .put("signerRole", signerRole)
        .put("formCreatedAt", formCreatedAt)
        .put("signedAt", signedAt)
        .put("signatureSha256", signatureSha256)
        .toString()

    companion object {
        const val DOCUMENT_TYPE = "SIGNED_CONSENT"
        const val TEMPLATE_VERSION = 1

        fun decode(notes: String): SignedConsentArchive? = try {
            val value = JSONObject(notes)
            require(value.getInt("schema") == 1)
            SignedConsentArchive(
                documentId = value.getString("documentId"),
                patientSyncId = value.getString("patientSyncId"),
                patientName = value.getString("patientName"),
                templateId = value.getString("templateId"),
                templateVersion = value.getInt("templateVersion"),
                title = value.getString("title"),
                text = value.getString("text"),
                signerName = value.getString("signerName"),
                signerNationalId = value.getString("signerNationalId"),
                signerFatherName = value.getString("signerFatherName"),
                signerRole = value.getString("signerRole"),
                formCreatedAt = value.getLong("formCreatedAt"),
                signedAt = value.getLong("signedAt"),
                signatureSha256 = value.getString("signatureSha256")
            )
        } catch (_: org.json.JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
