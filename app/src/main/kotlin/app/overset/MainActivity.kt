package app.overset

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Goes up each time a notice asks for the updates page. */
    private val updatesAsked = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        drawToTheEdges()
        if (savedInstanceState == null) answer(intent)
        NightShift.schedule(this)
        setContent { Dress { App(shop, updatesAsked.intValue) } }
        // Apps may have been updated while Overset was in the background.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { shop.read() } }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        drawToTheEdges()
    }

    /** Asked again on every change, so the clock and the buttons stay readable when the phone turns dark. */
    private fun drawToTheEdges() {
        val clear = Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.auto(clear, clear), SystemBarStyle.auto(clear, clear))
        // Every page draws its own ground behind the buttons, so Android need not add a veil.
        window.isNavigationBarContrastEnforced = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    private fun answer(intent: Intent) {
        if (intent.action == UPDATES) updatesAsked.intValue++
    }

    companion object {
        const val UPDATES = "app.overset.UPDATES"
    }
}
