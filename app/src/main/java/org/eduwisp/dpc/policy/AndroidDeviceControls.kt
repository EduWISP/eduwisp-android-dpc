// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.policy

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.UserManager
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import org.eduwisp.dpc.EduWispAdminReceiver
import org.eduwisp.dpc.R

class AndroidDeviceControls(private val context: Context) : DeviceControls {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = EduWispAdminReceiver.component(context)
    private val packageName = context.packageName
    private val pm = context.packageManager

    override val isDeviceOwner: Boolean get() = dpm.isDeviceOwnerApp(packageName)

    override fun setCameraDisabled(disabled: Boolean) = dpm.setCameraDisabled(admin, disabled)

    override fun setScreenCaptureDisabled(disabled: Boolean) = dpm.setScreenCaptureDisabled(admin, disabled)

    private fun packagesFor(category: String): Set<String> =
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
            .toSet()

    override fun launchablePackages(): Set<String> = packagesFor(Intent.CATEGORY_LAUNCHER)

    override fun protectedPackages(): Set<String> {
        val keyboards = context.getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.map { it.packageName }
        return setOf(packageName) + packagesFor(Intent.CATEGORY_HOME) + keyboards + projectApps() + phoneApps()
    }

    /**
     * Con una SIM i numeri di emergenza si devono sempre poter chiamare: le app di sistema per
     * telefonare non si sospendono, qualunque sia la marca. Sui tablet solo Wi-Fi non servono.
     */
    private fun phoneApps(): Set<String> {
        if (!pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return emptySet()
        val number = Uri.parse("tel:112")
        val system = listOf(
            Intent(Intent.ACTION_DIAL, number),
            Intent("com.android.phone.EmergencyDialer.DIAL"),
            Intent("android.intent.action.DIAL_EMERGENCY"),
            Intent("android.intent.action.CALL_EMERGENCY", number),
        ).flatMap { pm.queryIntentActivities(it, 0) }.map { it.activityInfo.packageName }.filter(::isSystemApp)
        return system.toSet() + setOfNotNull(context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage)
    }

    /**
     * App del progetto per il tablet (ADR-0023), solo se firmate con la stessa chiave del DPC:
     * un'app qualsiasi con lo stesso nome di pacchetto resta sospendibile.
     */
    private fun projectApps(): Set<String> =
        PROJECT_APPS.filter { pm.checkSignatures(packageName, it) == PackageManager.SIGNATURE_MATCH }.toSet()

    override fun setPackagesSuspended(packages: Set<String>, suspended: Boolean): Set<String> {
        if (packages.isEmpty()) return emptySet()
        if (suspended) dpm.setShortSupportMessage(admin, context.getString(R.string.app_blocked_message))
        val failed = dpm.setPackagesSuspended(admin, packages.toTypedArray(), suspended).toSet()
        // Android non lascia mai sospendere alcune app di sistema essenziali (per esempio il
        // telefono predefinito): non è un errore della policy.
        return failed.filterNot(::isSystemApp).toSet()
    }

    private fun isSystemApp(name: String): Boolean = try {
        pm.getApplicationInfo(name, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    override fun setVpnConfigDisabled(disabled: Boolean) = restriction(UserManager.DISALLOW_CONFIG_VPN, disabled)

    override fun setPrivateDnsConfigDisabled(disabled: Boolean) =
        restriction(UserManager.DISALLOW_CONFIG_PRIVATE_DNS, disabled)

    /** Nessun account aggiunto o tolto dallo studente; gli account già presenti restano. */
    override fun setAccountsConfigDisabled(disabled: Boolean) =
        restriction(UserManager.DISALLOW_MODIFY_ACCOUNTS, disabled)

    private fun restriction(name: String, on: Boolean) {
        if (on) dpm.addUserRestriction(admin, name) else dpm.clearUserRestriction(admin, name)
    }

    override fun setUnknownSourcesBlocked(blocked: Boolean) {
        for (restriction in listOf(
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY,
        )) {
            if (blocked) dpm.addUserRestriction(admin, restriction) else dpm.clearUserRestriction(admin, restriction)
        }
    }

    companion object {
        /** L'app dello studente (ADR-0023). */
        val PROJECT_APPS = setOf("org.eduwisp.studente")
    }
}
