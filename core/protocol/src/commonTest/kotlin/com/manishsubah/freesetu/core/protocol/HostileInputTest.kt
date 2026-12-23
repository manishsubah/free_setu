package com.manishsubah.freesetu.core.protocol

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Everything here comes from a device that is broken, or wants to break us. */
class HostileInputTest {

    @Test
    fun aLengthOverTheLimitIsRefusedBeforeAnythingIsRead() {
        FrameType.entries.forEach { type ->
            assertEquals(type.maxLength, FrameHeader.read(rawHeader(type.code, type.maxLength)).length)
            listOf(type.maxLength + 1, Int.MAX_VALUE, -1, Int.MIN_VALUE, 0).forEach { length ->
                assertRefused("$type with length $length") { FrameHeader.read(rawHeader(type.code, length)) }
            }
        }
    }

    @Test
    fun unknownTypesAreRefused() {
        val known = FrameType.entries.map { it.code }
        (0..255).filter { it !in known }.forEach { code ->
            assertRefused("type $code") { FrameHeader.read(rawHeader(code, length = 2)) }
        }
    }

    @Test
    fun aHeaderThatIsCutOffIsRefused() {
        repeat(FrameHeader.SIZE) { size -> assertRefused("$size bytes") { FrameHeader.read(ByteArray(size) { 1 }) } }
    }

    @Test
    fun aMessageThatIsCutOffIsRefused() {
        val frame = MessageCodec.encode(FileStart(7))
        (FrameHeader.SIZE until frame.size).forEach { size ->
            assertRefused("$size bytes") { decodeFrame(frame.copyOf(size)) }
        }
    }

    @Test
    fun aMessageLongerThanAnnouncedIsRefused() {
        // The extra space is correct JSON, so only the length can give it away.
        assertRefused("one byte extra") { decodeFrame(MessageCodec.encode(FileStart(7)) + ' '.code.toByte()) }
    }

    @Test
    fun offersWithImpossibleFilesAreRefused() {
        val file = """{"name":"a","size":1}"""
        mapOf(
            "no files" to "",
            "too many files" to List(Offer.MAX_FILES + 1) { file }.joinToString(","),
            "negative size" to """{"name":"a","size":-1}""",
            "size over the limit of Long" to """{"name":"a","size":9223372036854775808}""",
            "total over the limit of Long" to """{"name":"a","size":${Long.MAX_VALUE}},$file""",
            "fraction" to """{"name":"a","size":1.5}""",
            "missing size" to """{"name":"a"}""",
            "missing name" to """{"size":1}""",
            "null name" to """{"name":null,"size":1}""",
            "unknown field" to """{"name":"a","size":1,"path":"/etc"}""",
            "name too long" to """{"name":"${"a".repeat(MessageCodec.MAX_NAME_BYTES + 1)}","size":1}""",
        ).forEach { (case, files) ->
            assertRefused(case) { decodeFrame(rawFrame(FrameType.Offer, """{"files":[$files]}""")) }
        }
    }

    @Test
    fun wrongValuesAreRefused() {
        listOf(
            FrameType.Answer to """{"decision":"maybe"}""",
            FrameType.FileStart to """{"index":-1}""",
            FrameType.FileStart to """{"index":${Offer.MAX_FILES}}""",
            FrameType.FileEnd to """{"sha256":"${"a".repeat(63)}"}""",
            FrameType.FileEnd to """{"sha256":"${"G".repeat(64)}"}""",
            FrameType.FileResult to """{}""",
            FrameType.Complete to """{"extra":1}""",
            FrameType.Cancel to "",
            FrameType.Cancel to "{}{}",
        ).forEach { (type, json) -> assertRefused("$type $json") { decodeFrame(rawFrame(type, json)) } }
    }

    @Test
    fun textThatIsNotUtf8IsRefused() {
        val json = """{"files":[{"name":"?","size":1}]}""".encodeToByteArray()
        json[json.indexOf('?'.code.toByte())] = 0xFF.toByte()
        assertRefused("invalid UTF-8") { decodeFrame(rawFrame(FrameType.Offer.code, json)) }
    }

    @Test
    fun deeplyNestedJsonDoesNotCrash() {
        FrameType.entries.filter { it != FrameType.FileData }.forEach { type ->
            assertRefused("$type") { decodeFrame(rawFrame(type, "[".repeat(type.maxLength))) }
            assertRefused("$type") { decodeFrame(rawFrame(type, """{"a":""".repeat(type.maxLength / 5))) }
        }
    }

    @Test
    fun fileDataIsNeverReadAsAMessage() {
        assertRefused("file data") { decodeFrame(rawFrame(FrameType.FileData, "{}")) }
    }

    @Test
    fun aDangerousNameIsCleanedWhileReading() {
        val offer = decodeFrame(rawFrame(FrameType.Offer, """{"files":[{"name":"../../.ssh/keys","size":1}]}""")) as Offer
        val name = offer.files.single().name.value
        assertFalse('/' in name || name.startsWith("."), name)
    }

    @Test
    fun theErrorNeverQuotesReceivedData() {
        val error = assertFailsWith<ProtocolException> {
            decodeFrame(rawFrame(FrameType.Answer, """{"decision":"my-secret.pdf"}"""))
        }
        assertFalse("my-secret" in error.stackTraceToString())
    }

    /** The seed is fixed, so a failure can be repeated. */
    @Test
    fun randomBytesNeverCauseAnotherError() {
        val random = Random(seed = 1)
        val correct = listOf(
            """{"files":[{"name":"a.txt","size":5},{"name":"b","size":0}]}""",
            """{"decision":"accepted"}""",
            """{"index":7}""",
        ).map { it.encodeToByteArray() }

        repeat(20_000) {
            val payload = if (random.nextBoolean()) {
                random.nextBytes(random.nextInt(1, 200))
            } else {
                correct.random(random).copyOf().also { bytes ->
                    repeat(random.nextInt(1, 4)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
                }
            }
            try {
                decodeFrame(rawFrame(random.nextInt(0, 11), payload))
            } catch (_: ProtocolException) {
                // The only error that the network code has to handle.
            }
        }
    }

    private fun assertRefused(case: String, block: () -> Unit) {
        assertFailsWith<ProtocolException>(case) { block() }
    }
}
