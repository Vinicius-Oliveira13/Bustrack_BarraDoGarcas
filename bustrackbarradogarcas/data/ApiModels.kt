package com.example.bustrackbarradogarcas.data

data class BusPositionDto(
    val busId: Int,
    val routeId: Int,
    val lat: Double,
    val lon: Double,
    val timestamp: Long
)