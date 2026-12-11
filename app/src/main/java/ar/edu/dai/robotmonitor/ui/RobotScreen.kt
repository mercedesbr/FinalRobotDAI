package ar.edu.dai.robotmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ar.edu.dai.robotmonitor.data.OperationOutcome
import ar.edu.dai.robotmonitor.data.OperationRules
import ar.edu.dai.robotmonitor.data.Robot

/**
 * Pantalla sin estado propio: dibuja el RobotUiState y avisa las acciones al ViewModel.
 * No accede a Retrofit ni a Room.
 */
@Composable
fun RobotScreen(
    state: RobotUiState,
    now: Long,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (FleetFilter) -> Unit,
    onRequestOperation: (String) -> Unit,
    onConsultOperator: () -> Unit
) {
    Scaffold { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Robot Operations Monitor", style = MaterialTheme.typography.headlineSmall)
                Text("DAI · Proyecto base", style = MaterialTheme.typography.labelMedium)
            }
            item {
                OperatorCard(state.operator, onConsultOperator)
            }
            item {
                OutlinedTextField(value = state.search, onValueChange = onSearchChange,
                    label = { Text("Buscar por nombre o ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
            }
            item {
                FilterSelector(state.filter, onFilterChange)
            }
            item {
                Button(onClick = onRefresh, enabled = !state.isRefreshing,
                    modifier = Modifier.fillMaxWidth()) { Text("Actualizar") }
                if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                FleetStatusText(state.fleetStatus, now)
            }
            item {
                val label = if (state.filter == FleetFilter.CRITICAL) "Robots críticos" else "Robots"
                Text("$label: ${state.robots.size} de ${state.totalRobots}",
                    style = MaterialTheme.typography.titleMedium)
                if (state.robots.isEmpty() && state.totalRobots > 0) {
                    Text("Ningún robot coincide con el filtro o la búsqueda.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            items(state.robots, key = { it.id }) { robot ->
                val operation = state.operations[robot.id]
                RobotCard(
                    robot = robot,
                    now = now,
                    operation = operation,
                    blockReason = OperationRules.blockReason(
                        robot, now, requestInProgress = operation is OperationUi.InProgress
                    ),
                    onOperation = { onRequestOperation(robot.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSelector(selected: FleetFilter, onFilterChange: (FleetFilter) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == FleetFilter.ALL,
            onClick = { onFilterChange(FleetFilter.ALL) },
            label = { Text("Todos") }
        )
        FilterChip(
            selected = selected == FleetFilter.CRITICAL,
            onClick = { onFilterChange(FleetFilter.CRITICAL) },
            label = { Text("Críticos (ERROR o batería < 20 %)") }
        )
    }
}

@Composable
private fun OperatorCard(operator: OperatorUiState, onConsult: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Operador", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = onConsult, enabled = !operator.loading) {
                Text("Consultar operador")
            }
            if (operator.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(operator.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FleetStatusText(status: FleetStatus, now: Long) {
    val errorColor = MaterialTheme.colorScheme.error
    when (status) {
        FleetStatus.InitialLoading ->
            Text("Cargando flota por primera vez...")
        is FleetStatus.Content ->
            Text("Flota actualizada hace ${secondsSince(status.lastSuccessAt, now)} s")
        is FleetStatus.ConfirmedEmpty ->
            Text("Flota vacía confirmada: el servidor informó que no hay robots " +
                "(hace ${secondsSince(status.lastSuccessAt, now)} s).")
        is FleetStatus.ErrorNoData ->
            Text("No se pudo obtener la flota y no hay datos guardados: ${status.reason}.",
                color = errorColor)
        is FleetStatus.ErrorWithData ->
            Text("No se pudo actualizar: ${status.reason}. Se muestran los últimos datos " +
                "guardados, de hace ${secondsSince(status.lastSuccessAt, now)} s.",
                color = errorColor)
    }
}

@Composable
private fun RobotCard(
    robot: Robot,
    now: Long,
    operation: OperationUi?,
    blockReason: String?,
    onOperation: () -> Unit
) {
    val inProgress = operation is OperationUi.InProgress
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${robot.id} · ${robot.name}", style = MaterialTheme.typography.titleMedium)
            if (OperationRules.isCritical(robot)) {
                Text("⚠ CRÍTICO", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge)
            }
            Text("Sector: ${robot.sector}")
            Text("Batería: ${robot.battery}% · Estado: ${robot.status}")
            LinearProgressIndicator(progress = (robot.battery / 100f).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxWidth())
            Text("Antigüedad de la telemetría: ${secondsSince(robot.updatedAt, now)} s",
                style = MaterialTheme.typography.bodySmall)
            Button(onClick = onOperation, enabled = blockReason == null, modifier = Modifier.fillMaxWidth()) {
                Text(if (inProgress) "Solicitud en curso..." else "Solicitar operación")
            }
            // Motivo visible cuando no se permite solicitar (salvo "en curso", que ya lo dice el botón).
            if (blockReason != null && !inProgress) {
                Text("No se puede solicitar: $blockReason",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (operation != null) OperationText(operation)
        }
    }
}

@Composable
private fun OperationText(operation: OperationUi) {
    val (text, color) = when (operation) {
        OperationUi.InProgress ->
            "Solicitud enviada, esperando respuesta..." to Color.Unspecified
        is OperationUi.NotAllowed ->
            "Solicitud no enviada: ${operation.reason}" to MaterialTheme.colorScheme.error
        is OperationUi.Finished -> when (val o = operation.outcome) {
            is OperationOutcome.Accepted ->
                "Última solicitud aceptada por el gateway (${o.detail}). " +
                    "La aceptación no confirma la ejecución física." to Color(0xFF2E7D32)
            is OperationOutcome.Rejected ->
                "Última solicitud rechazada explícitamente: ${o.detail}." to MaterialTheme.colorScheme.error
            is OperationOutcome.Unknown ->
                "Resultado desconocido: ${o.reason}. No se sabe si el pedido llegó; " +
                    "no se reenvía automáticamente." to Color(0xFFB26A00)
        }
    }
    Text(text, color = color, style = MaterialTheme.typography.bodySmall)
}

private fun secondsSince(epochMs: Long, now: Long): Long =
    ((now - epochMs) / 1000L).coerceAtLeast(0)
