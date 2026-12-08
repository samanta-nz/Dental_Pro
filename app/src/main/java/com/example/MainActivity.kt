package com.example

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.reminders.EXTRA_BANK_SMS_QUEUE_ID
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import coil.ImageLoader
import coil.Coil
import androidx.fragment.app.FragmentActivity
import com.example.ui.DentalViewModel
import com.example.ui.screens.MainDentalScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : FragmentActivity() {
  private val viewModel: DentalViewModel by viewModels()
  private var initialBankSms by mutableStateOf<String?>(null)
  private var bankSmsQueueId by mutableStateOf<Long?>(null)

  private fun handleBankSmsIntent(intent: android.content.Intent?) {
    intent ?: return
    if (intent.hasExtra(EXTRA_BANK_SMS_QUEUE_ID) || intent.hasExtra("EXTRA_OPEN_BANK_SMS")) {
      bankSmsQueueId = intent.getLongExtra(EXTRA_BANK_SMS_QUEUE_ID, 0).takeIf { it > 0 }
      initialBankSms = intent.getStringExtra("EXTRA_OPEN_BANK_SMS")
    }
  }

  override fun onStart() {
    super.onStart()
    viewModel.onAppForegrounded()
  }

  private fun handleDeepLink(intent: android.content.Intent?) {
    if (intent == null) return
    val tokenPattern = Regex("[A-Za-z0-9_-]{1,80}")
    val appointment = intent.getStringExtra("EXTRA_APPOINTMENT_SYNC_ID")
    if (appointment != null && tokenPattern.matches(appointment)) {
      viewModel.navigateTo("appointment/" + appointment)
      return
    }
    if (intent.getBooleanExtra("EXTRA_OPEN_APPOINTMENTS", false)) {
      viewModel.navigateTo("appointments")
      return
    }
    val uri = intent.data ?: return
    if (uri.scheme != "dental" || uri.host != "app") return
    val code = uri.getQueryParameter("code")
    if (!code.isNullOrBlank() && uri.pathSegments.isEmpty()) {
      viewModel.handleOAuthCallback(code)
      return
    }
    val parts = uri.pathSegments
    when {
      parts.size == 2 && parts.first() == "patient" && tokenPattern.matches(parts[1]) && parts[1].any { !it.isDigit() } ->
        viewModel.navigateTo(com.example.ui.navigation.DentalRoute.PatientDetail.createRoute(parts[1]))
      parts.size == 2 && parts.first() == "appointment" && tokenPattern.matches(parts[1]) ->
        viewModel.navigateTo("appointment/" + parts[1])
      parts.size == 1 && parts[0] in setOf("dashboard", "patients", "appointments", "more") ->
        viewModel.navigateTo(parts[0])
    }
  }

  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleBankSmsIntent(intent)
    handleDeepLink(intent)
    if (intent.getBooleanExtra("EXTRA_OPEN_APP_UPDATE", false)) viewModel.checkForAppUpdate(notify = false)
  }

  override fun onStop() {
    viewModel.onAppBackgrounded()
    super.onStop()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    // اسپلشِ استاندارد باید قبل از super.onCreate نصب شود. تا وقتی داده آماده
    // نشده (isBootReady) روی صفحه می‌ماند، پس کاربر پنجرهٔ خالی نمی‌بیند.
    val splash = installSplashScreen()
    splash.setKeepOnScreenCondition { !viewModel.isBootReady.value }

    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleBankSmsIntent(intent)
    handleDeepLink(intent)

    // کارهای غیرضروری برای اولین فریم به بعد از رسمِ UI موکول می‌شوند تا
    // onCreate سبک بماند و اولین فریم زودتر بیاید.
    window.decorView.post {
      // Coil با شتاب سخت‌افزاری (allowHardware=true پیش‌فرض) تا اسکرول لیست‌های
      // دارای عکس روان‌تر و مصرف حافظه کمتر شود.
      Coil.setImageLoader(ImageLoader.Builder(applicationContext).build())

      // یادآورها + سینکِ دوره‌ای روی WorkManager (idempotent با KEEP) + آپدیت ویجت.
      com.example.reminders.ReminderCheckWorker.schedule(applicationContext)
      com.example.sync.SyncWorker.schedule(applicationContext)
      com.example.util.AppUpdateWorker.schedule(applicationContext)
      com.example.widget.AppointmentsWidgetProvider.requestUpdate(applicationContext)
    }

    setContent {
      val settings by viewModel.settings.collectAsStateWithLifecycle()

      val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
      ) { /* no-op: reminders simply won't show if declined */ }

      LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
      }

      MyApplicationTheme(themeId = settings.themeName, darkTheme = settings.isDarkMode, fontScaleIndex = settings.globalFontScaleIndex) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background
        ) {
          val isUnlocked by viewModel.isAppUnlocked.collectAsStateWithLifecycle()
          val initialOpenAppUpdate = intent?.getBooleanExtra("EXTRA_OPEN_APP_UPDATE", false) ?: false
          val isPersian by viewModel.isPersian.collectAsStateWithLifecycle()
          if (isUnlocked) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (isPersian) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
            ) {
              MainDentalScreen(
                viewModel = viewModel,
                initialBankSms = initialBankSms,
                initialOpenAppUpdate = initialOpenAppUpdate,
                bankSmsQueueId = bankSmsQueueId,
                onBankSmsDismissed = {
                  bankSmsQueueId = null
                  initialBankSms = null
                  intent?.removeExtra(EXTRA_BANK_SMS_QUEUE_ID)
                  intent?.removeExtra("EXTRA_OPEN_BANK_SMS")
                }
              )
            }
          } else {
            AuthScreen(
              viewModel = viewModel,
              onUnlocked = { viewModel.isAppUnlocked.value = true }
            )
          }

        }
      }
    }
  }
}
