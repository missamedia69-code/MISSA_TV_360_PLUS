package com.lagradost.cloudstream3

import android.app.Activity
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.annotation.StringRes
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.UiText
import java.lang.ref.WeakReference

/**
 * Contrat extensions : CommonActivity.activity et showToast (14 extensions sur 38).
 * Version sans interface propre : les messages passent par un Toast Android standard.
 */
object CommonActivity {

    private var _activity: WeakReference<Activity>? = null
    var activity
        get() = _activity?.get()
        private set(value) {
            _activity = WeakReference(value)
        }

    @MainThread
    fun setActivityInstance(newActivity: Activity?) {
        activity = newActivity
    }

    var keyEventListener: ((Pair<KeyEvent?, Boolean>) -> Boolean)? = null

    private var currentToast: Toast? = null

    /** MISSA X TV : l'appli fait taire les messages que les extensions affichent d'elles-mêmes. */
    var allowsToast: () -> Boolean = { true }

    fun showToast(@StringRes message: Int, duration: Int? = null) {
        val act = activity ?: return
        act.runOnUiThread {
            showToast(act, act.getString(message), duration)
        }
    }

    fun showToast(message: String?, duration: Int? = null) {
        val act = activity ?: return
        act.runOnUiThread {
            showToast(act, message, duration)
        }
    }

    fun showToast(message: UiText?, duration: Int? = null) {
        val act = activity ?: return
        if (message == null) return
        act.runOnUiThread {
            showToast(act, message.asString(act), duration)
        }
    }

    @MainThread
    fun showToast(act: Activity?, text: UiText, duration: Int) {
        if (act == null) return
        text.asStringNull(act)?.let {
            showToast(act, it, duration)
        }
    }

    /** duration is Toast.LENGTH_SHORT if null*/
    @MainThread
    fun showToast(act: Activity?, @StringRes message: Int, duration: Int? = null) {
        if (act == null) return
        showToast(act, act.getString(message), duration)
    }

    const val TAG = "COMPACT"

    /** duration is Toast.LENGTH_SHORT if null*/
    @MainThread
    fun showToast(act: Activity?, message: String?, duration: Int? = null) {
        if (act == null || message == null) {
            Log.w(TAG, "invalid showToast act = $act message = $message")
            return
        }
        if (!allowsToast()) {
            Log.i(TAG, "message d'extension non affiché : $message")
            return
        }
        try {
            currentToast?.cancel()
            currentToast = Toast.makeText(act, message.trim(), duration ?: Toast.LENGTH_SHORT)
                .also { it.show() }
        } catch (e: Exception) {
            logError(e)
        }
    }
}
