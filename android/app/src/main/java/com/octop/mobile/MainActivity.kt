package com.octop.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.octop.mobile.svc.KeepAliveService
import com.octop.mobile.ui.AppNav
import com.octop.mobile.ui.OctopTheme

class MainActivity : ComponentActivity() {

    private val notifPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 不给也继续跑 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // targetSdk 35 在 Android 15 上强制 edge-to-edge：显式开启，让各版本行为一致，
        // 系统栏/键盘的避让统一交给 Compose 的 WindowInsets（Scaffold pad + imePadding）。
        enableEdgeToEdge()
        askNotificationPermission()
        val app = applicationContext as OctopApp
        if (app.prefs.isLoggedIn && app.prefs.keepAlive) {
            KeepAliveService.start(this)
        }
        setContent {
            OctopTheme {
                AppNav()
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
