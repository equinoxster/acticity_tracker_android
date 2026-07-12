package fi.okko.training_calculator.run

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** OSM route map: polyline + start/end markers, zoomed to the route's bounding box. */
@Composable
fun RunMapView(points: List<TrackPoint>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = {
            Configuration.getInstance().userAgentValue = context.packageName
            MapView(it).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
            }
        },
        update = { map ->
            map.overlays.clear()
            if (points.size >= 2) {
                val geo = points.map { p -> GeoPoint(p.latDeg, p.lonDeg) }
                map.overlays.add(Polyline(map).apply {
                    setPoints(geo)
                    outlinePaint.strokeWidth = 8f
                })
                map.overlays.add(Marker(map).apply {
                    position = geo.first()
                    title = "Start"
                })
                map.overlays.add(Marker(map).apply {
                    position = geo.last()
                    title = "End"
                })
                map.post {
                    map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo).increaseByScale(1.2f), false)
                }
            }
            map.invalidate()
        }
    )
}

/** Route heatmap: every recent route as a translucent polyline over one map. */
@Composable
fun RunRoutesMapView(routes: List<List<TrackPoint>>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = {
            Configuration.getInstance().userAgentValue = context.packageName
            MapView(it).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
            }
        },
        update = { map ->
            map.overlays.clear()
            val allGeo = mutableListOf<GeoPoint>()
            routes.filter { it.size >= 2 }.forEach { route ->
                val geo = route.map { p -> GeoPoint(p.latDeg, p.lonDeg) }
                allGeo += geo
                map.overlays.add(Polyline(map).apply {
                    setPoints(geo)
                    outlinePaint.strokeWidth = 6f
                    outlinePaint.alpha = 90
                })
            }
            if (allGeo.isNotEmpty()) {
                map.post {
                    map.zoomToBoundingBox(BoundingBox.fromGeoPoints(allGeo).increaseByScale(1.2f), false)
                }
            }
            map.invalidate()
        }
    )
}
