package ar.edu.dai.robotmonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ar.edu.dai.robotmonitor.ui.RobotScreen
import ar.edu.dai.robotmonitor.ui.RobotViewModel

class MainActivity : ComponentActivity() {
    // El ViewModel sobrevive a la rotación; la Activity solo conecta la UI con él.
    private val viewModel: RobotViewModel by viewModels { RobotViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF174C72))) {
                // Recolección compatible con el ciclo de vida: se detiene en segundo plano.
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val now by viewModel.now.collectAsStateWithLifecycle()
                RobotScreen(
                    state = state,
                    now = now,
                    onRefresh = viewModel::refresh,
                    onSearchChange = viewModel::onSearchChange,
                    onFilterChange = viewModel::onFilterChange,
                    onRequestOperation = viewModel::requestOperation,
                    onConsultOperator = viewModel::consultOperator
                )
            }
        }
    }
}
