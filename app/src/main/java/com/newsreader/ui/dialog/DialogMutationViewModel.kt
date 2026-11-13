package com.newsreader.ui.dialog

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.UUID

class DialogMutationViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as NewsReaderApplication).repository
    private val operations = mutableMapOf<UUID, Deferred<*>>()

    fun addCategory(operationId: UUID, name: String): Deferred<Long> = operation(operationId) {
        repository.insertCategoryForAddRequest(
            Category(name = name, addRequestId = operationId.toString())
        )
    }

    fun updateCategory(operationId: UUID, category: Category): Deferred<Unit> = operation(operationId) {
        repository.updateCategory(category)
    }

    fun deleteCategory(operationId: UUID, categoryId: Long): Deferred<Unit> = operation(operationId) {
        repository.getCategoryById(categoryId)?.let { repository.deleteCategory(it) }
    }

    fun updateFeed(operationId: UUID, feed: Feed): Deferred<Unit> = operation(operationId) {
        repository.updateFeed(feed)
    }

    fun deleteFeed(operationId: UUID, feedId: Long): Deferred<Unit> = operation(operationId) {
        repository.getFeedById(feedId)?.let { repository.deleteFeed(it) }
    }

    fun clearOperation(operationId: UUID) {
        if (operations[operationId]?.isCompleted == true) {
            operations.remove(operationId)
        }
    }

    fun cancelOperation(operationId: UUID) {
        operations.remove(operationId)?.cancel()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> operation(operationId: UUID, block: suspend () -> T): Deferred<T> {
        operations[operationId]?.let { return it as Deferred<T> }
        return viewModelScope.async { block() }.also { operations[operationId] = it }
    }

    companion object {
        const val ADD_CATEGORY = "add_category"
        const val UPDATE_CATEGORY = "update_category"
        const val DELETE_CATEGORY = "delete_category"
        const val UPDATE_FEED = "update_feed"
        const val DELETE_FEED = "delete_feed"
    }
}
