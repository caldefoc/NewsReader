package com.newsreader.data.dao

import androidx.room.*
import com.newsreader.data.model.Category
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY `order` ASC")
    fun getAllCategories(): Flow<List<Category>>
    
    @Query("SELECT * FROM categories ORDER BY `order` ASC")
    suspend fun getAllCategoriesSync(): List<Category>
    
    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getCategoryById(id: Long): Category?

    @Query("SELECT * FROM categories WHERE addRequestId = :addRequestId LIMIT 1")
    suspend fun getCategoryByAddRequestId(addRequestId: String): Category?
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: Category): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNewCategory(category: Category): Long

    @Transaction
    suspend fun insertCategoryForAddRequest(category: Category): Long {
        val requestId = requireNotNull(category.addRequestId)
        getCategoryByAddRequestId(requestId)?.let { return it.id }
        return insertNewCategory(category)
    }
    
    @Update
    suspend fun updateCategory(category: Category)
    
    @Delete
    suspend fun deleteCategory(category: Category)
    
    @Query("SELECT COUNT(*) FROM categories")
    suspend fun getCategoryCount(): Int
}
