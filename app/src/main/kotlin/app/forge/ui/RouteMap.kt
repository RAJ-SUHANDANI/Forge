package app.forge.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.forge.workout.StartGuard
import forge.engine.Spot
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.*
import org.maplibre.android.geometry.*
import org.maplibre.android.maps.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*
import kotlin.math.*

/** The route as a drawing. Needs no internet, and is also what you see while a map is loading. */
@Composable fun RouteSketch(lines: List<List<Spot>>, modifier: Modifier = Modifier, color: Color = C.glow, width: Dp = 4.dp, pad: Dp = 14.dp, draw: Boolean = false, here: Spot? = null) {
    val calm = calmMotion(); val part = remember { Animatable(if (draw && !calm) 0f else 1f) }
    LaunchedEffect(lines.isNotEmpty()) { if (draw && lines.isNotEmpty()) part.animateTo(1f, tween(1800, 250, FastOutSlowInEasing)) }
    Canvas(modifier) {
        val all = lines.flatten() + listOfNotNull(here); if (all.isEmpty()) return@Canvas
        val k = cos(Math.toRadians(all[0].lat)); val x0 = all.minOf { it.lon } * k; val x1 = all.maxOf { it.lon } * k; val y0 = all.minOf { it.lat }; val y1 = all.maxOf { it.lat }
        // At least about 100 metres across, so standing still does not fill the screen.
        val p = pad.toPx(); val scale = min((size.width - 2 * p) / max(x1 - x0, .0009), (size.height - 2 * p) / max(y1 - y0, .0009))
        fun at(s: Spot) = Offset((size.width / 2 + (s.lon * k - (x0 + x1) / 2) * scale).toFloat(), (size.height / 2 - (s.lat - (y0 + y1) / 2) * scale).toFloat())
        val total = lines.sumOf { it.size }; var left = (total * part.value).roundToInt()
        for (l in lines) { val n = min(l.size, left); left -= n; if (n < 1) break
            val path = Path(); l.take(n).forEachIndexed { i, s -> val o = at(s); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, color, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        lines.firstOrNull()?.firstOrNull()?.let { drawCircle(Color.White, width.toPx() * 1.2f, at(it)) }
        here?.let { drawCircle(Color.White, width.toPx() * 2.4f, at(it)); drawCircle(color, width.toPx() * 1.7f, at(it)) }
    }
}

/** A street map with the route on it. Falls back to the drawing when maps are off, offline or do not work on this phone. */
@Composable fun RouteMap(lines: List<List<Spot>>, maps: Boolean, modifier: Modifier = Modifier, here: Spot? = null, live: Boolean = false, creditPad: PaddingValues = PaddingValues(0.dp)) {
    val context = LocalContext.current; val guard = remember { StartGuard(context, "map") }
    var failed by remember { mutableStateOf(!maps || guard.crashes() >= 2) }; var ready by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (ready) 1f else 0f, tween(500), label = "map")
    val first = here ?: lines.firstOrNull()?.firstOrNull()
    Box(modifier.background(if (C.dark) Color(0xFF0C0C0C) else Color(0xFFE9E9E9))) {
        if (shown < 1f) RouteSketch(lines, Modifier.fillMaxSize(), C.mark, 5.dp, 48.dp, here = here)
        if (!failed && first != null) StreetMap(lines, here, live, first, guard, Modifier.fillMaxSize().graphicsLayer { alpha = shown }, { ready = true }, { if (!ready) failed = true })
        if (ready) Text("OpenFreeMap © OpenMapTiles, data from OpenStreetMap", Modifier.align(Alignment.BottomStart).padding(creditPad).background(C.bg.copy(alpha = .75f)).padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, lineHeight = 13.sp, color = C.text)
    }
}

/** The free styles are very faint. This makes streets, parks and names readable outdoors, in the app's own greys. */
private fun paint(s: Style, dark: Boolean) {
    fun pick(d: String, l: String) = if (dark) d else l
    for (layer in s.layers) { val id = layer.id
        when (layer) {
            is BackgroundLayer -> layer.setProperties(backgroundColor(pick("#161616", "#F4F4F4")))
            is FillLayer -> when { "water" in id -> layer.setProperties(fillColor(pick("#2E3438", "#C3CBD0"))); "wood" in id || "park" in id -> layer.setProperties(fillColor(pick("#222622", "#DFE5DD"))); "building" in id -> layer.setProperties(fillColor(pick("#1F1F1F", "#E8E8E8")), fillOutlineColor(pick("#2C2C2C", "#D8D8D8"))) }
            is LineLayer -> when { "path" in id -> layer.setProperties(lineColor(pick("#565656", "#BDBDBD"))); "highway" in id && "casing" in id -> layer.setProperties(lineColor(pick("#161616", "#B5B5B5"))); "highway_minor" in id -> layer.setProperties(lineColor(pick("#444444", "#CFCFCF"))); "highway" in id && dark -> layer.setProperties(lineColor("#666666")); "waterway" in id -> layer.setProperties(lineColor(pick("#2E3438", "#C3CBD0"))) }
            is SymbolLayer -> if (dark) layer.setProperties(textColor("#C4C4C4"), textHaloColor("#161616"), textHaloWidth(1.4f)) else if ("name" in id && "water" !in id) layer.setProperties(textColor("#555555"), textHaloColor("#FFFFFF"), textHaloWidth(1.2f))
        }
    }
}

@Composable private fun StreetMap(lines: List<List<Spot>>, here: Spot?, live: Boolean, first: Spot, guard: StartGuard, modifier: Modifier, onReady: () -> Unit, onFail: () -> Unit) {
    val context = LocalContext.current; val life = LocalLifecycleOwner.current.lifecycle; val dark = C.dark; val color = C.mark.toArgb(); val edge = C.bg.toArgb()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }; var style by remember { mutableStateOf<Style?>(null) }; var follow by remember { mutableStateOf(live) }
    val ready by rememberUpdatedState(onReady); val fail by rememberUpdatedState(onFail)
    val view = remember {
        guard.starting()
        runCatching {
            MapLibre.getInstance(context.applicationContext)
            MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).compassEnabled(false).logoEnabled(false).attributionEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false).camera(CameraPosition.Builder().target(LatLng(first.lat, first.lon)).zoom(15.5).build())).apply {
                onCreate(null); addOnDidFailLoadingMapListener { guard.worked(); fail() }
                addOnDidFinishRenderingMapListener { full -> if (full) guard.worked() }
                getMapAsync { m -> map = m; m.addOnCameraMoveStartedListener { why -> if (why == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) follow = false } }
            }
        }.getOrElse { android.util.Log.e("Forge", "No map", it); guard.worked(); null }
    }
    if (view == null) { LaunchedEffect(Unit) { fail() }; return }
    DisposableEffect(view) {
        val watch = LifecycleEventObserver { _, e -> when (e) { Lifecycle.Event.ON_START -> view.onStart(); Lifecycle.Event.ON_RESUME -> view.onResume(); Lifecycle.Event.ON_PAUSE -> view.onPause(); Lifecycle.Event.ON_STOP -> view.onStop(); else -> Unit } }
        life.addObserver(watch)
        onDispose { life.removeObserver(watch); guard.worked(); style = null; map = null
            if (life.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause(); if (life.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop(); view.onDestroy() }
    }
    LaunchedEffect(map, dark, color) { map?.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/" + if (dark) "dark" else "positron")) { s ->
        paint(s, dark)
        s.addSource(GeoJsonSource("route")); s.addSource(GeoJsonSource("ends")); s.addSource(GeoJsonSource("here"))
        s.addLayer(LineLayer("route-edge", "route").withProperties(lineColor(edge), lineWidth(10f), lineCap("round"), lineJoin("round")))
        s.addLayer(LineLayer("route-line", "route").withProperties(lineColor(color), lineWidth(5.5f), lineCap("round"), lineJoin("round")))
        s.addLayer(CircleLayer("end-dots", "ends").withProperties(circleColor(android.graphics.Color.WHITE), circleRadius(5f), circleStrokeColor(android.graphics.Color.BLACK), circleStrokeWidth(3f)))
        s.addLayer(CircleLayer("here-dot", "here").withProperties(circleColor(color), circleRadius(8f), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(4f)))
        style = s; ready()
    } }
    LaunchedEffect(style, lines) { style?.takeIf { it.isFullyLoaded }?.let { s ->
        s.getSourceAs<GeoJsonSource>("route")?.setGeoJson(MultiLineString.fromLngLats(lines.filter { it.size > 1 }.map { l -> l.map { Point.fromLngLat(it.lon, it.lat) } }))
        s.getSourceAs<GeoJsonSource>("ends")?.setGeoJson(MultiPoint.fromLngLats(listOfNotNull(lines.firstOrNull()?.firstOrNull(), if (live) null else lines.lastOrNull()?.lastOrNull()).map { Point.fromLngLat(it.lon, it.lat) }))
    } }
    LaunchedEffect(style, here) { if (here != null) style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("here")?.setGeoJson(Point.fromLngLat(here.lon, here.lat)) }
    LaunchedEffect(map, here, follow) { if (follow && here != null) map?.easeCamera(CameraUpdateFactory.newLatLng(LatLng(here.lat, here.lon)), 900) }
    LaunchedEffect(map, style != null, lines.isNotEmpty()) { if (!live) { val all = lines.flatten(); val m = map
        if (m != null && all.size > 1 && all.distinct().size > 1) { val pad = (context.resources.displayMetrics.density * 48).toInt(); view.post { runCatching { m.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(all.map { LatLng(it.lat, it.lon) }).build(), pad)) } } } } }
    Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        if (live && !follow) RoundIcon(Icons.Rounded.MyLocation, "Back to where I am", Modifier.align(Alignment.BottomEnd).padding(12.dp), bg = C.bg) { follow = true }
    }
}
