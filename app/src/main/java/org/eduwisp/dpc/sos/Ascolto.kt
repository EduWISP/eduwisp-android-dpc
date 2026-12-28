// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.sos

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.eduwisp.dpc.EduWispAdminReceiver
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Ascolta i beacon per pochi secondi, solo quando lo studente lancia l'SOS (ADR-0045).
 * Nessun ascolto in background, nessuna lettura salvata. Se Bluetooth o permessi mancano,
 * restituisce un elenco vuoto: l'SOS parte comunque, senza zona.
 */
object Ascolto {
    private const val TAG = "EduWISP-SOS"
    const val DURATA_MS = 4_000L

    private val permessi = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_SCAN)
    }

    /** Da proprietario del dispositivo il DPC si concede i permessi che servono all'ascolto. */
    private fun concediPermessi(context: Context) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (!dpm.isDeviceOwnerApp(context.packageName)) return
        val admin = EduWispAdminReceiver.component(context)
        for (p in permessi) {
            if (context.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                dpm.setPermissionGrantState(admin, context.packageName, p, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun ascolta(context: Context, durataMs: Long = DURATA_MS): List<LetturaBeacon> {
        try {
            concediPermessi(context)
        } catch (e: SecurityException) {
            Log.w(TAG, "permessi: ${e.message}")
        }
        if (permessi.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return emptyList()
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return emptyList()
        val letture = CopyOnWriteArrayList<LetturaBeacon>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                Beacon.daApple(result.scanRecord?.getManufacturerSpecificData(0x004C), result.rssi)?.let(letture::add)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { onScanResult(0, it) }
        }
        val impostazioni = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return try {
            scanner.startScan(null, impostazioni, callback)
            Thread.sleep(durataMs)
            letture.toList()
        } catch (e: SecurityException) {
            Log.w(TAG, "ascolto: ${e.message}")
            emptyList()
        } catch (e: InterruptedException) {
            letture.toList()
        } finally {
            try {
                scanner.stopScan(callback)
            } catch (e: Exception) {
                Log.w(TAG, "stop: ${e.message}")
            }
        }
    }
}
