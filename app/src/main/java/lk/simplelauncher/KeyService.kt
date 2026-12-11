package lk.simplelauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Makes the remote's YouTube button open the TV app ([Look.TV_APP]).
 *
 * On many Google TV remotes that button arrives as KEYCODE_BUTTON_3, and the
 * stock launcher is the app that handles it. With the stock launcher disabled
 * the button does nothing, so this service takes it over.
 *
 * An accessibility service is the only way for a normal app to see a key press
 * while another app is on screen. This one looks at a single key and ignores,
 * and never records, every other one. It is off until turned on over adb; see
 * the README.
 */
class KeyService : AccessibilityService() {

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BUTTON_3) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) openTvApp()
        return true
    }

    private fun openTvApp() {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(Look.TV_APP)
            ?: Intent(this, HomeActivity::class.java)
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
