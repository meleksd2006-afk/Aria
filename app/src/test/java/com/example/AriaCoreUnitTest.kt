package com.example

import com.example.domain.model.Risk
import com.example.domain.policy.CommandPolicy
import com.example.network.SseReader
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test

class AriaCoreUnitTest {

    private val policy = CommandPolicy()

    @Test
    fun commandPolicy_readOnlyCommands() {
        assertEquals(Risk.READ_ONLY, policy.classify("getprop ro.build.version.release"))
        assertEquals(Risk.READ_ONLY, policy.classify("pm list packages -3"))
        assertEquals(Risk.READ_ONLY, policy.classify("ls -la /sdcard | grep -i aria"))
        assertEquals(Risk.READ_ONLY, policy.classify("dumpsys battery"))
        assertEquals(Risk.READ_ONLY, policy.classify("mount"))
        assertEquals(Risk.READ_ONLY, policy.classify("setprop"))
    }

    @Test
    fun commandPolicy_mutatingCommandsFixed() {
        // Previously wrongly classified as READ_ONLY in the PDF
        assertEquals(Risk.MUTATING, policy.classify("setprop persist.sys.test 1"))
        assertEquals(Risk.MUTATING, policy.classify("mount -o ro /dev/block/sda1 /mnt"))
        assertEquals(Risk.MUTATING, policy.classify("sed -i 's/a/b/g' /sdcard/test.txt"))
        assertEquals(Risk.MUTATING, policy.classify("echo hello > /sdcard/out.txt"))
        assertEquals(Risk.MUTATING, policy.classify("sh -c \"ls /sdcard\""))
    }

    @Test
    fun commandPolicy_destructiveCommands() {
        assertEquals(Risk.DESTRUCTIVE, policy.classify("rm -rf /sdcard/tmp"))
        assertEquals(Risk.DESTRUCTIVE, policy.classify("rm -fr /data/local/tmp/x"))
        assertEquals(Risk.DESTRUCTIVE, policy.classify("sh -c \"rm -rf /data/test\""))
        assertEquals(Risk.DESTRUCTIVE, policy.classify("pm uninstall com.example.foo"))
        assertEquals(Risk.DESTRUCTIVE, policy.classify("reboot"))
    }

    @Test
    fun sseReader_parsesSuspendEventsAndDone() = runTest {
        val raw = """
            : keep-alive

            data: {"a":1}

            data: {"b":2}
            data: continued

            data: [DONE]
            data: {"ignored":true}
        """.trimIndent() + "\n\n"
        val buffer = Buffer().writeUtf8(raw)
        val events = mutableListOf<String>()

        SseReader(buffer).forEachEvent { payload ->
            events.add(payload)
            true
        }

        assertEquals(listOf("""{"a":1}""", "{\"b\":2}\ncontinued"), events)
    }
}
