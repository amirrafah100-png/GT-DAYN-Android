package com.gtdayn.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.gtdayn.app.auth.AuthStore
import com.gtdayn.app.auth.SupabaseAuthRepository
import com.gtdayn.app.auth.Session
import com.gtdayn.app.settings.AppSettings
import com.gtdayn.app.settings.LocalAppSettings
import com.gtdayn.app.ui.MainScreen
import com.gtdayn.app.ui.MainViewModel
import com.gtdayn.app.ui.auth.AuthFlow
import com.gtdayn.app.ui.theme.AppTheme
import com.gtdayn.app.work.ReminderWorker
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleReminders()
        setContent {
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            val settings = remember { AppSettings(applicationContext) }
            CompositionLocalProvider(LocalAppSettings provides settings) {
                AppTheme {
                    val direction = if (settings.lang.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Root()
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Root() {
        val context = LocalContext.current
        val authStore = remember { AuthStore(context) }
        val authRepo = remember { SupabaseAuthRepository() }
        var session by remember { mutableStateOf(authStore.load()) }

        val current: Session? = session
        if (current == null) {
            AuthFlow(authRepo) { newSession ->
                authStore.save(newSession)
                session = newSession
            }
        } else {
            val vm: MainViewModel = viewModel()
            MainScreen(
                vm = vm,
                accountName = current.username.ifEmpty { current.email },
                onSignOut = {
                    authStore.clear()
                    session = null
                }
            )
        }
    }

    private fun scheduleReminders() {
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "gtdayn_reminders",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
