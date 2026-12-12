package com.hist.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

class MainActivity : Activity() {
    private var askedPerm = false
    private var askedOverlay = false

    override fun onCreate(b: Bundle?) { super.onCreate(b) }

    override fun onResume() { super.onResume(); go() }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { go() }

    private fun go() {
        if (!askedPerm) {
            askedPerm = true
            val need = mutableListOf<String>()
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.POST_NOTIFICATIONS)
            if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), 1); return }
        }
        if (!Settings.canDrawOverlays(this)) {
            if (!askedOverlay) {
                askedOverlay = true
                Toast.makeText(this, "Allow \"Display over other apps\" for Hist", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Overlay permission is required", Toast.LENGTH_LONG).show()
                finish()
            }
            return
        }
        startForegroundService(Intent(this, FloatingService::class.java))
        finish()
    }
}
