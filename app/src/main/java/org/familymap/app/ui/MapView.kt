package org.familymap.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.familymap.app.data.Place
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

data class MapMember(
    val id: String,
    val name: String,
    val color: Int,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val faded: Boolean,
    val sos: Boolean,
)

data class MapFocus(val point: GeoPoint, val zoom: Double = 16.0, val key: Long = System.nanoTime())

/** OpenStreetMap map (no Google account or API key needed). */
@Composable
fun FamilyMapView(
    members: List<MapMember>,
    places: List<Place>,
    modifier: Modifier = Modifier,
    path: List<GeoPoint> = emptyList(),
    pathColor: Int = 0xFF3F7DF2.toInt(),
    focus: MapFocus? = null,
    fitAllKey: Any? = null,
    onMemberClick: (String) -> Unit = {},
    onCenterChanged: ((GeoPoint) -> Unit)? = null,
    pickRadius: Double? = null,
) {
    val ctx = LocalContext.current
    val map = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            controller.setZoom(4.0)
            controller.setCenter(GeoPoint(39.5, -98.35))
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); map.onDetach() }
    }
    DisposableEffect(onCenterChanged) {
        val l = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                onCenterChanged?.invoke(map.mapCenter as GeoPoint); return false
            }
            override fun onZoom(event: ZoomEvent?): Boolean {
                onCenterChanged?.invoke(map.mapCenter as GeoPoint); return false
            }
        }
        if (onCenterChanged != null) map.addMapListener(l)
        onDispose { map.removeMapListener(l) }
    }
    LaunchedEffect(focus) {
        focus?.let {
            map.controller.setZoom(it.zoom)
            map.controller.animateTo(it.point)
        }
    }
    LaunchedEffect(fitAllKey) {
        if (fitAllKey == null) return@LaunchedEffect
        val pts = members.map { GeoPoint(it.lat, it.lon) } + path
        fit(map, pts)
    }

    AndroidView(factory = { map }, modifier = modifier, update = { mv ->
        mv.overlays.clear()
        for (p in places) {
            val circle = Polygon(mv).apply {
                points = Polygon.pointsAsCircle(GeoPoint(p.lat, p.lon), p.radius)
                fillPaint.color = 0x223F7DF2
                outlinePaint.color = 0x993F7DF2.toInt()
                outlinePaint.strokeWidth = 3f
                title = p.name
                setOnClickListener { _, _, _ -> false }
            }
            mv.overlays.add(circle)
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(p.lat, p.lon)
                icon = BitmapDrawable(ctx.resources, placeLabel(ctx, p.name))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> false }
            })
        }
        if (path.size > 1) {
            mv.overlays.add(Polyline(mv).apply {
                setPoints(path)
                outlinePaint.color = pathColor
                outlinePaint.strokeWidth = 10f
                outlinePaint.strokeCap = Paint.Cap.ROUND
            })
            mv.overlays.add(Marker(mv).apply {
                position = path.first()
                icon = BitmapDrawable(ctx.resources, dot(ctx, 0xFF1E9E5A.toInt()))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); setInfoWindow(null)
            })
            mv.overlays.add(Marker(mv).apply {
                position = path.last()
                icon = BitmapDrawable(ctx.resources, dot(ctx, 0xFFD93025.toInt()))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); setInfoWindow(null)
            })
        }
        for (m in members) {
            if (m.accuracy > 25) {
                mv.overlays.add(Polygon(mv).apply {
                    points = Polygon.pointsAsCircle(GeoPoint(m.lat, m.lon), m.accuracy.toDouble())
                    fillPaint.color = (m.color and 0x00FFFFFF) or 0x22000000
                    outlinePaint.color = (m.color and 0x00FFFFFF) or 0x55000000
                    outlinePaint.strokeWidth = 2f
                    setOnClickListener { _, _, _ -> false }
                })
            }
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(m.lat, m.lon)
                icon = BitmapDrawable(ctx.resources, avatar(ctx, m.name, m.color, m.faded, m.sos))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> onMemberClick(m.id); true }
            })
        }
        if (pickRadius != null) {
            val c = mv.mapCenter as GeoPoint
            mv.overlays.add(Polygon(mv).apply {
                points = Polygon.pointsAsCircle(c, pickRadius)
                fillPaint.color = 0x333F7DF2
                outlinePaint.color = 0xFF3F7DF2.toInt()
                outlinePaint.strokeWidth = 4f
                setOnClickListener { _, _, _ -> false }
            })
        }
        mv.invalidate()
    })
}

private fun fit(map: MapView, pts: List<GeoPoint>) {
    if (pts.isEmpty()) return
    if (pts.size == 1) {
        map.controller.setZoom(16.0); map.controller.setCenter(pts[0]); return
    }
    val box = BoundingBox.fromGeoPointsSafe(pts)
    map.post {
        if (map.width > 0) map.zoomToBoundingBox(box.increaseByScale(1.5f), false, 80)
        if (map.zoomLevelDouble > 17) map.controller.setZoom(17.0)
    }
}

private val bitmapCache = HashMap<String, Bitmap>()

private fun dp(ctx: Context, v: Float) = v * ctx.resources.displayMetrics.density

/** Round "pin" with the member's initial, like a profile bubble. */
fun avatar(ctx: Context, name: String, color: Int, faded: Boolean, sos: Boolean): Bitmap {
    val key = "a$name$color$faded$sos"
    bitmapCache[key]?.let { return it }
    val size = dp(ctx, 52f).toInt()
    val tail = dp(ctx, 10f)
    val bmp = Bitmap.createBitmap(size, (size + tail).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    p.color = if (sos) 0xFFD93025.toInt() else 0xFFFFFFFF.toInt()
    // pointer
    val path = android.graphics.Path().apply {
        moveTo(r - tail, size - tail * 1.2f); lineTo(r, size + tail - 2); lineTo(r + tail, size - tail * 1.2f); close()
    }
    p.setShadowLayer(dp(ctx, 3f), 0f, dp(ctx, 1f), 0x55000000)
    c.drawPath(path, p)
    c.drawCircle(r, r, r - dp(ctx, 3f), p)
    p.clearShadowLayer()
    p.color = if (faded) 0xFF9AA0A6.toInt() else color
    c.drawCircle(r, r, r - dp(ctx, 6.5f), p)
    p.color = 0xFFFFFFFF.toInt()
    p.textAlign = Paint.Align.CENTER
    p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    p.textSize = dp(ctx, 20f)
    val initial = name.trim().firstOrNull()?.uppercase() ?: "?"
    c.drawText(initial, r, r - (p.descent() + p.ascent()) / 2, p)
    bitmapCache[key] = bmp
    return bmp
}

private fun placeLabel(ctx: Context, name: String): Bitmap {
    val key = "p$name"
    bitmapCache[key]?.let { return it }
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(ctx, 12f); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val pad = dp(ctx, 6f)
    val w = (p.measureText(name) + pad * 2).toInt().coerceAtLeast(1)
    val h = (dp(ctx, 12f) + pad * 2).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    p.color = 0xE6FFFFFF.toInt()
    c.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), h / 2f, h / 2f, p)
    p.color = 0xFF2B4B8C.toInt()
    c.drawText(name, pad, h / 2f - (p.descent() + p.ascent()) / 2, p)
    bitmapCache[key] = bmp
    return bmp
}

private fun dot(ctx: Context, color: Int): Bitmap {
    val key = "d$color"
    bitmapCache[key]?.let { return it }
    val s = dp(ctx, 16f).toInt()
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0xFFFFFFFF.toInt(); c.drawCircle(s / 2f, s / 2f, s / 2f, p)
    p.color = color; c.drawCircle(s / 2f, s / 2f, s / 2f - dp(ctx, 3f), p)
    bitmapCache[key] = bmp
    return bmp
}

@Suppress("unused")
private fun ignore(e: MotionEvent) = Unit
