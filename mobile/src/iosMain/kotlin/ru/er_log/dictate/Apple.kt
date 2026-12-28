package ru.er_log.dictate

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun newClient(platform: MobilePlatform): MobileClient = MobileClient(platform, ::loadAppleEngine)
fun screen(client: MobileClient): UIViewController = ComposeUIViewController { MobileApp(client) }
