package com.yayacash.engine.provisioning

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * What this build asks for, and what it actually has.
 *
 * One source of truth for three callers that used to each decide for themselves:
 * the setup flow (what to prompt for), the capabilities screen (what to show),
 * and the capability report we send to the backend (what the fleet looks like).
 * When they disagreed, a phone could show every row green while the backend had
 * no idea it was deaf.
 *
 * Everything is read from the merged manifest rather than a flavour flag, so
 * Yaya.Cash never prompts for camera, microphone, location or SMS — it does not
 * declare them, and requesting an undeclared permission is silently refused.
 */
object PermissionInventory {

    /** Special accesses that no runtime dialog can grant. */
    const val NOTIFICATION_LISTENER = "NOTIFICATION_LISTENER"
    const val BATTERY_UNRESTRICTED = "BATTERY_UNRESTRICTED"
    const val INSTALL_PACKAGES = "INSTALL_PACKAGES"

    /** Declared in this build's manifest and classed dangerous by the system. */
    fun declaredRuntimePermissions(context: Context): List<String> {
        val pm = context.packageManager
        val declared = try {
            pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions?.toList().orEmpty()
        } catch (e: Exception) {
            return emptyList()
        }
        return declared.filter { permission ->
            val info = try { pm.getPermissionInfo(permission, 0) } catch (e: Exception) { null }
                ?: return@filter false
            @Suppress("DEPRECATION")
            val level = info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
            level == PermissionInfo.PROTECTION_DANGEROUS
        }
    }

    /** Declared, dangerous, and still not granted — exactly what to put in a request. */
    fun ungrantedRuntimePermissions(context: Context): List<String> =
        declaredRuntimePermissions(context).filter { !isGranted(context, it) }

    fun isGranted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Whether the phone will hand us other apps' notifications.
     *
     * Parses the component list instead of substring-matching the package name:
     * both products share the namespace `com.yayacash.engine`, so the agent's
     * entry contains Yaya.Cash's package verbatim and a `contains` test makes
     * each app read the other's grant as its own.
     */
    fun hasNotificationAccess(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return flat.split(':').any { entry ->
            ComponentName.unflattenFromString(entry)?.packageName == context.packageName
        }
    }

    fun hasBatteryExemption(context: Context): Boolean = try {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    } catch (e: Exception) {
        false
    }

    fun canInstallPackages(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    } catch (e: Exception) {
        false
    }

    /**
     * The whole picture, keyed by short name, for the backend.
     *
     * Runtime permissions are named without their `android.permission.` prefix so
     * the report reads the same whichever product sent it.
     */
    fun report(context: Context): Map<String, Boolean> = buildMap {
        for (permission in declaredRuntimePermissions(context)) {
            put(permission.substringAfterLast('.'), isGranted(context, permission))
        }
        put(NOTIFICATION_LISTENER, hasNotificationAccess(context))
        put(BATTERY_UNRESTRICTED, hasBatteryExemption(context))
        put(INSTALL_PACKAGES, canInstallPackages(context))
    }

    /** Everything still missing — the one line worth logging or showing. */
    fun missing(context: Context): List<String> =
        report(context).filterValues { !it }.keys.sorted()

    /**
     * The permission the product cannot work without. Every other row can be
     * denied and the terminal still takes payments; without this one it is blind.
     */
    fun isOperational(context: Context): Boolean = hasNotificationAccess(context)
}
