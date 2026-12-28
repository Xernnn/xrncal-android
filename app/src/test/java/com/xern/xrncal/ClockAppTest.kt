package com.xern.xrncal

import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import com.xern.xrncal.work.XrnClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Whom the events' alarms, with their titles and times, are handed to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ClockAppTest {
    private val context = RuntimeEnvironment.getApplication()
    private val packages = Shadows.shadowOf(context.packageManager)

    private fun install(name: String, signature: String, provider: Boolean) {
        @Suppress("DEPRECATION")
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = name }
                signatures = arrayOf(Signature(signature))
                if (provider) providers = arrayOf(ProviderInfo().apply {
                    packageName = name
                    this.name = "$name.Events"
                    authority = XrnClock.AUTHORITY
                    applicationInfo = this@apply.applicationInfo
                })
            },
        )
    }

    @Test
    fun onlyAnAppSignedWithThisOnesKeyIsTheClock() {
        // The permission is this app's own to define while the clock app isn't there, so it always has it.
        Shadows.shadowOf(context).grantPermissions(XrnClock.PERMISSION)
        install(context.packageName, "aa", provider = false)
        assertFalse(XrnClock(context).there)
        install("com.example.other", "bb", provider = true)
        assertFalse(XrnClock(context).there)
        packages.deletePackage("com.example.other")
        install("com.xern.xrntool", "aa", provider = true)
        assertTrue(XrnClock(context).there)
    }
}
