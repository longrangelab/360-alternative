package org.familymap.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.familymap.app.data.Repo
import org.familymap.app.service.TrackerService
import org.familymap.app.ui.FamilyTheme
import org.familymap.app.ui.MainScreen
import org.familymap.app.ui.Onboarding
import org.familymap.app.ui.Perms
import org.familymap.app.ui.JoinLinkDialog

class MainActivity : ComponentActivity() {
    private lateinit var repo: Repo
    private var onboarded by mutableStateOf(false)
    private var pendingJoin by mutableStateOf<String?>(null)
    private var openTab by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repo = Repo.get(this)
        onboarded = repo.prefs.onboarded && repo.paired.value
        handleIntent(intent)
        setContent {
            FamilyTheme {
                val paired by repo.paired.collectAsState()
                if (!onboarded || !paired) {
                    Onboarding(repo, pendingJoin) {
                        repo.prefs.onboarded = true
                        onboarded = true
                        startTracking()
                    }
                } else {
                    MainScreen(repo, openTab, onTabConsumed = { openTab = null }, onLeft = { onboarded = false })
                    pendingJoin?.let { link ->
                        JoinLinkDialog(repo, link) { pendingJoin = null }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (onboarded) startTracking()
    }

    private fun startTracking() {
        repo.start()
        if (Perms.hasLocation(this)) TrackerService.start(this)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.data?.toString()?.let { if (it.startsWith("familymap://join/")) pendingJoin = it }
        intent.getStringExtra("tab")?.let { openTab = it }
    }
}
