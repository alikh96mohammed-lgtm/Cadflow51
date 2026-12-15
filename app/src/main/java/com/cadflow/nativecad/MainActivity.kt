package com.cadflow.nativecad

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.cadflow.nativecad.presentation.WorkspaceViewModel
import com.cadflow.nativecad.presentation.theme.CadFlowNativeTheme
import com.cadflow.nativecad.presentation.ui.CadWorkspaceScreen

class MainActivity : ComponentActivity() {

    private val viewModel: WorkspaceViewModel by viewModels()
    private var pendingCompareMode = false
    private var pendingExportFormat = "PDF"

    private val openDocLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            viewModel.openFileUri(uri, asRevisionCompare = pendingCompareMode)
        }
    }

    private val exportDocLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) viewModel.exportToUri(uri, pendingExportFormat)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        requestMaxRefreshRate()

        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            viewModel.openFileUri(intent.data!!, asRevisionCompare = false)
        }

        setContent {
            val state by viewModel.uiState.collectAsState()
            CadFlowNativeTheme(
                sunlightMode = state.sunlightMode,
                language = state.language,
                fontStyle = state.fontStyle
            ) {
                CadWorkspaceScreen(
                    vm = viewModel,
                    onRequestOpenFile = { asCompare ->
                        pendingCompareMode = asCompare
                        openDocLauncher.launch(arrayOf("*/*"))
                    },
                    onRequestExportFile = { format, _, suggestedName ->
                        pendingExportFormat = format
                        exportDocLauncher.launch(suggestedName)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            viewModel.openFileUri(intent.data!!, asRevisionCompare = false)
        }
    }

    private fun requestMaxRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bestMode = display?.supportedModes?.maxByOrNull { it.refreshRate }
            if (bestMode != null) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = bestMode.modeId
                }
            }
        }
    }
}
