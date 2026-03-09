package com.example.bustrackbarradogarcas.data

import com.google.gson.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

interface BusApi {
    @GET("buses/positions")
    suspend fun getBusesPositions(): List<BusPositionDto>

    @GET("routes")
    suspend fun getRoutes(): Map<String, JsonObject>

    @POST("login")
    suspend fun login(@Body body: LoginBody): LoginResponse

    @POST("driver/position")
    suspend fun sendDriverPosition(@Body body: BusPositionBody)
}

// ---- Models do Login (fora da interface) ----
data class LoginBody(
    val username: String,
    val password: String
)

data class LoginResponse(
    val token: String,
    val username: String
)

data class BusPositionBody(
    val busId: Int,
    val routeId: Int,
    val lat: Double,
    val lon: Double
)
