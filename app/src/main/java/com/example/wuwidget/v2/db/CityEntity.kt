package com.example.wuwidget.v2.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cities")
data class CityEntity(
    @PrimaryKey val geocode: String,
    val name: String,
    val timezone: String = "",
    val isSelected: Boolean = false,
    val orderIndex: Int = 0
)
