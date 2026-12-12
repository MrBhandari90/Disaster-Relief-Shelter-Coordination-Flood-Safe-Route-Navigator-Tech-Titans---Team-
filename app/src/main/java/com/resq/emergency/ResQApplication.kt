package com.resq.emergency

import android.app.Application
import com.resq.emergency.data.*

class ResQApplication : Application() {
    val session by lazy { SessionStore(this) }
    private val api by lazy { createApi(BuildConfig.BASE_URL, session) }
    val routes by lazy { RouteRepository(api) }
    val hazards by lazy { HazardRepository(api) }
    private val sosDb by lazy {
        androidx.room.Room.databaseBuilder(this, com.resq.emergency.data.sos.SosDatabase::class.java, "sos.db").build()
    }
    val sos by lazy { com.resq.emergency.data.sos.SosRepository(this, api, sosDb.dao()) }
    val auth by lazy { AuthRepository(api, session) }
    val shelters by lazy { ShelterRepository(api, filesDir.resolve("shelters.json")) }
}
