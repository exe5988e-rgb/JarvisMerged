package com.jarvismini.heal

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import com.jarvismini.core.JarvisPrefs
import com.jarvismini.core.announce.AnnouncePriority
import com.jarvismini.core.announce.AnnouncementEngine
import com.jarvismini.core.events.EventLog
import com.jarvismini.core.events.EventType
import com.jarvismini.proactive.ProactiveService
import com.jarvismini.voice.WakeWordService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Spec section 8: Self-Healing System.
 * Runs inside ProactiveService (already a foreground service, so this costs no
 * extra process). Every 2 minutes it:
 *  - checks the wake word service is actually running and restarts it if not
 *  - checks the proactive/announcement pipeline can still reach the voice path
 *  - logs memory (RAM) pressure so a crash-prone period shows up in the digest
 * Crash recovery itself (catching the actual crash and restarting the process)
 * is handled by SystemEventAnnouncer's uncaught-exception hook, which already
 * exists — this watchdog covers the case where a *service* silently dies
 * without crashing the whole app.
 */
object SelfHealWatchdog {

    private const val CHECK_MS = 2 * 60_000L
    private const val KEY_LAST_RESTART = "heal_last_wakeword_restart"
    private const val MIN_RESTART_GAP_MS = 5 * 60_000L

    private var installed = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        installGuardCheck(app)
        scope.launch {
            while (true) {
                delay(CHECK_MS)
                try { check(app) } catch (_: Exception) {}
            }
        }
    }

    // Guarded-app check: one cheap Settings read every 30 s; only writes when Checkmate's
    // accessibility entry is actually missing and no guardian override is open.
    private const val GUARD_CHECK_MS = 30_000L
    private var guardInstalled = false

    fun installGuardCheck(context: Context) {
        if (guardInstalled) return
        guardInstalled = true
        val app = context.applicationContext
        scope.launch {
            while (true) {
                try {
                    if (AccessibilityRepair.ensureGuardedEnabled(app)) {
                        EventLog.add(EventType.SERVICE, "Checkmate accessibility service restored")
                    }
                    if (AccessibilityRepair.rebindGuardedIfDead(app)) {
                        EventLog.add(EventType.SERVICE, "Checkmate accessibility service rebound after crash")
                    }
                } catch (_: Exception) {}
                delay(GUARD_CHECK_MS)
            }
        }
    }

    private fun check(app: Context) {
        checkWakeWord(app)
        checkAccessibility(app)
        checkWirelessDebug(app)
        checkMemory(app)
    }

    /** Every 2 min: if Android turned Wireless debugging off, switch it back on (needs WRITE_SECURE_SETTINGS). */
    private fun checkWirelessDebug(app: Context) {
        if (WirelessDebugRepair.ensureEnabled(app)) {
            EventLog.add(EventType.SERVICE, "Wireless debugging re-enabled")
        }
    }

    private fun checkWakeWord(app: Context) {
        val running = isServiceRunning(app, WakeWordService::class.java.name)
        val hasKey = !JarvisPrefs.getString("picovoice_access_key").isNullOrBlank()
        // Background voice switched off by the user: the service is meant to be stopped, don't revive it.
        if (running || !hasKey || !WakeWordService.isBackgroundVoiceEnabled()) return

        val now = System.currentTimeMillis()
        val last = JarvisPrefs.getLong(KEY_LAST_RESTART, 0L)
        if (now - last < MIN_RESTART_GAP_MS) return
        JarvisPrefs.putLong(KEY_LAST_RESTART, now)

        try {
            androidx.core.content.ContextCompat.startForegroundService(
                app, android.content.Intent(app, WakeWordService::class.java)
            )
            EventLog.add(EventType.SERVICE, "Wake word service restarted")
            AnnouncementEngine.announce(
                "I had to restart voice listening, Sir. All set now.",
                AnnouncePriority.LOW, "heal_wakeword"
            )
        } catch (e: Exception) {
            EventLog.add(EventType.SERVICE, "Wake word restart failed", e.message ?: "")
        }
    }

    /** Every 2 min: if Android dropped a Jarvis accessibility service, re-enable it (needs WRITE_SECURE_SETTINGS). */
    private fun checkAccessibility(app: Context) {
        if (AccessibilityRepair.allEnabled(app)) return
        if (AccessibilityRepair.ensureEnabled(app)) {
            EventLog.add(EventType.SERVICE, "Accessibility services re-enabled")
        }
    }

    private fun checkMemory(app: Context) {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.lowMemory) {
            EventLog.add(EventType.SERVICE, "Low system memory", "avail=${info.availMem / (1024 * 1024)}MB")
        }
    }

    private fun isServiceRunning(context: Context, className: String): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        @Suppress("DEPRECATION")
        return am.getRunningServices(Int.MAX_VALUE).any { it.service.className == className }
    }
}
