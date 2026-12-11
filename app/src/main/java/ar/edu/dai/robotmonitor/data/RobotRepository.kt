package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.local.RobotDao
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.remote.ApiClient
import com.google.gson.JsonParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

/** Resultado de una solicitud operativa. Aceptada no significa ejecutada físicamente. */
sealed interface OperationOutcome {
    data class Accepted(val detail: String) : OperationOutcome
    data class Rejected(val detail: String) : OperationOutcome
    /** No hubo respuesta válida: no se sabe si el pedido llegó al robot. */
    data class Unknown(val reason: String) : OperationOutcome
}

data class OperatorInfo(val origin: String, val name: String, val username: String)

/**
 * Única puerta de acceso a los datos. Room es la fuente de verdad de la flota;
 * la red solo la actualiza.
 */
class RobotRepository(
    private val dao: RobotDao,
    private val client: ApiClient,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    val fleet: Flow<FleetSnapshot> = combine(
        dao.observarTodos(),
        dao.observarUltimaSincronizacion()
    ) { robots, lastSuccessAt ->
        FleetSnapshot(robots.map { it.toDomain() }, lastSuccessAt)
    }

    /**
     * Consulta la flota completa y reemplaza la copia local de forma atómica.
     * Si falla, lanza la excepción y Room conserva los últimos datos válidos.
     */
    suspend fun refreshFleet() {
        val robots = client.api.obtenerRobots()
        dao.reemplazarFlota(robots.map { it.toEntity() }, now())
    }

    /** Envía la solicitud una sola vez. Nunca reintenta automáticamente. */
    suspend fun requestOperation(robotId: String): OperationOutcome = try {
        val reply = client.api.solicitarOperacion(robotId)
        if (reply.accepted) OperationOutcome.Accepted(reply.detail)
        else OperationOutcome.Rejected(reply.detail)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        OperationOutcome.Unknown(describeFailure(e))
    }

    /** Consulta auxiliar del directorio ficticio. El origen depende de mock_config.json. */
    suspend fun fetchOperator(): OperatorInfo {
        val publico = client.operatorSource() == OperatorSource.PUBLIC
        val origin = if (publico) "HTTPS público" else "Mock local"
        val api = if (publico) client.publicOperator else client.mockOperator
        val dto = api.consultarOperador()
        return OperatorInfo(origin, dto.name, dto.username)
    }
}

/** Traduce los tipos de falla de red a un mensaje comprensible para el operador. */
fun describeFailure(e: Throwable): String = when (e) {
    is HttpException -> "el servidor respondió con error HTTP ${e.code()}"
    is SocketTimeoutException -> "tiempo de espera agotado, sin respuesta"
    is IOException -> "falla de comunicación (${e.message})"
    is JsonParseException -> "respuesta con formato inválido"
    else -> "error inesperado (${e.message})"
}
