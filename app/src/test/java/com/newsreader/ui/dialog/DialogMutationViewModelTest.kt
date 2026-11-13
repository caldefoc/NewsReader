package com.newsreader.ui.dialog

import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class DialogMutationViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var application: NewsReaderApplication
    private lateinit var repository: NewsRepository
    private lateinit var viewModel: DialogMutationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        application = mockk()
        repository = mockk()
        every { application.repository } returns repository
        viewModel = DialogMutationViewModel(application)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun addCategoryReusesOnlyTheSameRequestUntilItIsConsumed() = runTest(dispatcher) {
        val requestId = UUID.randomUUID()
        val insertGate = CompletableDeferred<Long>()
        coEvery { repository.insertCategoryForAddRequest(any()) } coAnswers { insertGate.await() }

        val first = viewModel.addCategory(requestId, "First name")
        val duplicate = viewModel.addCategory(requestId, "Duplicate retry")
        assertSame(first, duplicate)
        runCurrent()
        insertGate.complete(41L)

        assertEquals(41L, first.await())
        assertEquals(41L, duplicate.await())
        coVerify(exactly = 1) {
            repository.insertCategoryForAddRequest(
                Category(name = "First name", addRequestId = requestId.toString())
            )
        }

        viewModel.clearOperation(requestId)
        val nextRequestId = UUID.randomUUID()
        coEvery {
            repository.insertCategoryForAddRequest(
                Category(name = "Next category", addRequestId = nextRequestId.toString())
            )
        } returns 42L
        assertEquals(42L, viewModel.addCategory(nextRequestId, "Next category").await())
    }

    @Test
    fun cancelThenReopenNeverConsumesTheCancelledOperation() = runTest(dispatcher) {
        val cancelledRequestId = UUID.randomUUID()
        val newRequestId = UUID.randomUUID()
        val insertGate = CompletableDeferred<Long>()
        coEvery {
            repository.insertCategoryForAddRequest(
                Category(name = "Cancelled", addRequestId = cancelledRequestId.toString())
            )
        } coAnswers { insertGate.await() }
        coEvery {
            repository.insertCategoryForAddRequest(
                Category(name = "New dialog", addRequestId = newRequestId.toString())
            )
        } returns 42L

        val cancelled = viewModel.addCategory(cancelledRequestId, "Cancelled")
        runCurrent()
        viewModel.cancelOperation(cancelledRequestId)
        val reopened = viewModel.addCategory(newRequestId, "New dialog")

        assertNotSame(cancelled, reopened)
        assertTrue(cancelled.isCancelled)
        assertEquals(42L, reopened.await())
        coVerify(exactly = 1) {
            repository.insertCategoryForAddRequest(
                Category(name = "New dialog", addRequestId = newRequestId.toString())
            )
        }
    }

    @Test
    fun feedUpdateContinuesAfterCallerIsCancelled() = runTest(dispatcher) {
        val requestId = UUID.randomUUID()
        val updateGate = CompletableDeferred<Unit>()
        val feed = Feed(id = 7L, name = "Edited", url = "https://example.com/feed.xml")
        coEvery { repository.updateFeed(feed) } coAnswers { updateGate.await() }

        val update = viewModel.updateFeed(requestId, feed)
        val observer = launch { update.await() }
        runCurrent()
        observer.cancel()
        updateGate.complete(Unit)

        update.await()
        coVerify(exactly = 1) { repository.updateFeed(feed) }
    }

    @Test
    fun deletesAndCategoryUpdatesUseCurrentRepositoryEntities() = runTest(dispatcher) {
        val category = Category(id = 3L, name = "Updated category")
        val storedFeed = Feed(id = 9L, name = "Stored", url = "https://example.com/feed.xml")
        coEvery { repository.updateCategory(category) } just Runs
        coEvery { repository.getFeedById(storedFeed.id) } returns storedFeed
        coEvery { repository.deleteFeed(storedFeed) } just Runs

        viewModel.updateCategory(UUID.randomUUID(), category).await()
        viewModel.deleteFeed(UUID.randomUUID(), storedFeed.id).await()

        coVerify(exactly = 1) { repository.updateCategory(category) }
        coVerify(exactly = 1) { repository.deleteFeed(storedFeed) }
    }
}
