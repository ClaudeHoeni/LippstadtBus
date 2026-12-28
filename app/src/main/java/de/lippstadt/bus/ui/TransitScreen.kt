package de.lippstadt.bus.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import de.lippstadt.bus.SystemActions
import de.lippstadt.bus.TransitViewModel
import de.lippstadt.bus.data.CompassFilter
import de.lippstadt.bus.data.NavTarget
import de.lippstadt.bus.data.RouteLegInfo
import de.lippstadt.bus.data.TransitConnection
import de.lippstadt.bus.data.bearingDegrees
import de.lippstadt.bus.data.buildLegAnnouncement
import de.lippstadt.bus.data.buildTransferOrWalkWarningText
import de.lippstadt.bus.data.delayLabel
import de.lippstadt.bus.data.distanceMeters
import de.lippstadt.bus.data.directionName
import de.lippstadt.bus.data.firstStepText
import de.lippstadt.bus.data.firstWalkBearing
import de.lippstadt.bus.data.formatDistance
import de.lippstadt.bus.data.transferLabel

private val QUICK_QUERIES = listOf("Nächste Haltestelle", "Zum Bahnhof", "Bäckerei", "Apotheke", "Supermarkt")

@Composable
fun TransitScreen(vm: TransitViewModel, voiceTrigger: Int) {
    val context = LocalContext.current
    var pendingVoice by rememberSaveable { mutableStateOf(false) }
    var askedLocation by rememberSaveable { mutableStateOf(false) }
    var showMapChoice by remember { mutableStateOf(false) }
    var showOsmMap by remember { mutableStateOf(false) }
    // true: große Karte zeigt die vorgeschlagene Verbindung (aus der Vorschaukarte geöffnet) statt des Fußwegs
    var mapShowsRoute by remember { mutableStateOf(false) }

    fun hasAudio() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (vm.hasLocationPermission()) vm.refreshLocation()
        if (pendingVoice) {
            pendingVoice = false
            if (perms[Manifest.permission.RECORD_AUDIO] == true || hasAudio()) vm.startVoiceInput()
            else vm.postStatus("Mikrofon-Berechtigung wurde abgelehnt.")
        }
    }

    fun startVoice() {
        if (hasAudio() && vm.hasLocationPermission()) {
            vm.startVoiceInput()
        } else {
            pendingVoice = true
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.RECORD_AUDIO
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        if (!vm.hasLocationPermission() && !askedLocation) {
            askedLocation = true
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    LaunchedEffect(voiceTrigger) {
        if (voiceTrigger > 0) startVoice()
    }

    val conn = vm.activeConnection
    val place = vm.activePlace
    val walkBearing = conn?.let { firstWalkBearing(it.legs, vm.userLocation?.lat, vm.userLocation?.lon) }

    fun openMap(lat: Double?, lon: Double?, label: String) {
        if (!SystemActions.openInMaps(context, lat, lon, label)) vm.postStatus("Keine Karten-App gefunden.")
    }

    fun openGoogle() {
        val last = conn?.legs?.lastOrNull()
        val lat = place?.lat ?: last?.toLat ?: vm.userLocation?.lat
        val lon = place?.lon ?: last?.toLon ?: vm.userLocation?.lon
        if (lat == null || lon == null) {
            vm.postStatus("Kein Ziel oder Standort für die Karte.")
            return
        }
        // Bei Kategoriesuche um den eigenen Standort suchen lassen, sonst das Ziel zeigen
        val keyword = vm.poiKeyword
        val centerLat = if (keyword != null) vm.userLocation?.lat ?: lat else lat
        val centerLon = if (keyword != null) vm.userLocation?.lon ?: lon else lon
        if (!SystemActions.openGoogleMaps(context, centerLat, centerLon, place?.name ?: last?.toStop ?: "", keyword)) {
            vm.postStatus("Google Maps nicht verfügbar.")
        }
    }

    if (showMapChoice) {
        AlertDialog(
            onDismissRequest = { showMapChoice = false },
            containerColor = AppColors.Card,
            title = { Text("Karte öffnen", color = AppColors.Text, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill(
                        "OpenStreetMap – alle Ziele markiert",
                        onClick = { showMapChoice = false; mapShowsRoute = false; showOsmMap = true; vm.loadWalkRoute(vm.selectedPlace) },
                        filled = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Zeigt die Treffer dieser App (bis zu 10 im Umkreis) und deinen Standort. Marker antippen wählt das Ziel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextMuted
                    )
                    Pill(
                        "Google Maps",
                        onClick = { showMapChoice = false; openGoogle() },
                        color = AppColors.Pink,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Bei Kategorien (z. B. Supermarkt) zeigt Google alle Orte, die Google kennt – oft mehr. Sonst nur das Ziel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextMuted
                    )
                }
            },
            confirmButton = {},
            dismissButton = { Pill("Abbrechen", onClick = { showMapChoice = false }) }
        )
    }

    if (showOsmMap) {
        PlacesMapDialog(
            places = vm.places.ifEmpty { listOfNotNull(place) },
            selectedIndex = vm.selectedPlace,
            userLat = vm.userLocation?.lat,
            userLon = vm.userLocation?.lon,
            walkRoute = vm.walkRoute,
            route = conn.takeIf { mapShowsRoute },
            walkBearing = walkBearing,
            onSelect = { vm.selectPlace(it); vm.loadWalkRoute(it) },
            onViewportChanged = { lat, lon, r -> vm.loadMoreAround(lat, lon, r) },
            onGoogleMaps = { openGoogle() },
            onClose = { showOsmMap = false }
        )
    }

    if (vm.streetChoices.isNotEmpty()) {
        StreetChoiceDialog(vm)
    }

    Scaffold(
        containerColor = AppColors.Background,
        bottomBar = {
            BottomActionBar(
                isListening = vm.isListening,
                isSpeaking = vm.isSpeaking,
                canSpeak = conn != null,
                canMap = place != null || conn != null,
                onVoice = { startVoice() },
                onSpeak = { vm.toggleSpeakActive() },
                buildNumber = vm.buildNumber,
                onMap = { showMapChoice = true }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Header(
                city = vm.gpsCity,
                gpsActive = vm.gpsActive,
                isLocating = vm.isLocating,
                hasFix = vm.userLocation != null,
                onToggleGps = { vm.toggleGps() }
            )

            vm.availableUpdate?.let { upd ->
                // Die ganze Karte ist der Knopf
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(AppColors.Pink)
                        .clickable(enabled = !vm.isUpdating, role = Role.Button) { vm.installUpdate() }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        SectionLabel("Update verfügbar", AppColors.Background)
                        VSpace(4.dp)
                        Text(upd.title, style = MaterialTheme.typography.bodyMedium, color = AppColors.Background)
                    }
                    Text(
                        if (vm.isUpdating) "Lädt …" else "Installieren",
                        style = MaterialTheme.typography.titleMedium,
                        color = AppColors.Background
                    )
                }
            }

            SearchCard(vm = vm, onVoice = { startVoice() })

            // Favoriten nur in Berlin – in Lippstadt nicht benötigt
            val inBerlin = (vm.userLocation?.city?.ifBlank { null } ?: vm.gpsCity).orEmpty()
                .contains("Berlin", ignoreCase = true)
            if (inBerlin) FavoritesCard(vm)

            val loc = vm.userLocation
            if (place != null && loc != null) {
                val stopLeg = conn?.firstTransitLeg
                val stopTarget = if (stopLeg?.fromLat != null && stopLeg.fromLon != null) {
                    NavTarget(stopLeg.fromStop, stopLeg.fromLat, stopLeg.fromLon)
                } else {
                    null
                }
                CompassCard(
                    userLat = loc.lat,
                    userLon = loc.lon,
                    destTarget = NavTarget(place.name, place.lat, place.lon),
                    stopTarget = stopTarget,
                    walkBearing = walkBearing,
                    canSpeak = conn != null,
                    isSpeaking = vm.isSpeaking,
                    onToggleSpeak = { vm.toggleSpeakActive() },
                    onOpenMap = { openMap(it.lat, it.lon, it.name) }
                )
            }

            if (conn != null) {
                ConnectionCard(
                    conn = conn,
                    walkBearing = walkBearing,
                    userLat = loc?.lat,
                    userLon = loc?.lon,
                    destinationLabel = place?.fullDisplay,
                    delaysUpdatedAt = vm.delaysUpdatedAt,
                    onOpenBigMap = { mapShowsRoute = true; showOsmMap = true },
                    onSpeakLeg = { vm.speak(buildLegAnnouncement(it)) },
                    onAlarm = { mins ->
                        vm.postStatus(
                            SystemActions.setDepartureAlarm(
                                context, conn.departureMillis, mins,
                                "Abfahrt ${conn.firstLine} (${conn.firstDepartureTime} Uhr)"
                            )
                        )
                    },
                    onOpenMap = { lat, lon, label -> openMap(lat, lon, label) }
                )
            }

            if (vm.railOptions.isNotEmpty()) {
                RailOptionsCard(vm)
            }

            if (vm.connections.size > 1) {
                CollapsibleCard("Alternativen") {
                    vm.connections.forEachIndexed { idx, c ->
                        val delay = if (c.firstDelayMinutes > 0) " +${c.firstDelayMinutes}" else ""
                        SelectableRow(
                            selected = idx == vm.selectedConnection,
                            title = c.summaryLines,
                            subtitle = "an ${c.finalArrivalTime} · ${c.totalDurationMinutes} Min · " +
                                if (c.transfersCount > 0) "⇄ ${transferLabel(c).uppercase()}" else transferLabel(c),
                            trailing = c.firstDepartureTime + delay,
                            onClick = { vm.selectConnection(idx) },
                            accent = if (c.firstDelayMinutes > 2) AppColors.Pink else AppColors.Orange
                        )
                    }
                }
            }

            if (vm.places.size > 1) {
                DarkCard {
                    SectionLabel("Weitere Ziele", AppColors.Pink)
                    VSpace(8.dp)
                    vm.places.forEachIndexed { idx, p ->
                        val dist = loc?.let { formatDistance(distanceMeters(it.lat, it.lon, p.lat, p.lon).toInt()) }
                        SelectableRow(
                            selected = idx == vm.selectedPlace,
                            title = (if (p.isStop) "🚏 " else "") + p.name,
                            subtitle = p.areaLabel,
                            trailing = dist,
                            onClick = { vm.selectPlace(idx) },
                            accent = AppColors.Pink
                        )
                    }
                }
            }

            if (conn == null && !vm.isLoading) {
                DarkCard {
                    SectionLabel("Schnellsuche", AppColors.Violet)
                    VSpace(10.dp)
                    QUICK_QUERIES.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { q ->
                                Pill(q, onClick = { vm.search(q) }, modifier = Modifier.weight(1f))
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                        VSpace(8.dp)
                    }
                    Text(
                        "Tipp: „Morgen um 7 zum Bahnhof“ oder „Apotheke am Marktplatz“",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextMuted
                    )
                }
            }

            VSpace(8.dp)
        }
    }
}

/** 4 Favoriten: leer antippen = aktuelles Ziel speichern; belegt antippen = hinfahren; lange drücken = überschreiben/löschen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesCard(vm: TransitViewModel) {
    CollapsibleCard("Favoriten", AppColors.Violet, contentPadding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            vm.favorites.forEachIndexed { slot, fav ->
                val shape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(shape)
                        .then(
                            if (fav != null) Modifier.background(AppColors.CardRaised)
                            else Modifier.border(1.dp, AppColors.Outline, shape)
                        )
                        .combinedClickable(
                            onClick = { if (fav != null) vm.goToFavorite(slot) else vm.saveFavorite(slot) },
                            onLongClick = { if (vm.activePlace != null) vm.saveFavorite(slot) else vm.deleteFavorite(slot) }
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (fav != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("★", color = AppColors.Orange, fontSize = 12.sp)
                            Text(
                                fav.name,
                                color = AppColors.Text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text("+ ${slot + 1}", color = AppColors.TextMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        VSpace(6.dp)
        Text(
            "Leer antippen: aktuelles Ziel speichern · Lange drücken: überschreiben bzw. löschen",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextMuted
        )
    }
}

/** Ausklappbare Liste: S-/U-Bahn ab Bahnhöfen in der Nähe (nur Berlin). */
@Composable
private fun RailOptionsCard(vm: TransitViewModel) {
    CollapsibleCard(
        "S-/U-Bahn ab Bahnhöfen in der Nähe (${vm.railOptions.size})",
        AppColors.Violet,
        initiallyOpen = false
    ) {
        vm.railOptions.forEachIndexed { idx, c ->
            val walk = c.legs.firstOrNull()?.takeIf { it.isWalk }
            val selected = vm.activeConnection?.journeyKey == c.journeyKey
            SelectableRow(
                selected = selected,
                title = c.summaryLines,
                subtitle = buildString {
                    if (walk != null) append("${formatDistance(walk.distanceMeters)} zu Fuß → ${walk.toStop} · ")
                    append("an ${c.finalArrivalTime} · ${transferLabel(c)}")
                },
                trailing = c.firstDepartureTime + if (c.firstDelayMinutes > 0) " +${c.firstDelayMinutes}" else "",
                onClick = { vm.selectRailOption(idx) },
                accent = AppColors.Violet
            )
        }
    }
}

@Composable
private fun StreetChoiceDialog(vm: TransitViewModel) {
    val loc = vm.userLocation
    AlertDialog(
        onDismissRequest = { vm.dismissStreetChoices() },
        containerColor = AppColors.Card,
        title = { Text("Welche Straße?", color = AppColors.Text, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                vm.streetChoices.forEachIndexed { idx, c ->
                    val dist = loc?.let { formatDistance(distanceMeters(it.lat, it.lon, c.lat, c.lon).toInt()) }
                    SelectableRow(
                        selected = false,
                        title = c.name,
                        subtitle = c.areaLabel,
                        trailing = dist,
                        onClick = { vm.chooseStreet(idx) }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { Pill("Abbrechen", onClick = { vm.dismissStreetChoices() }) }
    )
}

@Composable
private fun Header(city: String?, gpsActive: Boolean, isLocating: Boolean, hasFix: Boolean, onToggleGps: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(AppColors.Orange, 14.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("ABFAHRTEN", style = MaterialTheme.typography.labelSmall, color = AppColors.TextMuted)
            Text("Next & Here", style = MaterialTheme.typography.headlineSmall, color = AppColors.Text)
        }
        val (dotColor, label) = when {
            isLocating -> AppColors.Orange to "GPS sucht …"
            gpsActive && !hasFix -> AppColors.Orange to "GPS sucht …"
            gpsActive -> AppColors.Success to (city?.takeIf { it.isNotBlank() } ?: "GPS an")
            else -> AppColors.TextMuted to "GPS aus"
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(AppColors.Card)
                .clickable(onClickLabel = "GPS ein- oder ausschalten", onClick = onToggleGps)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Dot(dotColor, 8.dp)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = AppColors.Text, maxLines = 1)
        }
    }
}

@Composable
private fun SearchCard(vm: TransitViewModel, onVoice: () -> Unit) {
    val focus = LocalFocusManager.current
    var showRecent by remember { mutableStateOf(false) }
    var fieldWidthPx by remember { mutableStateOf(0) }
    ActionCard(
        onCircleClick = onVoice,
        circleContentDescription = if (vm.isListening) "Zuhören beenden" else "Ziel sprechen",
        circleColor = if (vm.isListening) AppColors.Pink else AppColors.Orange,
        circleContent = { GlyphText(if (vm.isListening) "■" else "🎤") }
    ) {
        SectionLabel("Wohin?")
        VSpace(10.dp)
        Box {
        OutlinedTextField(
            value = vm.query,
            // Früher wurde hier bei jedem Tastendruck getrimmt – Leerzeichen ließen sich nicht tippen.
            onValueChange = { vm.query = it },
            placeholder = { Text("Ziel, Haltestelle, Bäckerei …", color = AppColors.TextMuted) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (vm.query.isNotEmpty()) {
                        Text(
                            "✕",
                            color = AppColors.TextMuted,
                            fontSize = 18.sp,
                            modifier = Modifier
                                .clickable(onClickLabel = "Eingabe löschen") { vm.query = "" }
                                .padding(10.dp)
                        )
                    }
                    if (vm.recentSearches.isNotEmpty()) {
                        Text(
                            "▾",
                            color = AppColors.TextMuted,
                            fontSize = 22.sp,
                            modifier = Modifier
                                .clickable(onClickLabel = "Letzte Suchen anzeigen") { showRecent = true }
                                .padding(10.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                vm.search()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = AppColors.Text,
                unfocusedTextColor = AppColors.Text,
                focusedContainerColor = AppColors.Background,
                unfocusedContainerColor = AppColors.Background,
                focusedBorderColor = AppColors.Orange,
                unfocusedBorderColor = AppColors.Outline,
                cursorColor = AppColors.Orange
            ),
            // Neues Antippen des Feldes löscht die alte Eingabe (vorher musste man Zeichen einzeln löschen)
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { fieldWidthPx = it.width }
                .onFocusChanged { if (it.isFocused) vm.query = "" }
        )
        // Linksbündig unter dem Suchfeld, gleiche Breite, Einträge mit Trennlinien
        DropdownMenu(
            expanded = showRecent,
            onDismissRequest = { showRecent = false },
            modifier = Modifier
                .width(with(LocalDensity.current) { fieldWidthPx.toDp() })
                .background(AppColors.Card)
        ) {
            Text(
                "Letzte Suchen",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            vm.recentSearches.forEach { recent ->
                HorizontalDivider(color = AppColors.Outline)
                DropdownMenuItem(
                    text = { Text("🕘  $recent", color = AppColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        showRecent = false
                        focus.clearFocus()
                        vm.query = recent
                        vm.search(recent)
                    }
                )
            }
        }
        }
        VSpace(10.dp)
        if (vm.isLoading) {
            LoadingRow(vm.status)
        } else if (vm.showReadyHint) {
            Text(
                vm.status,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.Text
            )
        } else {
            Text(vm.status, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextMuted)
        }
        if (vm.widenQuery != null && !vm.isLoading) {
            VSpace(10.dp)
            Pill(
                "🔍 Radius auf ${vm.nextRadiusKm} km erweitern",
                onClick = { vm.searchWider() },
                filled = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        vm.timeLabel?.let {
            VSpace(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(AppColors.Pink, 6.dp)
                Spacer(Modifier.width(6.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Pink, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Liefert die Blickrichtung des Geräts (0–360°) oder null ohne Kompass-Sensor. */
@Composable
internal fun rememberDeviceAzimuth(): Float? {
    val context = LocalContext.current
    var azimuth by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || sensor == null) {
            onDispose { }
        } else {
            val filter = CompassFilter()
            val rot = FloatArray(9)
            val orientation = FloatArray(3)
            @Suppress("DEPRECATION")
            val displayRotation = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            val rotationOffset = when (displayRotation) {
                Surface.ROTATION_90 -> 90f
                Surface.ROTATION_180 -> 180f
                Surface.ROTATION_270 -> 270f
                else -> 0f
            }
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rot, event.values)
                    SensorManager.getOrientation(rot, orientation)
                    val deg = (Math.toDegrees(orientation[0].toDouble()).toFloat() + rotationOffset + 360f) % 360f
                    azimuth = filter.update(deg, event.timestamp)
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { sm.unregisterListener(listener) }
        }
    }
    return azimuth
}

/** Wohin der Kompass-Pfeil zeigt: erste Gehrichtung (wie auf der Karte) oder Luftlinie zu Ziel/Haltestelle. */
private enum class ArrowMode { WALK, DEST, STOP }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompassCard(
    userLat: Double,
    userLon: Double,
    destTarget: NavTarget,
    stopTarget: NavTarget?,
    walkBearing: Float?,
    canSpeak: Boolean,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onOpenMap: (NavTarget) -> Unit
) {
    val hasStop = stopTarget != null && stopTarget.name != destTarget.name
    var chosen by remember(destTarget) { mutableStateOf(ArrowMode.WALK) }
    val mode = when {
        chosen == ArrowMode.WALK && walkBearing == null -> ArrowMode.DEST
        chosen == ArrowMode.STOP && !hasStop -> ArrowMode.DEST
        else -> chosen
    }
    val target = if (mode != ArrowMode.DEST && stopTarget != null) stopTarget else destTarget
    val azimuth = rememberDeviceAzimuth()
    val dist = distanceMeters(userLat, userLon, target.lat, target.lon).toInt()
    val bearing = if (mode == ArrowMode.WALK && walkBearing != null) walkBearing
    else bearingDegrees(userLat, userLon, target.lat, target.lon)
    val arrowAngle = if (azimuth != null) (bearing - azimuth + 360f) % 360f else bearing

    ActionCard(
        onCircleClick = { onOpenMap(target) },
        circleContentDescription = "Auf Karte öffnen",
        circleContent = { CompassArrow(arrowAngle, Modifier.size(30.dp)) },
        secondCircle = if (canSpeak) {
            {
                OrangeCircle(
                    onClick = onToggleSpeak,
                    contentDescription = if (isSpeaking) "Vorlesen stoppen" else "Verbindung vorlesen",
                    color = if (isSpeaking) AppColors.Pink else AppColors.Orange
                ) { GlyphText(if (isSpeaking) "■" else "🔊") }
            }
        } else {
            null
        }
    ) {
        SectionLabel(
            when (mode) {
                ArrowMode.WALK -> "Zuerst hier lang"
                ArrowMode.DEST -> "Zum Ziel"
                ArrowMode.STOP -> "Zur Haltestelle"
            },
            AppColors.Pink
        )
        VSpace(6.dp)
        Text(
            target.name,
            style = MaterialTheme.typography.titleMedium,
            color = AppColors.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            (if (mode == ArrowMode.WALK) "Richtung ${directionName(bearing)}" else "${formatDistance(dist)} Luftlinie") +
                if (azimuth != null) " · Pfeil folgt Kompass" else " · ${bearing.toInt()}°, Norden ist oben",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextMuted
        )
        if (walkBearing != null || hasStop) {
            VSpace(10.dp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                @Composable
                fun choice(label: String, m: ArrowMode) =
                    Pill(label, onClick = { chosen = m }, filled = mode == m, color = AppColors.Pink)
                if (walkBearing != null) choice("Gehrichtung", ArrowMode.WALK)
                choice("Ziel", ArrowMode.DEST)
                if (hasStop) choice("Haltestelle", ArrowMode.STOP)
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    conn: TransitConnection,
    walkBearing: Float?,
    userLat: Double?,
    userLon: Double?,
    destinationLabel: String?,
    delaysUpdatedAt: String?,
    onOpenBigMap: () -> Unit,
    onSpeakLeg: (RouteLegInfo) -> Unit,
    onAlarm: (Int) -> Unit,
    onOpenMap: (Double?, Double?, String) -> Unit
) {
    var showDetails by rememberSaveable(conn.journeyKey) { mutableStateOf(false) }
    val delayed = conn.firstDelayMinutes > 2

    DarkCard(Modifier.fillMaxWidth()) {
        SectionLabel(if (conn.isWalkOnly) "Zu Fuß" else "Nächste Abfahrt")
        VSpace(8.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                conn.summaryLines,
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.Text,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
                conn.firstDepartureTime,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = if (delayed) AppColors.Pink else AppColors.Orange
            )
        }
        VSpace(4.dp)
        val subtitle = if (conn.isWalkOnly) {
            "${formatDistance(conn.totalWalkMeters)} · ca. ${conn.totalDurationMinutes} Min · an ${conn.finalArrivalTime}"
        } else {
            "an ${conn.finalArrivalTime} · ${conn.totalDurationMinutes} Min"
        }
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextMuted)
        if (!conn.isWalkOnly) {
            VSpace(8.dp)
            TransferBanner(conn)
        }
        if (!conn.isWalkOnly) DelayList(conn, delaysUpdatedAt)
        buildTransferOrWalkWarningText(conn)?.takeIf { "Fußweg" in it }?.let {
            VSpace(4.dp)
            Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Violet)
        }

        if (conn.legs.any { it.path.size > 1 }) {
            VSpace(12.dp)
            firstStepText(conn.legs, walkBearing)?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, color = AppColors.Text)
                VSpace(8.dp)
            }
            RouteMiniMap(conn.legs, walkBearing, userLat, userLon, onOpenBigMap)
        }

        if (!conn.isWalkOnly) {
            val minsUntil = ((conn.departureMillis - System.currentTimeMillis()) / 60_000L).toInt()
            val options = listOf(5, 10, 15, 20).filter { it <= minsUntil - 2 }
            if (options.isNotEmpty()) {
                VSpace(12.dp)
                Text("⏰ Wecker vor Abfahrt", style = MaterialTheme.typography.labelMedium, color = AppColors.TextMuted)
                VSpace(6.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { m ->
                        Pill("$m′", onClick = { onAlarm(m) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        VSpace(12.dp)
        Pill(
            text = if (showDetails) "Details ▲" else "Details (${conn.legs.size}) ▼",
            onClick = { showDetails = !showDetails },
            filled = showDetails,
            modifier = Modifier.fillMaxWidth()
        )
        if (showDetails) {
            VSpace(12.dp)
            LegTimeline(conn, destinationLabel, onSpeakLeg, onOpenMap)
        }
    }
}

private fun delayColor(leg: RouteLegInfo): Color = when {
    !leg.realTime -> AppColors.TextMuted
    leg.delayMinutes == 0 -> AppColors.Success
    else -> AppColors.Pink
}

/** Pünktlichkeit jedes Busses und jeder Bahn der Verbindung. */
@Composable
private fun DelayList(conn: TransitConnection, updatedAt: String?) {
    VSpace(8.dp)
    conn.transitLegs.forEach { leg ->
        Row {
            Text(
                "${leg.lineName} ab ${leg.startTime}",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.Text,
                modifier = Modifier.weight(1f)
            )
            Text(
                delayLabel(leg),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = delayColor(leg)
            )
        }
    }
    if (updatedAt != null) {
        Text("Stand $updatedAt", style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
    }
}

/** Große, auffällige Umstiegs-Anzeige direkt unter der Abfahrt. */
@Composable
private fun TransferBanner(conn: TransitConnection) {
    val transfers = conn.legs.filter { it.isTransfer }
    val count = maxOf(conn.transfersCount, transfers.size)
    if (count == 0) {
        Text(
            "✓ DIREKT – ohne Umstieg",
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            color = AppColors.Success
        )
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Pink)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            "⇄ ${transferLabel(conn).uppercase()}",
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )
        transfers.forEach { t ->
            Text(
                "an ${t.fromStop} · ${t.durationMinutes} Min",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun LegTimeline(
    conn: TransitConnection,
    destinationLabel: String?,
    onSpeakLeg: (RouteLegInfo) -> Unit,
    onOpenMap: (Double?, Double?, String) -> Unit
) {
    var expanded by remember(conn.journeyKey) { mutableStateOf<Int?>(null) }
    Column {
        conn.legs.forEachIndexed { idx, leg ->
            val color = when {
                leg.isTransfer -> AppColors.Pink
                leg.isWalk -> AppColors.TextMuted
                else -> AppColors.Orange
            }
            TimelineRow(color = color, showLine = true) {
                when {
                    leg.isTransfer -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppColors.Pink)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                "⇄ UMSTIEG an ${leg.fromStop}",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            val walk = if (leg.distanceMeters > 0) " · ${leg.distanceMeters} m Fußweg" else ""
                            Text(
                                "${leg.durationMinutes} Min Übergang$walk",
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    leg.isWalk -> {
                        Text(
                            "Fußweg → ${leg.toStop}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.Text,
                            modifier = Modifier.clickable { onOpenMap(leg.toLat, leg.toLon, leg.toStop) }
                        )
                        Text(
                            "${leg.durationMinutes} Min · ${formatDistance(leg.distanceMeters)} · ${leg.startTime}–${leg.endTime}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextMuted
                        )
                    }
                    else -> {
                        val isOpen = expanded == idx
                        Column(Modifier.clickable { expanded = if (isOpen) null else idx }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${leg.lineName} → ${leg.direction}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.Text,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    leg.startTime,
                                    fontWeight = FontWeight.Bold,
                                    color = if (leg.delayMinutes > 2) AppColors.Pink else AppColors.Orange
                                )
                            }
                            Text(delayLabel(leg), style = MaterialTheme.typography.bodySmall, color = delayColor(leg))
                            Text("ab ${leg.startTime}  ${leg.fromStop}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
                            Text("an ${leg.endTime}  ${leg.toStop}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
                        }
                        if (isOpen) {
                            VSpace(8.dp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill("Einstieg", onClick = { onOpenMap(leg.fromLat, leg.fromLon, leg.fromStop) }, modifier = Modifier.weight(1f))
                                Pill("Ausstieg", onClick = { onOpenMap(leg.toLat, leg.toLon, leg.toStop) }, modifier = Modifier.weight(1f))
                                Pill("Ansage", onClick = { onSpeakLeg(leg) }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        val last = conn.legs.lastOrNull()
        val goal = destinationLabel ?: last?.toStop ?: conn.firstDirection
        TimelineRow(color = AppColors.Violet, showLine = false) {
            Text(
                "Ziel: $goal",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = AppColors.Text,
                modifier = Modifier.clickable { onOpenMap(last?.toLat, last?.toLon, goal) }
            )
            Text("Ankunft ${conn.finalArrivalTime} Uhr", style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
        }
    }
}

@Composable
private fun TimelineRow(color: Color, showLine: Boolean, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(5.dp))
            Dot(color, 10.dp)
            if (showLine) {
                Box(
                    Modifier
                        .padding(vertical = 3.dp)
                        .width(2.dp)
                        .weight(1f)
                        .background(AppColors.Outline)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = 14.dp)) {
            content()
        }
    }
}

@Composable
private fun BottomActionBar(
    isListening: Boolean,
    isSpeaking: Boolean,
    canSpeak: Boolean,
    canMap: Boolean,
    onVoice: () -> Unit,
    onSpeak: () -> Unit,
    onMap: () -> Unit,
    buildNumber: Int
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(AppColors.Card)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(
                text = if (isListening) "■ Stopp" else "🎤 Sprechen",
                onClick = onVoice,
                filled = true,
                color = if (isListening) AppColors.Pink else AppColors.Orange,
                modifier = Modifier.weight(1.3f)
            )
            Pill(
                text = if (isSpeaking) "■ Stopp" else "🔊 Vorlesen",
                onClick = onSpeak,
                enabled = canSpeak,
                modifier = Modifier.weight(1f)
            )
            Pill(
                text = "🗺 Karte",
                onClick = onMap,
                enabled = canMap,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = "Version $buildNumber",
            fontSize = 10.sp,
            color = AppColors.TextMuted,
            modifier = Modifier
                .align(Alignment.End)
                .padding(top = 4.dp)
        )
    }
}
