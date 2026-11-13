package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Category
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoryDaoTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var categoryDao: CategoryDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        categoryDao = database.categoryDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    // --- Happy path ---

    @Test
    fun insertAndRetrieveCategory() = runBlocking {
        val id = categoryDao.insertCategory(Category(name = "Tech"))
        assertTrue(id > 0)

        val category = categoryDao.getCategoryById(id)
        assertNotNull(category)
        assertEquals("Tech", category!!.name)
    }

    @Test
    fun getAllCategoriesOrderedByOrder() = runBlocking {
        categoryDao.insertCategory(Category(name = "B", order = 2))
        categoryDao.insertCategory(Category(name = "A", order = 1))
        categoryDao.insertCategory(Category(name = "C", order = 3))

        val result = categoryDao.getAllCategories().first()
        assertEquals(3, result.size)
        assertEquals("A", result[0].name)
        assertEquals("B", result[1].name)
        assertEquals("C", result[2].name)
    }

    @Test
    fun getAllCategoriesSync() = runBlocking {
        categoryDao.insertCategory(Category(name = "X"))
        categoryDao.insertCategory(Category(name = "Y"))

        val result = categoryDao.getAllCategoriesSync()
        assertEquals(2, result.size)
    }

    @Test
    fun updateCategory() = runBlocking {
        val id = categoryDao.insertCategory(Category(name = "Old"))
        val category = categoryDao.getCategoryById(id)!!

        categoryDao.updateCategory(category.copy(name = "New"))
        val updated = categoryDao.getCategoryById(id)
        assertEquals("New", updated!!.name)
    }

    @Test
    fun deleteCategory() = runBlocking {
        val id = categoryDao.insertCategory(Category(name = "Del"))
        val category = categoryDao.getCategoryById(id)!!

        categoryDao.deleteCategory(category)
        assertNull(categoryDao.getCategoryById(id))
    }

    @Test
    fun getCategoryCount() = runBlocking {
        assertEquals(0, categoryDao.getCategoryCount())

        categoryDao.insertCategory(Category(name = "A"))
        categoryDao.insertCategory(Category(name = "B"))

        assertEquals(2, categoryDao.getCategoryCount())
    }

    // --- Edge cases ---

    @Test
    fun getCategoryByIdNotFound() = runBlocking {
        assertNull(categoryDao.getCategoryById(999L))
    }

    @Test
    fun emptyDatabaseReturnsEmptyList() = runBlocking {
        val result = categoryDao.getAllCategories().first()
        assertTrue(result.isEmpty())
    }

    @Test
    fun insertCategoryWithSameNameAllowed() = runBlocking {
        categoryDao.insertCategory(Category(name = "Dup"))
        categoryDao.insertCategory(Category(name = "Dup"))

        val result = categoryDao.getAllCategories().first()
        assertEquals(2, result.size)
    }

    @Test
    fun categoryDefaultOrderIsZero() = runBlocking {
        val id = categoryDao.insertCategory(Category(name = "Default"))
        val category = categoryDao.getCategoryById(id)
        assertEquals(0, category!!.order)
    }

    @Test
    fun addRequestRetryReturnsOriginalCategoryWithoutDuplicating() = runBlocking {
        val request = Category(name = "Recovered", addRequestId = "request-1")

        val firstId = categoryDao.insertCategoryForAddRequest(request)
        val retryId = categoryDao.insertCategoryForAddRequest(request)

        assertEquals(firstId, retryId)
        assertEquals(1, categoryDao.getCategoryCount())
        assertEquals("request-1", categoryDao.getCategoryByAddRequestId("request-1")!!.addRequestId)
    }
}
