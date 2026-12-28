package it.guiduz.seniorcare

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.guiduz.seniorcare.core.AppSettings
import it.guiduz.seniorcare.guard.GuardianService
import it.guiduz.seniorcare.home.HomeRoute
import it.guiduz.seniorcare.setup.SetupRoute
import it.guiduz.seniorcare.ui.SeniorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Il tema è sempre chiaro: icone di sistema scure anche col telefono in modalità scura.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            SeniorTheme {
                // null finché il DataStore non ha risposto: evita un lampo della configurazione.
                val settings by container.settings.flow
                    .collectAsStateWithLifecycle(initialValue = null as AppSettings?)
                var inSetup by rememberSaveable { mutableStateOf(false) }
                settings?.let {
                    if (inSetup || !it.setupCompleted) {
                        SetupRoute(settings = it, onExit = { inSetup = false })
                    } else {
                        HomeRoute(settings = it, onOpenSetup = { inSetup = true })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.phoneMonitor.refresh()
        GuardianService.start(this)
    }
}
