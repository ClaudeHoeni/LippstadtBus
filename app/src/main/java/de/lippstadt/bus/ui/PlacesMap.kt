package de.lippstadt.bus.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.doOnLayout
import de.lippstadt.bus.data.GeoCandidate
import de.lippstadt.bus.data.RouteLegInfo
import de.lippstadt.bus.data.RouteView
import de.lippstadt.bus.data.TransitConnection
import de.lippstadt.bus.data.WalkRoute
import de.lippstadt.bus.data.formatDistance
import de.lippstadt.bus.data.routeView
import org.osmdroid.views.overlay.Polyline
import de.lippstadt.bus.data.distanceMeters
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import java.io.File
import kotlin.math.cos
import kotlin.math.log2

private fun dotIcon(color: Int, sizePx: Int, strokeColor: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    setStroke(sizePx / 7, strokeColor)
    setSize(sizePx, sizePx)
}

/** Pfeil nach oben; der Marker dreht ihn in die Gehrichtung. */
private fun arrowIcon(context: Context, sizePx: Int): BitmapDrawable {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val s = sizePx.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    Canvas(bitmap).apply {
        paint.color = android.graphics.Color.WHITE
        drawCircle(s / 2, s / 2, s / 2, paint)
        paint.color = AppColors.Orange.toArgb()
        drawCircle(s / 2, s / 2, s * 0.44f, paint)
        paint.color = AppColors.Background.toArgb()
        drawPath(Path().apply {
            moveTo(s * 0.5f, s * 0.16f)
            lineTo(s * 0.74f, s * 0.74f)
            lineTo(s * 0.5f, s * 0.61f)
            lineTo(s * 0.26f, s * 0.74f)
            close()
        }, paint)
    }
    return BitmapDrawable(context.resources, bitmap)
}

private fun createMapView(context: Context): MapView {
    Configuration.getInstance().apply {
        userAgentValue = context.packageName
        osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
    }
    return MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
    }
}

/**
 * Zeichnet den Weg: Fahrten durchgezogen orange, Fußwege gestrichelt violett. Mit [walkBearing] sitzt am
 * Standort [user] (sonst am Start) ein Pfeil in Gehrichtung.
 */
private fun MapView.addRoute(legs: List<RouteLegInfo>, walkBearing: Float?, user: GeoPoint?) {
    val density = context.resources.displayMetrics.density
    val paths = legs.map { leg -> leg to leg.path.map { (la, lo) -> GeoPoint(la, lo) } }.filter { it.second.size > 1 }
    paths.forEach { (leg, points) ->
        val walk = leg.isWalk || leg.isTransfer
        overlays.add(Polyline(this).apply {
            setPoints(points)
            infoWindow = null
            setOnClickListener { _, _, _ -> false } // Tipp an die Karte durchreichen
            outlinePaint.color = (if (walk) AppColors.Violet else AppColors.OrangeDark).toArgb()
            outlinePaint.strokeWidth = 5 * density
            outlinePaint.strokeJoin = Paint.Join.ROUND
            if (walk) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(7 * density, 5 * density), 0f)
        })
    }
    val stops = paths.map { it.second.first() } + listOfNotNull(paths.lastOrNull()?.second?.last())
    // Start zuletzt, damit der Richtungspfeil nicht verdeckt wird
    stops.withIndex().reversed().forEach { (idx, gp) ->
        overlays.add(Marker(this).apply {
            position = if (idx == 0 && walkBearing != null && user != null) user else gp
            icon = when (idx) {
                0 -> if (walkBearing != null) {
                    // Flach auf der Karte: dreht sich mit ihr. osmdroid zählt die Drehung gegen den Uhrzeigersinn.
                    isFlat = true
                    rotation = -walkBearing
                    arrowIcon(context, (34 * density).toInt())
                } else {
                    dotIcon(AppColors.Success.toArgb(), (16 * density).toInt(), android.graphics.Color.WHITE)
                }
                stops.lastIndex -> dotIcon(AppColors.Pink.toArgb(), (18 * density).toInt(), android.graphics.Color.WHITE)
                else -> dotIcon(AppColors.Orange.toArgb(), (12 * density).toInt(), android.graphics.Color.WHITE)
            }
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> false } // Tipp an die Karte durchreichen
        })
    }
}

/** Rund zwei Straßenzüge in jede Richtung. */
private const val NEAR_RADIUS_M = 200.0

/** Zeigt den Nahbereich um den Standort [user] (sonst den Start) oder, ohne [near], den ganzen Weg. */
private fun MapView.fitRoute(legs: List<RouteLegInfo>, near: Boolean, user: GeoPoint?) = doOnLayout {
    val path = legs.flatMap { it.path }
    val size = minOf(width, height)
    val border = (40 * resources.displayMetrics.density).toInt()
    val overview = routeView(path, size - border) ?: return@doOnLayout
    val view = if (near) {
        RouteView(user?.latitude ?: path.first().first, user?.longitude ?: path.first().second, 2 * NEAR_RADIUS_M / size)
    } else {
        overview
    }
    val equatorMeters = 40_075_017.0
    val zoom = log2(equatorMeters * cos(Math.toRadians(view.lat)) / (TileSystem.getTileSize() * maxOf(view.metersPerPixel, 0.1)))
    controller.setZoom(minOf(zoom, 18.0))
    controller.setCenter(GeoPoint(view.lat, view.lon))
}

/** Dreht die Karte mit dem Handy: oben liegt, wohin man schaut. Ohne Kompass-Sensor bleibt Norden oben. */
@Composable
private fun RotateWithCompass(mapView: MapView) {
    val azimuth = rememberDeviceAzimuth() ?: 0f
    LaunchedEffect(azimuth) { mapView.mapOrientation = -azimuth }
}

/**
 * Kleine Karte des vorgeschlagenen Weges, Start im Nahbereich. 1. Tipp: Übersicht, 2. Tipp: große Karte,
 * 3. Tipp (auf die große Karte): schließt sie, hier steht dann wieder der Nahbereich.
 */
@Composable
fun RouteMiniMap(
    legs: List<RouteLegInfo>,
    walkBearing: Float?,
    userLat: Double?,
    userLon: Double?,
    onOpenBigMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mapView = remember { createMapView(context) }
    DisposableEffect(Unit) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }
    RotateWithCompass(mapView)
    var near by rememberSaveable { mutableStateOf(true) }
    val nextStep = if (near) "Übersicht" else "große Karte"
    val user = if (userLat != null && userLon != null) GeoPoint(userLat, userLon) else null
    // In der Übersicht den Ausschnitt nicht bei jeder Bewegung neu setzen
    LaunchedEffect(legs, near, user.takeIf { near }) { mapView.fitRoute(legs, near, user) }
    LaunchedEffect(legs, walkBearing, user) {
        mapView.overlays.clear()
        mapView.addRoute(legs, walkBearing, user)
        mapView.invalidate()
    }
    Box(modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp))) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        // Liegt über der Karte: fängt Tippen ab, damit das Scrollen der Seite nicht an der Karte hängen bleibt
        Box(Modifier.matchParentSize().clickable(onClickLabel = "$nextStep zeigen") {
            if (!near) onOpenBigMap()
            near = !near
        })
        Text(
            (if (near) "Nahbereich" else "Übersicht") + " · Tippen: $nextStep",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.Text,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.Card.copy(alpha = 0.85f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
        Text(
            "© OpenStreetMap",
            fontSize = 9.sp,
            color = AppColors.Background,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .background(Color.White.copy(alpha = 0.7f))
                .padding(horizontal = 4.dp)
        )
    }
}

/**
 * Vollbild-Karte (OpenStreetMap) mit eigenem Standort und ALLEN gefundenen Zielen als Marker.
 * Tippen auf einen Marker wählt dieses Ziel. Mit [route] zeigt sie statt des Fußwegs die Verbindung,
 * und Tippen auf eine freie Stelle schließt sie.
 */
@Composable
fun PlacesMapDialog(
    places: List<GeoCandidate>,
    selectedIndex: Int,
    userLat: Double?,
    userLon: Double?,
    walkRoute: WalkRoute?,
    route: TransitConnection?,
    walkBearing: Float?,
    onSelect: (Int) -> Unit,
    onViewportChanged: (lat: Double, lon: Double, radiusMeters: Int) -> Unit,
    onGoogleMaps: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.density
    val mapView = remember { createMapView(context).apply { setMultiTouchControls(true) } }
    val zoomedOnce = remember { booleanArrayOf(false) }
    val fittedRoute = remember { arrayOfNulls<TransitConnection>(1) }
    val viewportCallback = rememberUpdatedState(onViewportChanged)
    DisposableEffect(Unit) {
        // Beim Verschieben/Herauszoomen weitere Treffer im sichtbaren Bereich nachladen
        val listener = DelayedMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean = report()
            override fun onZoom(event: ZoomEvent?): Boolean = report()
            private fun report(): Boolean {
                if (!zoomedOnce[0]) return false
                val box = mapView.boundingBox
                val center = mapView.mapCenter
                val radius = distanceMeters(center.latitude, center.longitude, box.latNorth, box.lonEast).toInt()
                viewportCallback.value(center.latitude, center.longitude, radius)
                return false
            }
        }, 700)
        mapView.addMapListener(listener)
        onDispose { mapView.removeMapListener(listener) }
    }
    DisposableEffect(Unit) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        if (route != null) RotateWithCompass(mapView)
        Box(Modifier.fillMaxSize().background(AppColors.Background)) {
            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize(),
                update = { map ->
                    map.overlays.clear()
                    if (route != null) map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                            onClose()
                            return true
                        }
                        override fun longPressHelper(p: GeoPoint?): Boolean = false
                    }))
                    // Fußweg zum gewählten Ziel
                    if (route == null) walkRoute?.let { r ->
                        map.overlays.add(Polyline(map).apply {
                            setPoints(r.points.map { (la, lo) -> GeoPoint(la, lo) })
                            outlinePaint.color = AppColors.Orange.toArgb()
                            outlinePaint.strokeWidth = 7 * density
                            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        })
                    }
                    val points = mutableListOf<GeoPoint>()
                    places.forEachIndexed { idx, p ->
                        val gp = GeoPoint(p.lat, p.lon)
                        points += gp
                        val selected = idx == selectedIndex
                        map.overlays.add(Marker(map).apply {
                            position = gp
                            title = p.name
                            snippet = p.areaLabel
                            icon = dotIcon(
                                color = (if (selected) AppColors.Orange else AppColors.Pink).toArgb(),
                                sizePx = ((if (selected) 30 else 22) * density).toInt(),
                                strokeColor = android.graphics.Color.WHITE
                            )
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setOnMarkerClickListener { m, _ ->
                                m.showInfoWindow()
                                onSelect(idx)
                                true
                            }
                        })
                    }
                    if (userLat != null && userLon != null) {
                        val gp = GeoPoint(userLat, userLon)
                        points += gp
                        map.overlays.add(Marker(map).apply {
                            position = gp
                            title = "Mein Standort"
                            icon = dotIcon(AppColors.Success.toArgb(), (18 * density).toInt(), android.graphics.Color.WHITE)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        })
                    }
                    // Zuletzt, damit der Weg über den Zielmarkern liegt; Ausschnitt nur bei neuem Weg setzen
                    route?.let { r ->
                        val user = if (userLat != null && userLon != null) GeoPoint(userLat, userLon) else null
                        map.addRoute(r.legs, walkBearing, user)
                        if (fittedRoute[0] != r) {
                            fittedRoute[0] = r
                            map.fitRoute(r.legs, near = false, user)
                        }
                    }
                    if (!zoomedOnce[0]) map.post {
                        zoomedOnce[0] = true
                        if (route != null) {
                            // Ausschnitt setzt fitRoute
                        } else if (points.size >= 2) {
                            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, (60 * density).toInt())
                        } else if (points.size == 1) {
                            map.controller.setZoom(16.0)
                            map.controller.setCenter(points.first())
                        }
                    }
                    map.invalidate()
                }
            )

            // Kopfzeile
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Pill("✕ Schließen", onClick = onClose, filled = true)
                Spacer(Modifier.weight(1f))
                Pill("Google Maps", onClick = onGoogleMaps, filled = true, color = AppColors.Pink)
            }

            // Ausgewähltes Ziel
            places.getOrNull(selectedIndex)?.let { p ->
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(AppColors.Card)
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(AppColors.Orange, 10.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            p.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (p.areaLabel.isNotBlank()) {
                        Text(p.areaLabel, style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
                    }
                    Text(
                        if (route != null) "${route.summaryLines} · ab ${route.firstDepartureTime} · an ${route.finalArrivalTime}"
                        else walkRoute?.let { "🚶 Fußweg ${formatDistance(it.distanceMeters)} · ca. ${it.durationMinutes} Min" }
                            ?: "Fußweg wird berechnet …",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.Orange
                    )
                    Text(
                        if (route != null) "Karte antippen: zurück zum Nahbereich"
                        else "${places.size} Ziele markiert · Herauszoomen lädt weitere · Marker antippen zum Auswählen",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextMuted
                    )
                }
            }
        }
    }
}
