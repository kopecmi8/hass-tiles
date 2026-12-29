package io.github.kopecmi8.hasstiles

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.isActive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app of a test ends with it. One that kept running would react to what later tests do, and an
 * exception there (WorkManager not set up, for one) fails whichever Compose test comes next.
 */
@RunWith(AndroidJUnit4::class)
class HassTilesAppTest {

    private val app = ApplicationProvider.getApplicationContext<HassTilesApp>()

    // Two of the same: whichever runs second sees the app of the first.
    @Test
    fun `the app of the test before no longer runs`() = previousEnded()

    @Test
    fun `nor does it the other way round`() = previousEnded()

    private fun previousEnded() {
        assertTrue(app.appScope.isActive)
        previous?.let { assertFalse(it.appScope.isActive) }
        previous = app
    }

    private companion object {
        var previous: HassTilesApp? = null
    }
}
