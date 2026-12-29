package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DiagnosticRedactionTest {
    @Test
    fun pairingDiagnosticsHideTheFingerprintAndCodes() {
        val key = KeyFingerprint("aa".repeat(32))
        val token = PairingToken("db".repeat(16))
        val code = MatchingCode("073591")
        val invitation = PairingInvitation(listOf(PeerAddress("192.168.1.5", 48620)), key, token)

        val diagnostic = "$key $invitation $code"
        for (secret in listOf(key.hex, token.hex, code.digits)) {
            assertFalse(diagnostic.contains(secret), "A pairing identifier was exposed")
        }
        assertEquals(invitation, PairingInvitation.fromQrText(invitation.toQrText()))
    }

    @Test
    fun transferDiagnosticsHideLocalReferences() {
        val key = KeyFingerprint("ac".repeat(32))
        val path = "/local/private/source/report.txt"
        val uri = "content://example.provider/private/document"
        val folder = "/local/private/downloads"
        val id = "local-test-checkpoint"
        val first = TransferEntry(FileOffer(SafeFileName.from("report.txt"), 7), source = path)
        val second = first.copy(source = uri)
        val batch = UnfinishedTransfer(id, key, false, 0, listOf(first, second), folder)

        val diagnostic = "$first $second $batch"
        for (privateValue in listOf(path, uri, folder, id, key.hex)) {
            assertFalse(diagnostic.contains(privateValue), "A local transfer reference was exposed")
        }
        assertEquals(path, batch.files.first().source)
        assertEquals(folder, batch.customFolder)
    }
}
