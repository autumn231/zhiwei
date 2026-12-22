package app.zhiwei.chatreview.feature.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Deletes cached in-app update APKs immediately after Android finishes replacing this package,
 * without waiting for the user to launch the app again.
 */
class UpdatePackageReplacedReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ZhiweiUpdateCleanup"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val result = AppUpdateManager.createDefault(context.applicationContext).cleanupCachedApks()
        Log.i(
            TAG,
            "Package replaced cleanup deletedFiles=${result.deletedFiles} freedBytes=${result.freedBytes}",
        )
    }
}
