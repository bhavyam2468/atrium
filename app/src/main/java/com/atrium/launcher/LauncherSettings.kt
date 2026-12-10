package com.atrium.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowInsetsController

class LauncherSettings(private val activity: Activity) {
    private val prefs: SharedPreferences = activity.getSharedPreferences("atrium_settings", Context.MODE_PRIVATE)

    var hideStatusBar: Boolean
        get() = prefs.getBoolean("hide_status_bar", false)
        set(value) {
            prefs.edit().putBoolean("hide_status_bar", value).apply()
            applyStatusBar(value)
        }

    var blurEnabled: Boolean
        get() = prefs.getBoolean("blur_enabled", true)
        set(value) = prefs.edit().putBoolean("blur_enabled", value).apply()

    // Animation duration multiplier: 0.75f (snappy), 1.0f (normal), 1.5f (relaxed).
    // Clamped because a zero or negative value makes ValueAnimator.setDuration throw.
    var animSpeed: Float
        get() = prefs.getFloat("anim_speed", 1.0f).let { if (it.isNaN()) 1.0f else it.coerceIn(MIN_ANIM_SPEED, MAX_ANIM_SPEED) }
        set(value) = prefs.edit().putFloat("anim_speed", value.coerceIn(MIN_ANIM_SPEED, MAX_ANIM_SPEED)).apply()

    val allFallbackEngines = listOf(
        FallbackEngine("web", "Web", null) { q ->
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
        },
        FallbackEngine("youtube", "YouTube", "com.google.android.youtube") { q ->
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))
        },
        FallbackEngine("spotify", "Spotify", "com.spotify.music") { q ->
            Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q)))
        },
        FallbackEngine("maps", "Maps", "com.google.android.apps.maps") { q ->
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q)))
        },
        FallbackEngine("playstore", "Play Store", "com.android.vending") { q ->
            Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(q)))
        }
    )

    fun isEngineInstalled(engine: FallbackEngine): Boolean {
        val pkg = engine.packageName ?: return true
        return try {
            activity.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getInstalledFallbackEngines(): List<FallbackEngine> {
        return allFallbackEngines.filter { isEngineInstalled(it) }
    }

    var fallbackEnginesOrder: String
        get() = prefs.getString("fallback_engines_order", "web,youtube,spotify,maps,playstore") ?: "web,youtube,spotify,maps,playstore"
        set(value) = prefs.edit().putString("fallback_engines_order", value).apply()

    fun isEngineEnabled(id: String): Boolean = prefs.getBoolean("fallback_engine_$id", true)

    fun setEngineEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean("fallback_engine_$id", enabled).apply()
    }

    private fun storedOrder(): List<String> = fallbackEnginesOrder.split(',').filter { it.isNotEmpty() }

    /** Installed engines in the user's saved order. Engines missing from the order go last. */
    fun getOrderedInstalledEngines(): List<FallbackEngine> {
        val order = storedOrder()
        return getInstalledFallbackEngines().sortedBy { e ->
            order.indexOf(e.id).let { if (it == -1) Int.MAX_VALUE else it }
        }
    }

    fun getActiveFallbackEngines(): List<FallbackEngine> =
        getOrderedInstalledEngines().filter { isEngineEnabled(it.id) }

    /**
     * Swaps an engine with its installed neighbour. Moving within the raw stored list could
     * swap with an engine that isn't installed, so the tap did nothing visible.
     */
    fun moveEngine(id: String, up: Boolean) {
        val visible = getOrderedInstalledEngines().map { it.id }.toMutableList()
        val idx = visible.indexOf(id)
        if (idx == -1) return
        val targetIdx = if (up) idx - 1 else idx + 1
        if (targetIdx !in visible.indices) return
        visible[idx] = visible[targetIdx].also { visible[targetIdx] = visible[idx] }
        val rest = storedOrder().filter { it !in visible }
        fallbackEnginesOrder = (visible + rest).joinToString(",")
    }

    fun applyInitial() {
        applyStatusBar(hideStatusBar)
    }

    private fun applyStatusBar(hide: Boolean) {
        val controller = activity.window.insetsController ?: return
        if (hide) {
            controller.hide(WindowInsets.Type.statusBars())
        } else {
            controller.show(WindowInsets.Type.statusBars())
        }
    }

    fun openDefaultHomeSettings() {
        try {
            val intent = Intent(Settings.ACTION_HOME_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
            } catch (_: Exception) {
                openAppSettings()
            }
        }
    }

    fun openAppSettings(packageName: String = activity.packageName) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {}
    }

    private companion object {
        const val MIN_ANIM_SPEED = 0.1f
        const val MAX_ANIM_SPEED = 4f
    }
}

data class FallbackEngine(
    val id: String,
    val name: String,
    val packageName: String?,
    val intentBuilder: (String) -> Intent
)
