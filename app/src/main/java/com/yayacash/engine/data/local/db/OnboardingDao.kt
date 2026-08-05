package com.yayacash.engine.data.local.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.yayacash.engine.data.model.onboarding.BusinessEntity
import com.yayacash.engine.data.model.onboarding.DeliveryEntity
import com.yayacash.engine.data.model.onboarding.LocationEntity
import com.yayacash.engine.data.model.onboarding.ProductEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OnboardingDao {

    // Business
    @Query("SELECT * FROM onboarding_business WHERE id = 1")
    fun businessFlow(): Flow<BusinessEntity?>

    @Query("SELECT * FROM onboarding_business WHERE id = 1")
    suspend fun getBusiness(): BusinessEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBusiness(b: BusinessEntity)

    @Query("UPDATE onboarding_business SET completed = :done WHERE id = 1")
    suspend fun setBusinessCompleted(done: Boolean)

    // Location
    @Query("SELECT * FROM onboarding_location WHERE id = 1")
    fun locationFlow(): Flow<LocationEntity?>

    @Query("SELECT * FROM onboarding_location WHERE id = 1")
    suspend fun getLocation(): LocationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocation(l: LocationEntity)

    @Query("UPDATE onboarding_location SET completed = :done WHERE id = 1")
    suspend fun setLocationCompleted(done: Boolean)

    // Products
    @Query("SELECT * FROM onboarding_products ORDER BY localId")
    fun productsFlow(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM onboarding_products ORDER BY localId")
    suspend fun getProducts(): List<ProductEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(p: ProductEntity): Long

    @Update
    suspend fun updateProduct(p: ProductEntity)

    @Delete
    suspend fun deleteProduct(p: ProductEntity)

    @Query("DELETE FROM onboarding_products WHERE localId = :id")
    suspend fun deleteProductById(id: Long)

    @Query("UPDATE onboarding_products SET syncState = :state WHERE localId = :id")
    suspend fun setProductSyncState(id: Long, state: String)

    // Delivery
    @Query("SELECT * FROM onboarding_delivery WHERE id = 1")
    fun deliveryFlow(): Flow<DeliveryEntity?>

    @Query("SELECT * FROM onboarding_delivery WHERE id = 1")
    suspend fun getDelivery(): DeliveryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDelivery(d: DeliveryEntity)

    @Query("UPDATE onboarding_delivery SET completed = :done WHERE id = 1")
    suspend fun setDeliveryCompleted(done: Boolean)

    // Progress
    @Query("SELECT * FROM onboarding_business WHERE id = 1 AND completed = 1")
    suspend fun businessDone(): BusinessEntity?

    @Query("SELECT * FROM onboarding_location WHERE id = 1 AND completed = 1")
    suspend fun locationDone(): LocationEntity?

    @Query("SELECT * FROM onboarding_delivery WHERE id = 1 AND completed = 1")
    suspend fun deliveryDone(): DeliveryEntity?
}
