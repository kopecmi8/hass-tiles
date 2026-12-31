package io.github.kopecmi8.hasstiles.data

/** Bits of a vacuum's supported_features, as in Home Assistant's VacuumEntityFeature. */
internal object VacuumFeature {
    const val PAUSE = 4
    const val STOP = 8
    const val RETURN_HOME = 16
    const val FAN_SPEED = 32
    const val STATUS = 128
    const val LOCATE = 512
    const val CLEAN_SPOT = 1024
    const val STATE = 4096
    const val START = 8192
    const val CLEAN_AREA = 16384
}

/** Bits of a lawn mower's supported_features, as in Home Assistant's LawnMowerEntityFeature. */
internal object MowerFeature {
    const val START_MOWING = 1
    const val PAUSE = 2
    const val DOCK = 4
    const val STOP = 8
}
