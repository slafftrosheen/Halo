package com.halo.app.data.studio

import java.util.UUID

/** Coordinates are thousandths of the layer, clockwise from its unrotated top left. */
data class StudioCorner(val x: Int, val y: Int) {
    init { require(x in 0..1000 && y in 0..1000) }
}

data class StudioQuad(val corners: List<StudioCorner>) {
    init {
        require(corners.size == 4)
        // Reject folds, singular transforms and almost collinear edges before reaching Skia.
        corners.indices.forEach { index ->
            val a = corners[index]
            val b = corners[(index + 1) % 4]
            val c = corners[(index + 2) % 4]
            require((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x) >= 2_500)
        }
    }

    companion object {
        val flat = StudioQuad(listOf(StudioCorner(0, 0), StudioCorner(1000, 0),
            StudioCorner(1000, 1000), StudioCorner(0, 1000)))
    }
}

/** A group is a contiguous run, bottom to top. Null cel means ordinary simultaneous layers.
 * Group visibility and locking never replace a member's individual flags. */
data class StudioGroup(
    val id: String,
    val name: String,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val cel: String? = null,
    val onion: Int = 220,
    val fps: Int = 6,
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        require(name.isNotBlank() && name.length <= 120 && name.none(Char::isISOControl))
        require(onion in 0..800 && fps in 1..24)
    }
}

val StudioLayer.editLocked: Boolean get() = locked || group?.locked == true
val StudioLayer.inPicture: Boolean get() = visible && opacity > 0 && group?.visible != false &&
    (group?.cel == null || group.cel == id)

/** A disabled base also hides every clipped layer above it. Project and exchange files keep those bytes. */
internal fun StudioDocument.hiddenLayerCount(): Int {
    val inactive = layers.filterNot { it.inPicture }.mapTo(hashSetOf()) { it.id }
    return layers.count { !it.inPicture || it.clipTo in inactive }
}

internal fun StudioDocument.checkStack() {
    val groups = layers.mapNotNull { it.group }.distinctBy { it.id }
    for (group in groups) {
        val indices = layers.indices.filter { layers[it].group?.id == group.id }
        require(indices.size >= 2 && indices.last() - indices.first() + 1 == indices.size)
        require(indices.all { layers[it].group == group })
        if (group.cel != null) {
            require(indices.any { layers[it].id == group.cel && layers[it].visible && layers[it].opacity > 0 })
            require(indices.none { layers[it].clipTo != null })
        }
    }
    var base: StudioLayer? = null
    for (layer in layers) {
        val target = layer.clipTo
        if (target == null) base = layer else {
            require(base != null && base.id == target && base.group == layer.group)
        }
    }
}

sealed interface StudioStackEdit : StudioCommand {
    data class Group(val ids: List<String>, val name: String, val resultId: String = UUID.randomUUID().toString()) : StudioStackEdit
    data class Ungroup(val id: String) : StudioStackEdit
    data class ChangeGroup(val id: String, val name: String? = null, val visible: Boolean? = null,
        val locked: Boolean? = null) : StudioStackEdit
    data class ShiftGroup(val id: String, val dx: Int, val dy: Int) : StudioStackEdit
    data class OrderGroup(val id: String, val forward: Boolean) : StudioStackEdit
    data class Clip(val id: String, val base: String?) : StudioStackEdit
    data class Perspective(val id: String, val quad: StudioQuad?) : StudioStackEdit
    data class AddFrame(val after: String, val name: String, val duplicate: Boolean,
        val seriesName: String? = null, val resultId: String = UUID.randomUUID().toString(),
        val seriesId: String = UUID.randomUUID().toString()) : StudioStackEdit
    data class Exposure(val id: String, val ticks: Int) : StudioStackEdit
    data class Frames(val id: String, val cel: String?, val onion: Int, val fps: Int) : StudioStackEdit
    /** Pixel and tone copies must enter the same group without ever splitting an unrelated run. */
    data class Insert(val above: String, val layer: StudioLayer, val hideOriginal: Boolean = false) : StudioStackEdit
}

internal fun StudioDocument.members(group: StudioGroup): List<StudioLayer> = layers.filter { it.group?.id == group.id }

internal fun StudioDocument.clipCandidate(layer: StudioLayer): StudioLayer? {
    if (layer.editLocked || layer.group?.cel != null || layer.clipTo != null || layers.any { it.clipTo == layer.id }) return null
    val previous = layers.getOrNull(layers.indexOf(layer) - 1) ?: return null
    if (layer.group != previous.group) return null
    return previous.clipTo?.let { id -> layers.single { it.id == id } } ?: previous
}

internal fun StudioDocument.moveIndividual(layer: StudioLayer, index: Int): StudioDocument {
    val old = layers.indexOf(layer)
    require(index in layers.indices && old >= 0)
    require((minOf(old, index)..maxOf(old, index)).all { !layers[it].editLocked && layers[it].group == layer.group })
    return copy(layers = layers.toMutableList().apply { removeAt(old); add(index, layer) }).also { it.checkStack() }
}

internal fun StudioDocument.canMoveLayer(layer: StudioLayer, index: Int) =
    index != layers.indexOf(layer) && runCatching { moveIndividual(layer, index) }.isSuccess

internal fun StudioDocument.moveGroup(group: StudioGroup, forward: Boolean): StudioDocument {
    val original = members(group)
    require(original.isNotEmpty() && original.none { it.editLocked })
    val adjacent = if (forward) layers.indexOf(original.last()) + 1 else layers.indexOf(original.first()) - 1
    val neighbor = requireNotNull(layers.getOrNull(adjacent))
    val other = neighbor.group?.let { members(it) } ?: layers.filter {
        (it.clipTo ?: it.id) == (neighbor.clipTo ?: neighbor.id)
    }
    require(other.none { it.editLocked })
    val start = layers.indexOf(if (forward) original.first() else other.first())
    val newOrder = if (forward) other + original else original + other
    return copy(layers = layers.take(start) + newOrder + layers.drop(start + newOrder.size)).also { it.checkStack() }
}

internal fun StudioDocument.removeLayer(layer: StudioLayer): StudioDocument {
    require(!layer.editLocked && layers.none { it.clipTo == layer.id }) { "Release the clipped layers first" }
    val remaining = layers - layer
    val group = layer.group
    val replacement = if (group != null) {
        val siblings = remaining.filter { it.group == group }
        when {
            siblings.size < 2 -> null
            group.cel != layer.id -> group
            else -> group.copy(cel = siblings.firstOrNull { it.visible && it.opacity > 0 }?.id)
        }
    } else null
    return copy(layers = remaining.map { if (group != null && it.group == group) it.copy(group = replacement) else it },
        selectedLayerId = selectedLayerId.takeUnless { it == layer.id })
}

internal fun StudioDocument.applyStack(edit: StudioStackEdit): StudioDocument {
    fun group(id: String) = requireNotNull(layers.firstOrNull { it.group?.id == id }?.group)
    fun change(before: StudioGroup, after: StudioGroup?) = copy(layers = layers.map {
        if (it.group == before) it.copy(group = after) else it
    })
    fun modify(id: String, action: (StudioLayer) -> StudioLayer): StudioDocument {
        val current = layers.single { it.id == id }
        require(!current.editLocked)
        return copy(layers = layers.map { if (it.id == id) action(it) else it }, selectedLayerId = id)
    }
    return when (edit) {
        is StudioStackEdit.Group -> {
            require(edit.ids.size in 2..StudioDocument.MAX_LAYERS && edit.ids.toSet().size == edit.ids.size)
            val chosen = layers.filter { it.id in edit.ids }
            require(chosen.size == edit.ids.size && chosen.all { !it.editLocked && it.group == null })
            require(layers.none { it.group?.id == edit.resultId })
            val created = StudioGroup(edit.resultId, edit.name)
            copy(layers = layers.map { if (it in chosen) it.copy(group = created) else it },
                selectedLayerId = selectedLayerId?.takeIf { it in edit.ids } ?: chosen.last().id)
        }
        is StudioStackEdit.Ungroup -> {
            val current = group(edit.id)
            require(!current.locked)
            change(current, null)
        }
        is StudioStackEdit.ChangeGroup -> {
            val current = group(edit.id)
            require(edit.visible != null || edit.locked != null || edit.name != null)
            require(!current.locked || edit.locked == false && edit.visible == null && edit.name == null)
            change(current, current.copy(name = edit.name ?: current.name, visible = edit.visible ?: current.visible,
                locked = edit.locked ?: current.locked))
        }
        is StudioStackEdit.ShiftGroup -> {
            val current = group(edit.id)
            require(edit.dx in -3000..3000 && edit.dy in -3000..3000 && (edit.dx != 0 || edit.dy != 0))
            require(members(current).none { it.editLocked })
            copy(layers = layers.map { item ->
                if (item.group != current) item else item.copy(bounds = item.bounds.copy(
                    x = item.bounds.x + edit.dx, y = item.bounds.y + edit.dy))
            })
        }
        is StudioStackEdit.OrderGroup -> moveGroup(group(edit.id), edit.forward)
        is StudioStackEdit.Clip -> modify(edit.id) { item ->
            if (edit.base != null) require(clipCandidate(item)?.id == edit.base)
            else require(item.clipTo != null)
            item.copy(clipTo = edit.base)
        }
        is StudioStackEdit.Perspective -> modify(edit.id) { it.copy(perspective = edit.quad?.takeUnless { q -> q == StudioQuad.flat }) }
        is StudioStackEdit.AddFrame -> insertFrame(edit)
        is StudioStackEdit.Exposure -> modify(edit.id) { item ->
            require(item.group?.cel != null && item.visible && item.opacity > 0 && edit.ticks in 1..48)
            item.copy(frameTicks = edit.ticks)
        }
        is StudioStackEdit.Frames -> {
            val current = group(edit.id)
            require(!current.locked)
            change(current, current.copy(cel = edit.cel, onion = edit.onion, fps = edit.fps))
                .copy(selectedLayerId = edit.cel ?: selectedLayerId)
        }
        is StudioStackEdit.Insert -> {
            val source = layers.single { it.id == edit.above }
            require(source.group?.locked != true && edit.layer.id != source.id)
            val oldGroup = source.group
            val makeCurrent = oldGroup?.cel == source.id
            val group = if (makeCurrent) oldGroup?.copy(cel = edit.layer.id) else oldGroup
            val changeBase = edit.hideOriginal && source.clipTo == null
            if (edit.hideOriginal) require(!source.editLocked)
            val index = if (changeBase) layers.indexOf(source) + 1
                else layers.indexOfLast { it.id == source.id || it.clipTo == source.id } + 1
            val inserted = edit.layer.copy(group = group, clipTo = source.clipTo)
            val updated = layers.map { layer ->
                val member = if (makeCurrent && layer.group == oldGroup) layer.copy(group = group) else layer
                when {
                    source.id == layer.id && edit.hideOriginal -> member.copy(visible = false)
                    changeBase && layer.clipTo == source.id -> {
                        require(!layer.editLocked)
                        member.copy(clipTo = inserted.id)
                    }
                    else -> member
                }
            }
            copy(layers = updated.toMutableList().apply { add(index, inserted) }, selectedLayerId = inserted.id)
        }
    }.also { it.checkStack() }
}

/** Selecting an exposed drawing moves the playhead. Merely inspecting a disabled layer or a
 * locked group must leave the saved image unchanged. */
internal fun StudioDocument.chooseLayer(id: String?): StudioCommand {
    val item = layers.firstOrNull { it.id == id } ?: return StudioCommand.Select(id)
    val group = item.group
    return if (group != null && !group.locked && group.visible && group.cel != null &&
        group.cel != item.id && item.visible && item.opacity > 0) {
        StudioStackEdit.Frames(group.id, item.id, group.onion, group.fps)
    } else StudioCommand.Select(id)
}

/** Animation playback never writes a selection or toggles a stored visibility flag. */
internal fun StudioDocument.frameView(group: StudioGroup, cel: String, ghosts: Int = 0, omitCel: Boolean = false): StudioDocument {
    val sequence = members(group).filter { it.visible && it.opacity > 0 }
    require(group.visible && sequence.none { it.clipTo != null } && ghosts in 0..800)
    val index = sequence.indexOfFirst { it.id == cel }
    require(index >= 0)
    val exposure = buildList {
        if (ghosts > 0) for (other in listOfNotNull(sequence.getOrNull(index - 1), sequence.getOrNull(index + 1))) {
            add(other.copy(group = null, opacity = (other.opacity * ghosts + 500) / 1000))
        }
        if (!omitCel) add(sequence[index].copy(group = null))
    }
    val start = layers.indexOfFirst { it.group == group }
    val result = layers.take(start) + exposure + layers.drop(start + members(group).size)
    return copy(layers = result, selectedLayerId = if (omitCel) null else cel)
}

internal fun StudioDocument.inkUnderlay(layer: StudioLayer): StudioDocument {
    val group = layer.group
    val backdrop = if (group?.visible == true && group.cel != null && layer.visible && layer.opacity > 0) {
        frameView(group, layer.id, group.onion, omitCel = true)
    } else if (group?.visible == false) this
    else copy(layers = layers.map { if (it.id == layer.id) it.copy(visible = false) else it }, selectedLayerId = null)
    return backdrop.copy(recipe = recipe.copy(quarterTurns = 0, mirrorHorizontal = false, squareCrop = false, crop = null))
}

/** Render a layer without a dangling group or clipping relation. Used by pixel tools and swatches. */
internal fun StudioDocument.isolated(layer: StudioLayer): StudioDocument =
    copy(background = 0, layers = listOf(layer.copy(group = null, clipTo = null)), selectedLayerId = layer.id)

internal data class StudioPlane(val base: StudioLayer, val overlays: List<StudioLayer>) {
    val visible get() = base.inPicture
    val activeOverlays get() = overlays.filter { it.inPicture }
}

internal fun StudioDocument.planes(): List<StudioPlane> = buildList {
    var position = 0
    while (position < layers.size) {
        val layer = layers[position++]
        val start = position
        while (position < layers.size && layers[position].clipTo == layer.id) position++
        add(StudioPlane(layer, layers.subList(start, position)))
    }
}
