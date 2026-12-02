package com.satpro.editor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.satpro.editor.ui.screens.EditorDashboardScreen
import com.satpro.editor.ui.screens.UploadScreen
import com.satpro.editor.ui.theme.SatProTheme
import com.satpro.editor.viewmodel.SatProViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val viewModel: SatProViewModel = viewModel()
            val context = LocalContext.current
            val snackbarHostState = remember { SnackbarHostState() }

            val openBinLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.loadBinFromUri(context, uri)
                }
            }

            val exportBinLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri ->
                if (uri != null) {
                    viewModel.exportToUri(context, uri)
                }
            }

            LaunchedEffect(viewModel.toastMessage) {
                viewModel.toastMessage?.let { msg ->
                    snackbarHostState.showSnackbar(msg)
                    viewModel.clearToast()
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SatProTheme(darkTheme = viewModel.isDarkTheme) {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            val activeDb = viewModel.database
                            if (activeDb == null) {
                                UploadScreen(
                                    isLoading = viewModel.isLoading,
                                    errorMessage = viewModel.errorMessage,
                                    isDarkTheme = viewModel.isDarkTheme,
                                    onToggleTheme = { viewModel.toggleTheme() },
                                    onPickBinFile = {
                                        openBinLauncher.launch(arrayOf("*/*"))
                                    },
                                    onLoadSample = { viewModel.loadSampleDatabase() }
                                )
                            } else {
                                EditorDashboardScreen(
                                    db = activeDb,
                                    viewModel = viewModel,
                                    onExportBin = {
                                        val outName = activeDb.fileName.replace(".bin", "_edited.bin", ignoreCase = true)
                                        exportBinLauncher.launch(outName)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
