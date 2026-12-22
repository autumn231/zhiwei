package app.zhiwei.chatreview

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import app.zhiwei.chatreview.feature.settings.UpdatePackageReplacedReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdatePackageReplacedReceiverTest {

    @Test
    fun manifestDeclaresNonExportedMyPackageReplacedReceiverWithZeroNewPermissions() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val pm = ctx.packageManager

        val component = ComponentName(ctx, UpdatePackageReplacedReceiver::class.java)
        val receiverInfo = pm.getReceiverInfo(component, 0)
        assertFalse("MY_PACKAGE_REPLACED receiver must not be exported", receiverInfo.exported)

        val resolved = pm.queryBroadcastReceivers(
            Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(ctx.packageName),
            0,
        )
        assertTrue(
            "Manifest must route MY_PACKAGE_REPLACED to UpdatePackageReplacedReceiver",
            resolved.any { it.activityInfo.name == UpdatePackageReplacedReceiver::class.java.name },
        )

        val pkgInfo = pm.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertEquals(
            setOf(
                "android.permission.INTERNET",
                "android.permission.REQUEST_INSTALL_PACKAGES",
            ),
            requested.filterNot { it.endsWith("DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }.toSet(),
        )
    }

    @Test
    fun onReceiveMyPackageReplacedImmediatelyDeletesCachedApksAndIgnoresOtherActions() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val updatesDir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val cachedApk = File(updatesDir, "zhiwei-v1.2.2.apk").apply {
            writeBytes(ByteArray(4096) { 0x50 })
        }
        val cachedPart = File(updatesDir, "zhiwei-v1.2.2.apk.part").apply {
            writeBytes(ByteArray(512) { 0x4B })
        }
        val unrelated = File(updatesDir, "note.txt").apply {
            writeText("preserve")
        }

        val receiver = UpdatePackageReplacedReceiver()
        try {
            // Unrelated action must not delete cached APK
            receiver.onReceive(ctx, Intent(Intent.ACTION_LOCALE_CHANGED))
            assertTrue("Unrelated broadcast must not touch cached APK", cachedApk.exists())

            // MY_PACKAGE_REPLACED immediately deletes both .apk and .part
            receiver.onReceive(ctx, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            assertFalse("Cached APK must be deleted immediately on MY_PACKAGE_REPLACED", cachedApk.exists())
            assertFalse("Cached .part must be deleted immediately on MY_PACKAGE_REPLACED", cachedPart.exists())
            assertTrue("Non-APK file must be preserved", unrelated.exists())
        } finally {
            updatesDir.deleteRecursively()
        }
    }
}
