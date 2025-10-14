package u9521.mioBox

import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.channels.Channel
import u9521.mioBox.ui.BreezeApp

class MainActivity : ComponentActivity() {

    /** Buffered event channel so duplicate links re-navigate and launch intents survive composition. */
    private val intentChannel = Channel<Intent>(capacity = Channel.BUFFERED)

    private var contentReady = false
    private var splashStartedAt = 0L

    /**
     * Minimum splash hold from process start so the 1610 ms icon animation finishes before
     * dismissal, including cold-start delay before the first draw.
     */
    private val splashAnimationDurationMs = 1800L

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashStartedAt = Process.getStartUptimeMillis()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition {
            !contentReady || SystemClock.uptimeMillis() - splashStartedAt < splashAnimationDurationMs
        }

        // Transparent system bars; BreezeTheme owns the icon contrast from here on.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.isNavigationBarContrastEnforced = false

        // Route the launch intent only on cold start; configuration changes restore the back stack.
        if (savedInstanceState == null) intent?.let { intentChannel.trySend(it) }

        setContent {
            BreezeApp(intentChannel) { contentReady = true }
        }
    }

    /** Updates `intent` and forwards warm deep links to [BreezeApp]. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentChannel.trySend(intent)
    }
}
