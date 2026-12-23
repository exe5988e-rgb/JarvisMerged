package com.jarvismini.heal

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * AccessibilityRepair: puts Jarvis's own accessibility services back into
 * ENABLED_ACCESSIBILITY_SERVICES when Android drops them (force stop, reinstall/update,
 * OEM battery cleanup) so the a11y engine rebinds without a trip to Settings.
 *
 * Android only lets an app write that setting if it holds WRITE_SECURE_SETTINGS, which can't be
 * requested at runtime. Grant it once from adb / Termux:
 *
 *   adb shell pm grant com.jarvismini android.permission.WRITE_SECURE_SETTINGS
 *
 * The grant survives reboots and force stops. Without it [ensureEnabled] is a harmless no-op that
 * returns false. Only ever adds Jarvis's own entries; other enabled services are left untouched.
 */
object AccessibilityRepair {

    private const val TAG = "A11yRepair"

    private val OURS = listOf(
        "com.jarvismini.automation.AppAutomationService",
        "com.jarvismini.callhandler.accessibility.CallAccessibilityService",
    )

    fun canRepair(context: Context): Boolean =
        context.applicationContext.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** True if every Jarvis accessibility service is enabled in system settings. Never throws. */
    fun allEnabled(context: Context): Boolean = try {
        val app = context.applicationContext
        val enabled = enabledSet(app)
        OURS.all { ComponentName(app.packageName, it).flattenToString() in enabled }
    } catch (_: Exception) {
        false
    }

    /** Re-adds any missing Jarvis service. True if all are (now) enabled. Never throws. */
    fun ensureEnabled(context: Context): Boolean {
        val app = context.applicationContext
        try {
            if (allEnabled(app)) return true
            if (!canRepair(app)) {
                Log.i(TAG, "skip: WRITE_SECURE_SETTINGS not granted")
                return false
            }
            val cr = app.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val merged = (current.split(':').map { it.trim() }.filter { it.isNotEmpty() } +
                OURS.map { ComponentName(app.packageName, it).flattenToString() })
                .distinct()
                .joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, merged)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            val ok = allEnabled(app)
            Log.i(TAG, "repair done ok=$ok")
            return ok
        } catch (e: Exception) {
            Log.w(TAG, "repair failed: ${e.javaClass.simpleName}")
            return false
        }
    }

    // ── Guarded app: Checkmate ────────────────────────────────────────────────────────────
    // Force Stop / "Boost now" makes Android drop Checkmate's accessibility service, and a
    // force-stopped Checkmate cannot repair itself. This process can, because JarvisMerged
    // also holds WRITE_SECURE_SETTINGS. Merge-only: other entries are never removed.
    private const val GUARDED_PKG = "com.checkmate"
    private const val GUARDED_CLASS = "com.checkmate.automation.AppAutomationService"

    /** Checkmate publishes the end of a guardian-PIN unlock / remote-override window here (epoch ms). */
    private const val GUARD_OVERRIDE_KEY = "checkmate_guard_override_until"

    private fun guardedComponent() = ComponentName(GUARDED_PKG, GUARDED_CLASS).flattenToString()

    private fun guardedInstalled(app: Context): Boolean = try {
        app.packageManager.getPackageInfo(GUARDED_PKG, 0); true
    } catch (_: Exception) { false }

    /** True while the guardian has legitimately opened a disable/uninstall window. Never throws. */
    fun guardianOverrideActive(app: Context): Boolean = try {
        val until = Settings.Secure.getString(app.contentResolver, GUARD_OVERRIDE_KEY)?.toLongOrNull() ?: 0L
        System.currentTimeMillis() < until
    } catch (_: Exception) { false }

    /**
     * Re-adds Checkmate's accessibility service if it was dropped, unless the guardian has an
     * active override window. Returns true only when it actually restored the entry.
     * Merge-only; never throws.
     */
    fun ensureGuardedEnabled(context: Context): Boolean {
        val app = context.applicationContext
        try {
            if (!guardedInstalled(app)) return false
            if (guardedComponent() in enabledSet(app)) return false
            if (guardianOverrideActive(app)) return false
            if (!canRepair(app)) return false
            val cr = app.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val merged = (current.split(':').map { it.trim() }.filter { it.isNotEmpty() } + guardedComponent())
                .distinct().joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, merged)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            val ok = guardedComponent() in enabledSet(app)
            Log.i(TAG, "guarded repair ok=$ok")
            return ok
        } catch (e: Exception) {
            Log.w(TAG, "guarded repair failed: ${e.javaClass.simpleName}")
            return false
        }
    }

    // A crashed service (ANR, low RAM) stays listed as enabled but is no longer bound, and
    // Android only rebinds it after the entry is removed and added again.
    private const val REBIND_GAP_MS = 5 * 60_000L
    private var unboundTicks = 0
    private var lastRebindAt = 0L

    /** Call once per guard tick. True only when a dead Checkmate service is bound again. */
    suspend fun rebindGuardedIfDead(context: Context): Boolean {
        val app = context.applicationContext
        try {
            if (!guardedInstalled(app) || guardianOverrideActive(app) || !canRepair(app) ||
                guardedComponent() !in enabledSet(app)) {
                unboundTicks = 0
                return false
            }
            val bound = boundSet(app)
            // An empty list means a11y is suppressed as a whole (e.g. UiAutomation), not one dead service.
            if (bound.isEmpty() || guardedComponent() in bound) {
                unboundTicks = 0
                return false
            }
            // Two ticks in a row, so a service that is still binding is left alone.
            if (++unboundTicks < 2) return false
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastRebindAt != 0L && now - lastRebindAt < REBIND_GAP_MS) return false
            lastRebindAt = now
            unboundTicks = 0
            val cr = app.contentResolver
            val others = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').map { it.trim() }.filter {
                    it.isNotEmpty() && ComponentName.unflattenFromString(it)?.flattenToString() != guardedComponent()
                }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
            kotlinx.coroutines.delay(1_500L)
            ensureGuardedEnabled(app)
            kotlinx.coroutines.delay(5_000L)
            val ok = guardedComponent() in boundSet(app)
            Log.i(TAG, "guarded rebind ok=$ok")
            return ok
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "guarded rebind failed: ${e.javaClass.simpleName}")
            return false
        }
    }

    private fun boundSet(app: Context): Set<String> {
        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        return am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo }
            .map { ComponentName(it.packageName, it.name).flattenToString() }
            .toSet()
    }

    private fun enabledSet(app: Context): Set<String> {
        val raw = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        // Android may store either the short (pkg/.Cls) or flattened (pkg/pkg.Cls) form; normalise both.
        return raw.split(':').mapNotNull { ComponentName.unflattenFromString(it.trim())?.flattenToString() }.toSet()
    }
}
