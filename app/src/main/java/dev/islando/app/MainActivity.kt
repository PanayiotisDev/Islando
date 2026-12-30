package dev.islando.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.islando.app.core.AppGraph
import dev.islando.app.core.AppGraphOwner
import dev.islando.app.service.IslandServiceLauncher
import dev.islando.app.ui.settings.SettingsRoot
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val graph: AppGraph get() = (application as AppGraphOwner).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent { SettingsRoot(graph) }

        lifecycleScope.launch {
            // Collects anew on every resume, so the service is also checked when nothing changed.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val enabled = graph.settings.settings.map { it.enabled }.distinctUntilChanged()
                combine(enabled, graph.permissions.status, ::Pair).collect { (isEnabled, status) ->
                    IslandServiceLauncher.sync(this@MainActivity, isEnabled, status)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        graph.permissions.refresh()
    }
}
