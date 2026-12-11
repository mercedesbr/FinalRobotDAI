package ar.edu.dai.robotmonitor.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ar.edu.dai.robotmonitor.RobotMonitorApp
import ar.edu.dai.robotmonitor.data.FleetSnapshot
import ar.edu.dai.robotmonitor.data.OperationOutcome
import ar.edu.dai.robotmonitor.data.OperationRules
import ar.edu.dai.robotmonitor.data.Robot
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.data.describeFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Situación de la flota que ve el operador. Cada caso es excluyente. */
sealed interface FleetStatus {
    /** Todavía no hubo ninguna consulta exitosa y se está consultando. */
    data object InitialLoading : FleetStatus
    /** Datos al día (la última consulta fue exitosa). */
    data class Content(val lastSuccessAt: Long) : FleetStatus
    /** El servidor confirmó que la flota está vacía. No es un error. */
    data class ConfirmedEmpty(val lastSuccessAt: Long) : FleetStatus
    /** Falló la consulta y nunca se obtuvieron datos. */
    data class ErrorNoData(val reason: String) : FleetStatus
    /** Falló la consulta, pero se muestran los últimos datos válidos guardados. */
    data class ErrorWithData(val reason: String, val lastSuccessAt: Long) : FleetStatus
}

/** Filtro de la lista. */
enum class FleetFilter { ALL, CRITICAL }

/** Estado de la solicitud de cada robot. */
sealed interface OperationUi {
    data object InProgress : OperationUi
    data class Finished(val outcome: OperationOutcome) : OperationUi
    /** El ViewModel no envió la solicitud porque no se cumplían las condiciones. */
    data class NotAllowed(val reason: String) : OperationUi
}

data class OperatorUiState(
    val loading: Boolean = false,
    val message: String = "Sin consulta"
)

data class RobotUiState(
    val fleetStatus: FleetStatus = FleetStatus.InitialLoading,
    val robots: List<Robot> = emptyList(),
    val totalRobots: Int = 0,
    val isRefreshing: Boolean = false,
    val search: String = "",
    val filter: FleetFilter = FleetFilter.ALL,
    val operations: Map<String, OperationUi> = emptyMap(),
    val operator: OperatorUiState = OperatorUiState()
)

private data class RefreshState(val isRefreshing: Boolean = false, val error: String? = null)

private data class ListQuery(val search: String, val filter: FleetFilter)

class RobotViewModel(
    private val repository: RobotRepository,
    private val savedStateHandle: SavedStateHandle,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val refreshState = MutableStateFlow(RefreshState())
    private val operations = MutableStateFlow<Map<String, OperationUi>>(emptyMap())
    private val operator = MutableStateFlow(OperatorUiState())

    // Búsqueda y filtro en SavedStateHandle: sobreviven a rotación y a muerte del proceso.
    private val search: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SEARCH, "")
    private val filter: StateFlow<FleetFilter> = savedStateHandle.getStateFlow(KEY_FILTER, FleetFilter.ALL)
    private val query = combine(search, filter) { s, f -> ListQuery(s, f) }

    // null = Room todavía no emitió la primera lectura.
    private val fleet: StateFlow<FleetSnapshot?> = repository.fleet
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Estado único de la pantalla. Se recalcula solo cuando cambia cualquiera de sus fuentes:
     * la flota en Room, la búsqueda, el filtro, las solicitudes o el operador.
     */
    val uiState: StateFlow<RobotUiState> = combine(
        fleet, refreshState, query, operations, operator
    ) { snapshot, refresh, q, ops, op ->
        val all = snapshot?.robots.orEmpty()
        val visible = all
            .filter { q.filter == FleetFilter.ALL || OperationRules.isCritical(it) }
            .filter { it.name.contains(q.search, ignoreCase = true) || it.id.contains(q.search, ignoreCase = true) }
        RobotUiState(
            fleetStatus = fleetStatusOf(snapshot, refresh),
            robots = visible,
            totalRobots = all.size,
            isRefreshing = refresh.isRefreshing,
            search = q.search,
            filter = q.filter,
            operations = ops,
            operator = op
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RobotUiState())

    /** Reloj para la antigüedad de la telemetría. Solo corre mientras la UI está visible. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(clock())
            delay(1_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock())

    init {
        // Carga inicial: una sola vez por ViewModel, no en cada recomposición ni rotación.
        refresh()
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            try {
                repository.refreshFleet()
                refreshState.value = RefreshState(isRefreshing = false, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No se tocan los datos guardados: Room conserva la última flota válida.
                refreshState.value = RefreshState(isRefreshing = false, error = describeFailure(e))
            }
        }
    }

    fun onSearchChange(text: String) {
        savedStateHandle[KEY_SEARCH] = text
    }

    fun onFilterChange(newFilter: FleetFilter) {
        savedStateHandle[KEY_FILTER] = newFilter
    }

    /**
     * Procesa la acción de solicitar. La validación vive acá, no solo en el botón:
     * se evalúa con los datos actuales de Room y la hora actual, en el momento de procesar.
     * Corre en el hilo principal, así que el chequeo y la marca "en curso" no pueden intercalarse.
     */
    fun requestOperation(robotId: String) {
        val current = operations.value[robotId]
        // Una solicitud en curso no se pisa ni se duplica.
        if (current is OperationUi.InProgress) return

        val robot = fleet.value?.robots?.firstOrNull { it.id == robotId }
        val reason = if (robot == null) "El robot ya no figura en la flota."
        else OperationRules.blockReason(robot, clock(), requestInProgress = false)
        if (reason != null) {
            operations.update { it + (robotId to OperationUi.NotAllowed(reason)) }
            return
        }

        operations.update { it + (robotId to OperationUi.InProgress) }
        viewModelScope.launch {
            val outcome = repository.requestOperation(robotId)
            operations.update { it + (robotId to OperationUi.Finished(outcome)) }
        }
    }

    fun consultOperator() {
        if (operator.value.loading) return
        operator.value = OperatorUiState(loading = true, message = "Consultando operador...")
        viewModelScope.launch {
            val message = try {
                val info = repository.fetchOperator()
                "${info.origin}: ${info.name} (${info.username})"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "No se pudo consultar el operador: ${describeFailure(e)}"
            }
            operator.value = OperatorUiState(loading = false, message = message)
        }
    }

    private fun fleetStatusOf(snapshot: FleetSnapshot?, refresh: RefreshState): FleetStatus {
        val lastSuccess = snapshot?.lastSuccessAt
        val error = refresh.error
        return when {
            lastSuccess == null && error != null -> FleetStatus.ErrorNoData(error)
            lastSuccess == null -> FleetStatus.InitialLoading
            error != null -> FleetStatus.ErrorWithData(error, lastSuccess)
            snapshot.robots.isEmpty() -> FleetStatus.ConfirmedEmpty(lastSuccess)
            else -> FleetStatus.Content(lastSuccess)
        }
    }

    companion object {
        private const val KEY_SEARCH = "search"
        private const val KEY_FILTER = "filter"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as RobotMonitorApp
                RobotViewModel(app.repository, createSavedStateHandle())
            }
        }
    }
}
