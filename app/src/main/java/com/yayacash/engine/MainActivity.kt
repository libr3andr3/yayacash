package com.yayacash.engine

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.data.local.db.ApiKeyDao
import com.yayacash.engine.service.YayaCashForegroundService
import com.yayacash.engine.ui.navigation.YayaCashNavGraph
import com.yayacash.engine.ui.theme.YayaCashTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint(ComponentActivity::class)
class MainActivity : Hilt_MainActivity() {

    @Inject lateinit var apiKeyDao: ApiKeyDao
    @Inject lateinit var settings: SettingsRepository

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // The foreground-service notification is how the operator sees the
            // engine is alive. Denial does not stop the service, so just log it.
            Log.i("YayaCash", "POST_NOTIFICATIONS granted=$granted")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureNotificationPermission()

        setContent {
            YayaCashTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    var isSetupComplete by remember { mutableStateOf<Boolean?>(null) }

                    LaunchedEffect(Unit) {
                        // Always start the server — health endpoint works without API key
                        ContextCompat.startForegroundService(
                            this@MainActivity,
                            Intent(this@MainActivity, YayaCashForegroundService::class.java)
                        )
                        try {
                            // Setup used to be considered complete only if a LOCAL embedded-server
                            // key existed. An operator who finished yaya.cash onboarding without
                            // generating one got the setup wizard again on every launch, and each
                            // pass re-ran login + enroll — which rotated the API key and (before
                            // the server fix) orphaned every machine on the account.
                            val done = withContext(Dispatchers.IO) {
                                apiKeyDao.countActive() > 0 || settings.currentYayaCashConfig().isEnrolled
                            }
                            Log.d("YayaCash", "Setup check: complete=$done")
                            isSetupComplete = done
                        } catch (e: Exception) {
                            Log.e("YayaCash", "Setup check failed", e)
                            isSetupComplete = false
                        }
                    }

                    isSetupComplete?.let { complete ->
                        YayaCashNavGraph(
                            navController = navController,
                            isSetupComplete = complete
                        )
                    }
                }
            }
        }
    }

    /**
     * POST_NOTIFICATIONS is only a runtime permission from API 33. Below that
     * it is granted at install time and requesting it throws.
     */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
