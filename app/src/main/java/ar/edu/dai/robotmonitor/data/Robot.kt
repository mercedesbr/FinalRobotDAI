package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.local.RobotEntity
import ar.edu.dai.robotmonitor.remote.RobotDto

/** Modelo que usa la app. Independiente del contrato HTTP (DTO) y de la tabla (Entity). */
data class Robot(
    val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long // Epoch ms en que se generó la muestra de telemetría.
)

/** Flota guardada localmente y momento de la última consulta exitosa (null = nunca). */
data class FleetSnapshot(
    val robots: List<Robot>,
    val lastSuccessAt: Long?
)

fun RobotDto.toEntity() = RobotEntity(id, name, sector, battery, status, updatedAt)

fun RobotEntity.toDomain() = Robot(id, name, sector, battery, status, updatedAt)
