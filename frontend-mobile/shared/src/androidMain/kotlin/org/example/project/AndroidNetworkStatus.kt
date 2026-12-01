package org.example.project

import android.content.Context
import android.net.ConnectivityManager

/** A missing active network is evidence of offline state; unvalidated Wi-Fi alone is not. */
class AndroidNetworkStatus(context: Context) {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    fun isOffline(): Boolean = try {
        manager != null && manager.activeNetwork == null
    } catch (_: SecurityException) {
        false
    }
}
