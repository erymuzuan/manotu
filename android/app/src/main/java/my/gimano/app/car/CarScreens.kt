package my.gimano.app.car

import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.versioning.CarAppApiLevels
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.car.app.navigation.model.RoutePreviewNavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.material.icons.filled.Navigation
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import my.gimano.app.R
import my.gimano.app.core.car.CarManeuvers
import my.gimano.app.core.car.CarNavigationIntent
import my.gimano.app.core.car.CarRules
import my.gimano.app.core.format.Formatters
import my.gimano.app.core.geo.GeoMath
import my.gimano.app.core.geo.GeoPoint
import my.gimano.app.core.nav.ArrivalText
import my.gimano.app.core.nav.ManeuverFormatter
import my.gimano.app.core.nav.NavigationTracker
import my.gimano.app.core.nav.RouteGeometry
import my.gimano.app.core.safety.RestrictedZone
import my.gimano.app.data.model.CreateReportRequest
import my.gimano.app.data.model.LatLngDto
import my.gimano.app.data.model.PlaceSummary
import my.gimano.app.data.model.RouteRequest
import my.gimano.app.nav.NavDestination
import my.gimano.app.nav.NavState
import my.gimano.app.ui.common.Labels
import java.util.TimeZone


/** Not agreed on the phone yet: "Buka Manotu di telefon untuk bermula" + "Faham" (docs/driving.md §5). */
class CarAgreementScreen(private val s: ManotuCarSession) : Screen(s.carContext) {
    override fun onGetTemplate(): Template = agreementTemplate(s) {
        // Agreed on the phone meanwhile → straight to "Ke mana?"; otherwise the message stays.
        if (s.agreed()) { screenManager.push(s.navigationIntentScreen() ?: CarHomeScreen(s)); finish() } else invalidate()
    }
}

internal fun agreementTemplate(s: ManotuCarSession, onGotIt: () -> Unit): Template = MessageTemplate.Builder(s.str(R.string.car_open_phone))
    .setTitle(s.str(R.string.app_name))
    .setHeaderAction(Action.APP_ICON)
    .addAction(Action.Builder().setTitle(s.str(R.string.car_got_it)).setOnClickListener(onGotIt).build())
    .build()

/** "Ke mana?": Rumah, Kerja, favourites and recents from this phone (≤ 6 rows while driving). */
class CarHomeScreen(private val s: ManotuCarSession) : Screen(s.carContext) {
    private var rows: List<NavDestination>? = null

    init {
        lifecycleScope.launch {
            val saved = runCatching { s.c.local.savedPlacesNow() }.getOrDefault(emptyList())
                .sortedWith(compareBy({ when (it.kind) { "home" -> 0; "work" -> 1; else -> 2 } }, { it.sortOrder }))
            val recents = runCatching { s.c.local.recents.first() }.getOrDefault(emptyList())
            val label = { k: String, n: String -> when (k) { "home" -> s.str(R.string.car_home); "work" -> s.str(R.string.car_work); else -> n } }
            val list = saved.map { NavDestination(label(it.kind, it.name), it.address, GeoPoint(it.lat, it.lng), it.placeId) } +
                recents.map { NavDestination(it.name, it.address, GeoPoint(it.lat, it.lng), it.placeId) }
            rows = list.distinctBy { "${(it.point.lat * 1e4).toInt()}:${(it.point.lng * 1e4).toInt()}" }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        // The agreement may be withdrawn (or reset) while the car is connected: never offer a drive without it.
        if (!s.agreed()) return agreementTemplate(s) { invalidate() }
        val b = PlaceListNavigationTemplate.Builder().setTitle(s.str(R.string.car_where_to)).setHeaderAction(Action.APP_ICON)
            .setActionStrip(ActionStrip.Builder().addAction(Action.Builder().setTitle(s.str(R.string.car_search))
                .setOnClickListener { screenManager.push(CarSearchScreen(s)) }.build()).build())
        val r = rows ?: return b.setLoading(true).build()
        val limit = runCatching { carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST) }
            .getOrDefault(CarRules.MAX_ROWS_DRIVING).coerceAtMost(CarRules.MAX_ROWS_DRIVING)
        val items = ItemList.Builder()
        if (r.isEmpty()) items.setNoItemsMessage(s.str(R.string.car_nothing_saved))
        r.take(limit).forEach { d -> items.addItem(placeRow(s, d) { screenManager.push(CarRoutePreviewScreen(s, d)) }) }
        return b.setItemList(items.build()).build()
    }
}

/** Search (the host shows the keyboard only when parked). */
class CarSearchScreen(private val s: ManotuCarSession, private val initialQuery: String = "") : Screen(s.carContext) {
    private var searchText = initialQuery
    private var results: List<PlaceSummary> = emptyList()
    private var loading = false
    private var job: Job? = null

    init { if (initialQuery.isNotBlank()) search(initialQuery, true) }

    private fun search(q: String, now: Boolean) {
        searchText = q
        job?.cancel()
        if (q.isBlank()) { results = emptyList(); loading = false; invalidate(); return }
        job = lifecycleScope.launch {
            if (!now) delay(400)
            loading = true; invalidate()
            val here = s.myLocation.value?.point
            val queries = if (initialQuery.isNotBlank()) CarNavigationIntent.searchQueries(q) else listOf(q)
            results = try {
                queries.firstNotNullOfOrNull { query ->
                    s.c.repo.search(query, here?.lat, here?.lng, CarRules.MAX_ROWS_DRIVING).takeIf { it.isNotEmpty() }
                }.orEmpty()
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            loading = false; invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val b = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) = search(searchText, false)
            override fun onSearchSubmitted(searchText: String) = search(searchText, true)
        }).setHeaderAction(Action.BACK).setInitialSearchText(searchText).setShowKeyboardByDefault(initialQuery.isBlank()).setSearchHint(s.str(R.string.car_where_to))
        val intentResults = if (initialQuery.isNotBlank()) ListTemplate.Builder()
            .setTitle(initialQuery).setHeaderAction(Action.BACK) else null
        // SearchTemplate initial text is retained by some hosts across consecutive voice requests.
        // An intent already supplies the query: show its results with an explicit, refreshed title.
        if (loading) return intentResults?.setLoading(true)?.build() ?: b.setLoading(true).build()
        val items = ItemList.Builder().setNoItemsMessage(s.str(R.string.car_no_results))
        results.take(CarRules.MAX_ROWS_DRIVING).forEach { p ->
            val d = NavDestination(p.name, p.address, GeoPoint(p.lat, p.lng), p.id.takeUnless { it.startsWith("pin:") })
            items.addItem(placeRow(s, d) { screenManager.push(CarRoutePreviewScreen(s, d)) })
        }
        val list = items.build()
        return intentResults?.setSingleList(list)?.build() ?: b.setItemList(list).build()
    }
}

/** Route choice: up to 3 routes, "Tanpa tol" / "Tol RM 2.10"; "Mula" starts the drive. */
class CarRoutePreviewScreen(private val s: ManotuCarSession, private val dest: NavDestination) : Screen(s.carContext) {
    private var failed = false
    /** The preview this screen published (selection changes copy it, keeping [CarPreview.owner]). */
    private var mine: CarPreview? = null
    private var current: CarPreview? = null

    init {
        lifecycleScope.launch {
            val here = s.myLocation.value?.point ?: runCatching { s.c.locations.lastKnown() }.getOrNull()?.point
            if (here == null) { CarToast.makeText(carContext, s.str(R.string.car_no_location), CarToast.LENGTH_LONG).show(); failed = true; invalidate(); return@launch }
            val req = RouteRequest(LatLngDto(here.lat, here.lng), dest.toDto(), vehicle = s.c.settings.current.vehicle, alternatives = 2)
            val routes = runCatching { s.c.repo.routes(req) }.getOrDefault(emptyList()).take(CarRules.MAX_ROUTES)
            if (routes.isEmpty()) failed = true else {
                val loaded = CarPreview(dest, req, routes)
                mine = loaded
                current = loaded
                s.preview.value = loaded
            }
            invalidate()
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                // Only this screen's own preview: a later screen to the same place must keep its routes (seen on the DHU).
                if (s.preview.value?.let { it === mine || it.owner === mine } == true && !s.c.navigation.state.value.active) s.preview.value = null
            }
        })
    }

    override fun onGetTemplate(): Template {
        val b = RoutePreviewNavigationTemplate.Builder().setTitle(dest.name).setHeaderAction(Action.BACK)
        // The screen owns its rows; session.preview only controls the shared map surface.
        val p = current
        if (p == null) {
            if (!failed) return if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7)
                MapWithContentTemplate.Builder().setContentTemplate(ListTemplate.Builder()
                    .setTitle(dest.name).setHeaderAction(Action.BACK).setLoading(true).build()).build()
                else b.setLoading(true).build()
            return MessageTemplate.Builder(s.str(R.string.car_no_route)).setTitle(dest.name).setHeaderAction(Action.BACK).build()
        }
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            val rows = ItemList.Builder()
            p.routes.forEachIndexed { index, route ->
                val title = android.text.SpannableString("  ·  ${Formatters.distance(route.distanceM)}")
                title.setSpan(androidx.car.app.model.DurationSpan.create(route.effectiveDurationS.toLong()), 0, 1, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                rows.addItem(Row.Builder().setTitle(title)
                    .addText(listOfNotNull(CarRules.tollLabel(route, s.lang), CarRules.shortVia(route.summary, s.lang)).joinToString(" · "))
                    .addAction(Action.Builder().setTitle(s.str(R.string.car_go))
                        .setIcon(CarIcon.Builder(IconCompat.createWithBitmap(
                            CarIcons.render(androidx.compose.material.icons.Icons.Filled.Navigation, 96, androidx.compose.ui.graphics.Color.White)))
                            .build()).setOnClickListener {
                        current = p.select(index)
                        s.preview.value = current
                        s.start(current!!)
                    }.build()).build())
            }
            return MapWithContentTemplate.Builder().setContentTemplate(ListTemplate.Builder()
                .setTitle(dest.name).setHeaderAction(Action.BACK).setSingleList(rows.build()).build()).build()
        }
        val items = ItemList.Builder()
        p.routes.forEach { r ->
            // The host requires a duration / distance span on every route row: it formats the time itself.
            val title = android.text.SpannableString("  ·  ${Formatters.distance(r.distanceM)}")
            title.setSpan(androidx.car.app.model.DurationSpan.create(r.effectiveDurationS.toLong()), 0, 1, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            items.addItem(Row.Builder().setTitle(title)
                .addText(listOfNotNull(CarRules.tollLabel(r, s.lang), CarRules.shortVia(r.summary, s.lang)).joinToString(" · ")).build())
        }
        items.setSelectedIndex(p.selected)
        items.setOnSelectedListener { i ->
            current = p.select(i)
            s.preview.value = current
            invalidate()
        }
        return b.setItemList(items.build())
            .setNavigateAction(Action.Builder().setTitle(s.str(R.string.car_go)).setOnClickListener { s.start(current ?: p) }.build())
            .build()
    }
}

/** Navigating: our map on the surface, RoutingInfo + TravelEstimate from the phone's drive; Lapor and Tamat. */
class CarNavigationScreen(private val s: ManotuCarSession) : Screen(s.carContext) {
    private var nav: NavState = s.c.navigation.state.value
    private var lastStepKey: Any? = null
    private var lastInvalidateMs = 0L
    private var geometryFor: String? = null
    private var endInfo: Pair<GeoPoint, Double>? = null

    fun onNav(n: NavState) {
        if (lifecycle.currentState == androidx.lifecycle.Lifecycle.State.DESTROYED) return
        nav = n
        val key = listOf(n.progress?.nextManeuverIndex, n.rerouting, n.arrived, n.arrivedAtStop?.name)
        val now = android.os.SystemClock.elapsedRealtime()
        // NavigationTemplate updates are cheap, but once a second (or at once on a new step) is plenty.
        if (key != lastStepKey || now - lastInvalidateMs >= 1_000) {
            lastStepKey = key; lastInvalidateMs = now
            invalidate()
        }
    }

    private fun arrivalLine(): String? {
        val r = nav.route ?: return null
        if (geometryFor != r.id) {
            geometryFor = r.id
            endInfo = runCatching {
                val g = RouteGeometry(my.gimano.app.core.geo.Polyline.decode(r.polyline))
                g.points.last() to GeoMath.bearingDeg(g.pointAt(g.lengthM - 20).first, g.points.last())
            }.getOrNull()
        }
        val (end, travel) = endInfo ?: return null
        return ArrivalText.line(r.arrival, end, travel, nav.destination?.point, s.lang)
    }

    override fun onGetTemplate(): Template {
        val n = nav
        val actions = ActionStrip.Builder()
            .apply { if (!n.simulated) addAction(Action.Builder().setTitle(s.str(R.string.car_report)).setOnClickListener { screenManager.push(CarReportScreen(s)) }.build()) }
            .addAction(Action.Builder().setTitle(s.str(R.string.car_end)).setOnClickListener { s.c.navigation.stop() }.build())
            .build()
        val mapActions = ActionStrip.Builder().addAction(Action.PAN)
            .addAction(Action.Builder().setIcon(CarIcon.Builder(IconCompat.createWithBitmap(
                CarIcons.render(androidx.compose.material.icons.Icons.Filled.Navigation, 96, androidx.compose.ui.graphics.Color.White))).build())
                .setOnClickListener { s.surface.recenter() }.build())
            .build()
        val b = NavigationTemplate.Builder().setActionStrip(actions).setMapActionStrip(mapActions)
            .setPanModeListener { }
        // Arrived: "Anda sudah tiba", the place, and which side the entrance is (no report button in the car).
        if (n.arrived) {
            val info = MessageInfo.Builder(s.str(R.string.arrived)).setText(listOfNotNull(n.destination?.name, arrivalLine()).joinToString("\n"))
                .setImage(CarIcons.maneuver("arrive")).build()
            return b.setNavigationInfo(info).setActionStrip(ActionStrip.Builder()
                .addAction(Action.Builder().setTitle(s.str(R.string.done)).setOnClickListener { s.c.navigation.stop() }.build()).build()).build()
        }
        n.arrivedAtStop?.let { st ->
            val info = MessageInfo.Builder(s.str(R.string.arrived_at_stop, st.name)).build()
            return b.setNavigationInfo(info).setActionStrip(ActionStrip.Builder()
                .addAction(Action.Builder().setTitle(s.str(R.string.continue_drive)).setOnClickListener { s.c.navigation.continueAfterStop() }.build()).build()).build()
        }
        val p = n.progress
        val next = p?.nextManeuver
        if (p == null || next == null || n.rerouting) return b.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build()).build()

        val routing = RoutingInfo.Builder().setCurrentStep(step(next.type, next), distance(p.distanceToNextM))
        p.thenManeuver?.takeIf { NavigationTracker.showThen(next, it) }?.let { routing.setNextStep(step(it.type, it)) }
        b.setNavigationInfo(routing.build())
        val arrive = DateTimeWithZone.create(System.currentTimeMillis() + (p.remainingS * 1000).toLong(), TimeZone.getDefault())
        b.setDestinationTravelEstimate(TravelEstimate.Builder(distance(p.remainingM), arrive)
            .setRemainingTimeSeconds(p.remainingS.toLong().coerceAtLeast(0)).build())
        return b.build()
    }

    private fun step(type: String, m: my.gimano.app.data.model.Maneuver): Step {
        // docs/driving.md §5: the final step says where the entrance is.
        val cue = if (type == "arrive") arrivalLine() ?: ManeuverFormatter.instruction(m, s.lang, nav.mode.wire)
            else ManeuverFormatter.instruction(m, s.lang, nav.mode.wire)
        val sb = Step.Builder(cue).setManeuver(Maneuver.Builder(CarManeuvers.type(type)).setIcon(CarIcons.maneuver(type)).build())
        ManeuverFormatter.road(m)?.let { sb.setRoad(it) }
        return sb.build()
    }

    private fun distance(m: Double): Distance = carDistance(m)
}

internal fun carDistance(m: Double): Distance = when {
    m >= 1_000 -> Distance.create(Math.round(m / 100) / 10.0, Distance.UNIT_KILOMETERS)
    else -> Distance.create(Formatters.navDistance(m).substringBefore(" ").toDoubleOrNull() ?: m, Distance.UNIT_METERS)
}

/**
 * A place row on the car. The host requires non-browsable place rows to carry a DistanceSpan: the distance from here
 * (computed on the phone) when the location is known, else the row is marked browsable (it opens the route choice).
 */
internal fun placeRow(s: ManotuCarSession, d: NavDestination, onClick: () -> Unit): Row {
    val b = Row.Builder().setTitle(d.name).setOnClickListener(onClick)
    val here = s.myLocation.value?.point
    if (here != null) {
        val text = android.text.SpannableString(if (d.address.isBlank()) " " else "  ·  ${d.address}")
        text.setSpan(androidx.car.app.model.DistanceSpan.create(carDistance(GeoMath.distanceM(here, d.point))), 0, 1,
            android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        b.addText(text)
    } else {
        d.address.takeIf { it.isNotBlank() }?.let { b.addText(it) }
        b.setBrowsable(true)
    }
    return b.build()
}

/** "Lapor": six types, one tap. Never sent inside a restricted area; nothing sent without the terms agreed on the phone. */
class CarReportScreen(private val s: ManotuCarSession) : Screen(s.carContext) {
    override fun onGetTemplate(): Template {
        val items = ItemList.Builder()
        TYPES.forEach { t ->
            items.addItem(GridItem.Builder().setTitle(s.str(Labels.reportType(t))).setImage(CarIcons.report(t), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener { send(t) }.build())
        }
        return GridTemplate.Builder().setTitle(s.str(R.string.car_report)).setHeaderAction(Action.BACK).setSingleList(items.build()).build()
    }

    private fun send(type: String) {
        if (s.c.navigation.state.value.simulated) return
        val nav = s.c.navigation.state.value
        val fix = nav.fix ?: s.myLocation.value
        val p = fix?.takeIf { System.currentTimeMillis() - it.timeMs < 120_000 }?.point
        screenManager.pop()
        when {
            p == null -> s.toast(s.str(R.string.report_needs_location))
            // docs/safety.md §4 / driving.md §5: refused inside a restricted area, and nothing is sent.
            s.c.restricted.zone(p) == RestrictedZone.BLOCKED -> CarToast.makeText(carContext, s.str(R.string.restricted_report_blocked), CarToast.LENGTH_LONG).show()
            !s.c.terms.accepted() -> s.toast(s.str(R.string.car_open_phone))
            else -> s.c.scope.launch {
                val ok = runCatching { s.c.repo.createReport(CreateReportRequest(type, null, p.lat, p.lng, fix.bearing?.toDouble(), null)) }
                    .onSuccess { r -> runCatching { my.gimano.app.data.places.ContributionLog(s.c.db.outbox()).report(r.id, r.type) } }.isSuccess
                s.toast(s.str(if (ok) R.string.report_sent else R.string.report_failed))
            }
        }
    }

    companion object {
        val TYPES = listOf("traffic", "police", "accident", "hazard", "closure", "blocked_lane")
    }
}

