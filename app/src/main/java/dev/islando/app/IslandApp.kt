package dev.islando.app

import android.app.Application
import dev.islando.app.core.AppGraph
import dev.islando.app.core.AppGraphOwner
import dev.islando.app.core.PermissionRepository
import dev.islando.app.core.SettingsRepository
import dev.islando.app.data.AndroidAppCatalog
import dev.islando.app.data.AndroidPermissionRepository
import dev.islando.app.data.DataStoreSettingsRepository
import dev.islando.app.service.IslandControllerImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class IslandApp : Application(), AppGraphOwner {

    override lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }

    class Graph(app: Application) : AppGraph {
        /** Lives as long as the process; the island service owns its own shorter scope. */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        override val settings: SettingsRepository = DataStoreSettingsRepository(app)
        override val permissions: PermissionRepository = AndroidPermissionRepository(app)
        override val apps = AndroidAppCatalog(app)

        /** Concrete type: the services feed it, the UI only sees `IslandController`. */
        override val controller = IslandControllerImpl(app, settings, permissions, scope)
    }
}
