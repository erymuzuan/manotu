package my.gimano.app.car

import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import my.gimano.app.core.car.CarManeuvers
import my.gimano.app.core.format.Lang
import my.gimano.app.core.nav.ManeuverFormatter
import my.gimano.app.nav.NavState
import java.util.TimeZone
import my.gimano.app.data.model.Maneuver as RouteManeuver

internal fun carManeuverStep(
    maneuver: RouteManeuver,
    lang: Lang,
    mode: String,
    cue: String? = null,
    icon: CarIcon? = null,
): Step {
    val turn = Maneuver.Builder(CarManeuvers.type(maneuver.type))
    icon?.let { turn.setIcon(it) }
    val step = Step.Builder(cue ?: ManeuverFormatter.instruction(maneuver, lang, mode))
        .setManeuver(turn.build())
    ManeuverFormatter.road(maneuver)?.let { step.setRoad(it) }
    return step.build()
}

/** The host uses these steps for the instrument cluster, independently of the centre-screen template. */
internal fun carTrip(nav: NavState, lang: Lang, nowMs: Long): Trip {
    val trip = Trip.Builder()
    if (nav.arrivedAtStop != null) return trip.build()
    val progress = nav.progress
    val next = progress?.nextManeuver
    if (nav.rerouting || progress == null || next == null) return trip.setLoading(true).build()

    val totalSeconds = progress.remainingS.coerceAtLeast(0.0)
    val stepSeconds = if (progress.remainingM > 0.0) {
        totalSeconds * (progress.distanceToNextM / progress.remainingM).coerceIn(0.0, 1.0)
    } else 0.0
    trip.addStep(carManeuverStep(next, lang, nav.mode.wire), carEstimate(progress.distanceToNextM, stepSeconds, nowMs))

    nav.destination?.let { destination ->
        if (destination.name.isNotBlank() || destination.address.isNotBlank()) {
            val end = Destination.Builder().setName(destination.name).setAddress(destination.address).build()
            trip.addDestination(end, carEstimate(progress.remainingM, totalSeconds, nowMs))
        }
    }
    return trip.build()
}

private fun carEstimate(metres: Double, seconds: Double, nowMs: Long): TravelEstimate {
    // Round estimates so successive location fixes with the same visible guidance can be coalesced.
    val remaining = (seconds / 5).toLong() * 5
    val arrival = DateTimeWithZone.create(((nowMs + (seconds * 1000).toLong()) / 5000) * 5000, TimeZone.getDefault())
    return TravelEstimate.Builder(carDistance(metres), arrival).setRemainingTimeSeconds(remaining).build()
}
