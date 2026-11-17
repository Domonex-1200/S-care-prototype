package com.scare.app.data

import com.scare.app.data.remote.backendUri
import org.junit.Assert.*
import org.junit.Test

class BackendUrlPolicyTest {
    @Test fun `local http requires explicit debug graph opt in`() {
        listOf("10.0.2.2", "127.0.0.1", "localhost").forEach { host ->
            assertThrows(IllegalArgumentException::class.java) { backendUri("http://$host:8080") }
            assertEquals(host, backendUri("http://$host:8080", true).host)
        }
    }
    @Test fun `debug opt in does not allow external cleartext or url credentials`() {
        listOf("http://example.com", "http://192.168.0.10", "http://10.0.2.2.example.com",
            "http://user:pass@127.0.0.1", "http://127.0.0.1/path", "http://127.0.0.1?secret=1").forEach {
            assertThrows(IllegalArgumentException::class.java) { backendUri(it, true) }
        }
        assertEquals("https", backendUri("https://example.com").scheme)
    }
}
