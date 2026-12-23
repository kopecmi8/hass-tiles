package io.github.kopecmi8.hasstiles.ha

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class HaEndpointRetryTest {

    /** Runs [HaEndpoint.callWith] with a block that fails with [failures] in turn, then answers. */
    private class Run(private val failures: List<IOException>, private val idempotent: Boolean) {
        val sent = mutableListOf<String>()
        var invalidated = 0
        /** The first lookup finds home, later ones (after it stopped answering) the remote address. */
        private var lookups = 0
        private suspend fun resolve() = if (lookups++ == 0) "http://home" else "https://remote"

        fun go(): Result<String> = runBlocking {
            runCatching {
                HaEndpoint.callWith(::resolve, { invalidated++ }, idempotent) { base ->
                    sent += base
                    failures.getOrNull(sent.size - 1)?.let { throw it }
                    "ok from $base"
                }
            }
        }
    }

    @Test
    fun `a service call that timed out is not sent again`() {
        val run = Run(listOf(SocketTimeoutException("timeout")), idempotent = false)
        val result = run.go()
        assertTrue(result.exceptionOrNull() is SocketTimeoutException)
        assertEquals(listOf("http://home"), run.sent)
        // The address is still chosen again for the next call.
        assertEquals(1, run.invalidated)
    }

    @Test
    fun `a service call whose connection was reset is not sent again`() {
        val run = Run(listOf(SocketException("Connection reset")), idempotent = false)
        assertTrue(run.go().isFailure)
        assertEquals(1, run.sent.size)
    }

    @Test
    fun `a service call that never connected goes to the next address`() {
        val run = Run(listOf(ConnectException("refused")), idempotent = false)
        assertEquals("ok from https://remote", run.go().getOrThrow())
        assertEquals(listOf("http://home", "https://remote"), run.sent)
        assertEquals(1, run.invalidated)
    }

    @Test
    fun `a service call the address redirected goes to the next address`() {
        val run = Run(listOf(HaException.Redirected("http://home", "https://home")), idempotent = false)
        assertEquals("ok from https://remote", run.go().getOrThrow())
        assertEquals(1, run.invalidated)
    }

    @Test
    fun `a read that timed out is tried once more`() {
        val run = Run(listOf(SocketTimeoutException("timeout")), idempotent = true)
        assertEquals("ok from https://remote", run.go().getOrThrow())
        assertEquals(2, run.sent.size)
    }

    @Test
    fun `a second failure is not retried again`() {
        val run = Run(listOf(ConnectException("refused"), ConnectException("refused")), idempotent = true)
        assertTrue(run.go().exceptionOrNull() is ConnectException)
        assertEquals(2, run.sent.size)
    }

    @Test
    fun `Home Assistant's own answers are never retried and keep the address`() {
        listOf(HaException.Unauthorized(), HaException.Http(500)).forEach { e ->
            val run = Run(listOf(e), idempotent = true)
            val result = run.go()
            if (result.exceptionOrNull() !== e) fail("expected $e, got $result")
            assertEquals(1, run.sent.size)
            assertEquals(0, run.invalidated)
        }
    }

    @Test
    fun `an error of the proxy isn't retried, but the address is probed again next time`() {
        val run = Run(listOf(HaException.Http(502)), idempotent = true)
        assertTrue(run.go().exceptionOrNull() is HaException.Http)
        assertEquals(1, run.sent.size)
        assertEquals(1, run.invalidated)
    }

    @Test
    fun `which failures may be retried`() {
        assertTrue(HaEndpoint.mayRetry(SocketTimeoutException(), idempotent = true))
        assertTrue(HaEndpoint.mayRetry(ConnectException(), idempotent = false))
        assertTrue(HaEndpoint.mayRetry(UnknownHostException(), idempotent = false))
        assertTrue(HaEndpoint.mayRetry(NoRouteToHostException(), idempotent = false))
        assertFalse(HaEndpoint.mayRetry(SocketTimeoutException(), idempotent = false))
        assertFalse(HaEndpoint.mayRetry(IOException("unexpected end of stream"), idempotent = false))
        assertFalse(HaEndpoint.mayRetry(HaException.Unauthorized(), idempotent = true))
        assertFalse(HaEndpoint.mayRetry(HaException.Http(502), idempotent = true))
    }

    @Test
    fun `a refused connection after an earlier attempt broke may have been sent`() {
        // OkHttp's own second attempt failing to connect, after the first one broke mid-call.
        val retried = ConnectException("refused").apply { addSuppressed(SocketException("Connection reset")) }
        assertFalse(HaEndpoint.mayRetry(retried, idempotent = false))
        assertTrue(HaEndpoint.mayRetry(retried, idempotent = true))
        // Every address of a host refused: nothing was sent.
        val allRefused = ConnectException("refused").apply { addSuppressed(ConnectException("refused")) }
        assertTrue(HaEndpoint.mayRetry(allRefused, idempotent = false))
    }
}
