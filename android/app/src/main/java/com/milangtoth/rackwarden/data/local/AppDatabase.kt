package com.milangtoth.rackwarden.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.milangtoth.rackwarden.data.local.dao.ServiceDao
import com.milangtoth.rackwarden.data.local.dao.ServiceInstanceDao
import com.milangtoth.rackwarden.data.local.entity.ServiceInstanceEntity
import com.milangtoth.rackwarden.data.local.entity.ServiceStatusEntity

@Database(
    entities = [ServiceStatusEntity::class, ServiceInstanceEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun serviceDao(): ServiceDao
    abstract fun serviceInstanceDao(): ServiceInstanceDao
}
