package com.jarvis.assistant.tools

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Translucent internal activity used to request runtime permissions from background tool calls. */
class PermissionProxyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permission = intent.getStringExtra(EXTRA_PERMISSION)
        if (permission.isNullOrBlank()) {
            finishResult(false)
            return
        }
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            finishResult(true)
            return
        }
        ActivityCompat.requestPermissions(this, arrayOf(permission), REQ_CODE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        finishResult(granted)
    }

    private fun finishResult(granted: Boolean) {
        pendingDeferred?.complete(granted)
        pendingDeferred = null
        finish()
    }

    companion object {
        private const val EXTRA_PERMISSION = "permission"
        private const val REQ_CODE = 9412
        @Volatile private var pendingDeferred: CompletableDeferred<Boolean>? = null

        suspend fun ensurePermission(context: Context, permission: String): Boolean {
            if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                return true
            }
            val deferred = CompletableDeferred<Boolean>()
            pendingDeferred = deferred
            val intent = Intent(context, PermissionProxyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_PERMISSION, permission)
            }
            runCatching { context.startActivity(intent) }.onFailure {
                pendingDeferred = null
                return false
            }
            return withTimeoutOrNull(30_000L) { deferred.await() } ?: false
        }
    }
}
