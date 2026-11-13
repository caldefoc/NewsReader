package com.newsreader.ui.dialog

import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.Runs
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
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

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
    fun addCategoryReusesOperationUntilCurrentDialogConsumesIt() = runTest(dispatcher) {
        val insertGate = CompletableDeferred<Long>()
        coEvery { repository.insertCategory(any()) } coAnswers { insertGate.await() }

        val first = viewModel.addCategory("First name")
        val duplicate = viewModel.addCategory("Duplicate retry")
        assertSame(first, duplicate)
        runCurrent()
        insertGate.complete(41L)

        assertEquals(41L, first.await())
        assertEquals(41L, duplicate.await())
        coVerify(exactly = 1) { repository.insertCategory(Category(name = "First name")) }

        viewModel.clearOperation(DialogMutationViewModel.ADD_CATEGORY)
        coEvery { repository.insertCategory(Category(name = "Next category")) } returns 42L
        assertEquals(42L, viewModel.addCategory("Next category").await())
    }

    @Test
    fun feedUpdateContinuesAfterCallerIsCancelled() = runTest(dispatcher) {
        val updateGate = CompletableDeferred<Unit>()
        val feed = Feed(id = 7L, name = "Edited", url = "https://example.com/feed.xml")
        coEvery { repository.updateFeed(feed) } coAnswers { updateGate.await() }

        val update = viewModel.updateFeed(feed)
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

        viewModel.updateCategory(category).await()
        viewModel.deleteFeed(storedFeed.id).await()

        coVerify(exactly = 1) { repository.updateCategory(category) }
        coVerify(exactly = 1) { repository.deleteFeed(storedFeed) }
    }
}
