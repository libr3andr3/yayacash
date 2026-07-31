package com.yayacash.engine

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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
                        startForegroundService(Intent(this@MainActivity, YayaCashForegroundService::class.java))
                        try {
                            val hasKeys = withContext(Dispatchers.IO) { apiKeyDao.countActive() > 0 }
                            Log.d("YayaCash", "Setup check: hasKeys=$hasKeys")
                            isSetupComplete = hasKeys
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
}
