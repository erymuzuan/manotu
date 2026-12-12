package my.gimano.app.car

import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver as CarManeuver
import my.gimano.app.core.format.Lang
import my.gimano.app.core.geo.GeoPoint
import my.gimano.app.core.nav.NavProgress
import my.gimano.app.data.model.Maneuver
import my.gimano.app.nav.NavDestination
import my.gimano.app.nav.NavState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarTripTest {
    private val destination = NavDestination("3 Damansara", "", GeoPoint(3.129, 101.627), null)
    private val state = NavState(active = true, destination = destination, progress = NavProgress(
        snapped = destination.point, bearing = 0.0, distanceAlongM = 100.0, distanceFromRouteM = 0.0,
        remainingM = 600.0, remainingS = 60.0, nextManeuverIndex = 1,
        nextManeuver = Maneuver("ramp_left", streetName = "E1"), distanceToNextM = 250.0,
        thenManeuver = Maneuver("right"), arrived = false,
    ))
    private val now = 1_800_000_000_000L

    @Test fun sendsTheUpcomingTurnAndItsOwnDistanceToTheHost() {
        val trip = carTrip(state, Lang.EN, now)
        val step = trip.steps.single()
        assertEquals(CarManeuver.TYPE_ON_RAMP_NORMAL_LEFT, step.maneuver!!.type)
        assertEquals("E1", step.road.toString())
        assertEquals(Distance.create(250.0, Distance.UNIT_METERS), trip.stepTravelEstimates.single().remainingDistance)
        assertEquals(25L, trip.stepTravelEstimates.single().remainingTimeSeconds)
        assertEquals(60L, trip.destinationTravelEstimates.single().remainingTimeSeconds)
    }

    @Test fun replacesTheStepAsNavigationProgresses() {
        val progress = state.progress!!.copy(nextManeuverIndex = 2, nextManeuver = Maneuver("right"), distanceToNextM = 50.0)
        val trip = carTrip(state.copy(progress = progress), Lang.EN, now)
        assertEquals(CarManeuver.TYPE_TURN_NORMAL_RIGHT, trip.steps.single().maneuver!!.type)
        assertEquals(Distance.create(50.0, Distance.UNIT_METERS), trip.stepTravelEstimates.single().remainingDistance)
    }

    @Test fun clearsTheStepWhileReroutingWaitingForProgressOrPausedAtAStop() {
        val rerouting = carTrip(state.copy(rerouting = true), Lang.EN, now)
        val waiting = carTrip(state.copy(progress = null), Lang.EN, now)
        val paused = carTrip(state.copy(arrivedAtStop = destination), Lang.EN, now)
        assertTrue(rerouting.isLoading)
        assertTrue(waiting.isLoading)
        assertFalse(paused.isLoading)
        assertTrue(listOf(rerouting, waiting, paused).all { it.steps.isEmpty() && it.stepTravelEstimates.isEmpty() })
    }
}
