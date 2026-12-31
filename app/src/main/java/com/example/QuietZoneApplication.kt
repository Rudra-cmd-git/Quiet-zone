package com.example

import android.app.Application
import com.example.data.PlaceSearchRepository
import com.example.data.PreferencesRepository
import com.example.data.QuietZoneDatabase
import com.example.data.QuietZoneRepository
import com.example.system.AutomationScheduler
import com.example.system.DndController
import com.example.system.GeofenceManager
import com.example.system.NotificationHelper
import org.osmdroid.config.Configuration
import java.io.File

class QuietZoneApplication : Application() {

    lateinit var database: QuietZoneDatabase
        private set
    lateinit var repository: QuietZoneRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var placeSearchRepository: PlaceSearchRepository
        private set
    lateinit var automationScheduler: AutomationScheduler
        private set
    lateinit var dndController: DndController
        private set
    lateinit var geofenceManager: GeofenceManager
        private set
    lateinit var notificationHelper: NotificationHelper
        private set

    override fun onCreate() {
        super.onCreate()
        val osmConfig = Configuration.getInstance()
        val osmBase = File(cacheDir, "osmdroid").apply { mkdirs() }
        val osmTiles = File(osmBase, "tiles_osm").apply { mkdirs() }
        osmConfig.userAgentValue = "$packageName/1.0"
        osmConfig.osmdroidBasePath = osmBase
        osmConfig.osmdroidTileCache = osmTiles
        File(osmBase, "tiles").deleteRecursively()

        database = QuietZoneDatabase.getInstance(this)
        repository = QuietZoneRepository(database.quietZoneDao(), database.zoneEventDao())
        preferencesRepository = PreferencesRepository(this)
        placeSearchRepository = PlaceSearchRepository(this)
        automationScheduler = AutomationScheduler(this)
        dndController = DndController(this, repository, preferencesRepository, automationScheduler)
        geofenceManager = GeofenceManager(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannel()
    }
}
