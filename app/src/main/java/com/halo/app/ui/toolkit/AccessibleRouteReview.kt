package com.halo.app.ui.toolkit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.data.toolkit.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.instruments.EditorReview
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Coordinates only, longitude first. The provider URL and route profile are fixed by the app. */
internal fun wheelchairDirections(start: HaloMapCoordinate, end: HaloMapCoordinate): String {
    require(HaloMapsStore.straightLineKm(start, end) > .0001)
    fun point(value: HaloMapCoordinate) = "[${value.longitude},${value.latitude}]"
    val body = """{"waypoints":[${point(start)},${point(end)}],"profile":"WHEELCHAIR","preference":"RECOMMENDED"}"""
    return "https://routing.heigit.org/ors/#directions=" + URLEncoder.encode(body, "UTF-8")
}

internal data class MapAccessRequest(
    val start: HaloMapCoordinate, val end: HaloMapCoordinate,
    val origin: HaloSavedPlace?, val destination: HaloSavedPlace?,
    val authority: HaloRecordAuthority, val token: String = UUID.randomUUID().toString(),
    val expires: Long = SystemClock.elapsedRealtime() + 120000L,
) {
    init {
        require(origin == null || origin.coordinate == start)
        require(destination == null || destination.coordinate == end)
        wheelchairDirections(start, end)
    }
    fun verify(context: Context) {
        authority.verify(context, Graph.haloPause)
        require(SystemClock.elapsedRealtime() < expires)
    }
    suspend fun recheck(context: Context) {
        verify(context)
        if (origin != null) require(HaloMapsStore.readPlace(origin.id) == origin)
        if (destination != null) require(HaloMapsStore.readPlace(destination.id) == destination)
        verify(context)
    }
    fun launchAfterConfirmation(context: Context) {
        verify(context)
        check(Graph.powerModeEnabled())
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wheelchairDirections(start, end))))
    }
}

/** Navigation holds a short-lived opaque ticket, never coordinates, place IDs or titles. */
internal object MapAccessReviews {
    private val request = AtomicReference<MapAccessRequest?>()
    fun present(next: MapAccessRequest): Boolean {
        next.verify(Graph.applicationContext)
        if (!request.compareAndSet(null, next)) return false
        val route = com.halo.app.ui.shell.HaloDeepLinks.PREFIX + "maps?pane=access-${next.token}"
        if (!Graph.requestedHaloScreen.compareAndSet(null, route)) {
            request.compareAndSet(next, null)
            return false
        }
        val id = next.token
        Handler(Looper.getMainLooper()).postDelayed({
            val old = request.get()
            if (old?.token == id) request.compareAndSet(old, null)
        }, 120000L)
        return true
    }

    fun claim(token: String, context: Context): MapAccessRequest? {
        val value = request.get()?.takeIf { it.token == token } ?: return null
        if (!request.compareAndSet(value, null)) return null
        return runCatching { value.verify(context); value }.getOrNull()
    }
}

@Composable
internal fun AccessibleRouteReview(review: MapAccessRequest, busy: Boolean, online: Boolean,
                                   dismiss: () -> Unit, send: () -> Unit) {
    var expired by remember(review) { mutableStateOf(SystemClock.elapsedRealtime() >= review.expires) }
    LaunchedEffect(review) {
        kotlinx.coroutines.delay((review.expires - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        expired = true
    }
    EditorReview(stringResource(R.string.editor_map_review_step), dismiss, stringResource(R.string.editor_map_step_send),
        enabled = !expired && online, busy = busy, onApply = send) {
        Text(stringResource(R.string.editor_map_step_requested), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.halo11_tool_map_origin), style = MaterialTheme.typography.labelLarge)
        Text(review.start.toString())
        Text(stringResource(R.string.halo11_tool_map_destination), style = MaterialTheme.typography.labelLarge)
        Text(review.end.toString())
        HorizontalDivider()
        Text(stringResource(R.string.editor_map_step_external))
        if (expired || !online) Text(stringResource(if (expired) R.string.editor_map_step_expired else R.string.editor_map_step_power),
            color = MaterialTheme.colorScheme.error)
    }
}
