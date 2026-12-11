package ar.edu.dai.robotmonitor.data

/** Reglas de negocio de la flota. Funciones puras: no dependen de Android, se pueden testear con JUnit. */
object OperationRules {
    const val MIN_BATTERY = 20
    const val MAX_TELEMETRY_AGE_MS = 30_000L

    /** Crítico: estado ERROR o batería estrictamente inferior al 20 %. */
    fun isCritical(robot: Robot): Boolean =
        robot.status == "ERROR" || robot.battery < MIN_BATTERY

    /**
     * Devuelve el motivo por el que NO se puede solicitar una operación, o null si se puede.
     * Las cuatro condiciones deben cumplirse simultáneamente.
     */
    fun blockReason(robot: Robot, now: Long, requestInProgress: Boolean): String? {
        val ageMs = now - robot.updatedAt
        return when {
            requestInProgress -> "Ya hay una solicitud en curso para este robot."
            robot.status != "IDLE" -> "El robot no está disponible: estado ${robot.status} (se requiere IDLE)."
            robot.battery < MIN_BATTERY -> "Batería insuficiente: ${robot.battery} % (mínimo $MIN_BATTERY %)."
            ageMs > MAX_TELEMETRY_AGE_MS ->
                "Telemetría desactualizada: ${ageMs / 1000} s (máximo ${MAX_TELEMETRY_AGE_MS / 1000} s). Actualizá la flota."
            else -> null
        }
    }
}
