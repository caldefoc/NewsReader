package com.newsreader.ui.dialog

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

class DialogMutationViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as NewsReaderApplication).repository
    private val operations = mutableMapOf<String, Deferred<*>>()

    fun addCategory(name: String): Deferred<Long> = operation(ADD_CATEGORY) {
        repository.insertCategory(Category(name = name))
    }

    fun updateCategory(category: Category): Deferred<Unit> = operation(UPDATE_CATEGORY) {
        repository.updateCategory(category)
    }

    fun deleteCategory(categoryId: Long): Deferred<Unit> = operation(DELETE_CATEGORY) {
        repository.getCategoryById(categoryId)?.let { repository.deleteCategory(it) }
    }

    fun updateFeed(feed: Feed): Deferred<Unit> = operation(UPDATE_FEED) {
        repository.updateFeed(feed)
    }

    fun deleteFeed(feedId: Long): Deferred<Unit> = operation(DELETE_FEED) {
        repository.getFeedById(feedId)?.let { repository.deleteFeed(it) }
    }

    fun clearOperation(key: String) {
        if (operations[key]?.isCompleted == true) {
            operations.remove(key)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> operation(key: String, block: suspend () -> T): Deferred<T> {
        operations[key]?.let { return it as Deferred<T> }
        return viewModelScope.async { block() }.also { operations[key] = it }
    }

    companion object {
        const val ADD_CATEGORY = "add_category"
        const val UPDATE_CATEGORY = "update_category"
        const val DELETE_CATEGORY = "delete_category"
        const val UPDATE_FEED = "update_feed"
        const val DELETE_FEED = "delete_feed"
    }
}
