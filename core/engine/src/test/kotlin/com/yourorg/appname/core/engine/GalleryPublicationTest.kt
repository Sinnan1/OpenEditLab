package com.yourorg.appname.core.engine

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryPublicationTest {
    @Test
    fun insertFailureBecomesAnExportFailure() = runTest {
        val result = publishSafely<String> { throw SecurityException("insert denied") }
        assertNull(result)
    }

    @Test
    fun cancellationRollsBackPendingEntryWithoutReportingSuccess() = runTest {
        var deleted = false
        var completed = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            publishSafely<String> { rollback ->
                rollback { deleted = true }
                awaitCancellation()
            }
            completed = true
        }
        job.cancelAndJoin()
        assertTrue(deleted)
        assertFalse(completed)
    }

    @Test
    fun failedFinalizationDeletesEntry() = runTest {
        var deleted = false
        val result = publishSafely<String> { rollback ->
            rollback { deleted = true }
            error("failed to clear IS_PENDING")
        }
        assertNull(result)
        assertTrue(deleted)
    }
}
