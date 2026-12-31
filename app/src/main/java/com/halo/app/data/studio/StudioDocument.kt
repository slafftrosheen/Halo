package com.halo.app.data.studio

import com.halo.app.data.workspace.CanvasImageRecipe
import com.halo.sdk.runtime.ink.InkCodec
import java.util.UUID

/** Source pixels remain in Workspace. A layer pins the exact version it was edited against. */
data class StudioSource(val objectId: String, val version: String)
enum class StudioLayerKind { IMAGE, INK, TEXT, RECTANGLE, ELLIPSE }
enum class StudioSymmetryAxis { VERTICAL, HORIZONTAL, RADIAL }
enum class StudioHorizontalAlignment { LEFT, CENTER, RIGHT }
enum class StudioVerticalAlignment { TOP, CENTER, BOTTOM }

data class StudioSymmetry(val axis: StudioSymmetryAxis, val repeats: Int = 2) {
    init { require(repeats in 2..12 && (axis == StudioSymmetryAxis.RADIAL || repeats == 2)) }
}

data class StudioRect(val x: Int = 0, val y: Int = 0, val width: Int = 1000, val height: Int = 1000) {
    fun insidePoster() = x >= 0 && y >= 0 && x.toLong() + width <= 1000 && y.toLong() + height <= 1000
    fun requireValid() {
        require(x in -1000..2000 && y in -1000..2000 && width in 1..3000 && height in 1..3000)
    }
}
/** Values are thousandths of the untransformed project rectangle, never screen pixels. */
data class StudioLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: StudioLayerKind,
    val bounds: StudioRect = StudioRect(),
    val visible: Boolean = true,
    val locked: Boolean = false,
    val opacity: Int = 1000,
    val rotation: Int = 0,
    val color: Int = 0xff18203a.toInt(),
    val text: String = "",
    val fontSize: Int = 80,
    val strokeWidth: Int = 5,
    val ink: String = "",
    val source: StudioSource? = null,
    val mask: StudioRect? = null,
    val brightness: Int = 0,
    val contrast: Int = 1000,
    val saturation: Int = 1000,
    val pencil: Boolean = false,
    val symmetry: StudioSymmetry? = null,
    val vector: StudioVectorGeometry? = null,
    val tone: StudioTone? = null,
    val group: StudioGroup? = null,
    val clipTo: String? = null,
    val perspective: StudioQuad? = null,
    val archiveIndex: Int? = null,
    val frameTicks: Int = 1,
) {
    fun requireValid() {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        require(name.isNotBlank() && name.length <= 120)
        bounds.requireValid(); mask?.requireValid()
        require(opacity in 0..1000 && rotation in -360..360)
        require(fontSize in 1..1000 && strokeWidth in 1..100)
        require(text.length <= 2000 && brightness in -1000..1000 && contrast in 0..3000 && saturation in 0..3000)
        require(frameTicks in 1..48)
        require(archiveIndex == null || kind == StudioLayerKind.IMAGE && archiveIndex in 0 until StudioDocument.MAX_LAYERS)
        if (kind == StudioLayerKind.IMAGE) {
            requireNotNull(source).let { require(com.halo.app.data.workspace.WorkspaceActionIds.isValid(it.objectId) && it.version.length in 1..200) }
        } else require(source == null && tone == null)
        if (kind == StudioLayerKind.INK) require(InkCodec.decode(ink) != null) else require(ink.isEmpty())
        require(!pencil || kind == StudioLayerKind.INK)
        require(symmetry == null || kind == StudioLayerKind.INK)
        require(vector == null || kind == StudioLayerKind.RECTANGLE || kind == StudioLayerKind.ELLIPSE)
        if (kind != StudioLayerKind.TEXT) require(text.isEmpty())
    }
}

data class StudioDocument(
    val width: Int = 1024,
    val height: Int = 1024,
    val background: Int = 0,
    val recipe: CanvasImageRecipe = CanvasImageRecipe(),
    val layers: List<StudioLayer> = emptyList(),
    val selectedLayerId: String? = null,
    val dpi: Int = 96,
    val fixedPoster: Boolean = false,
) {
    fun requireValid() {
        require(width in 1..4096 && height in 1..4096 && width.toLong() * height <= 12_000_000)
        require(dpi in 36..1200)
        require(layers.size <= MAX_LAYERS && layers.map { it.id }.distinct().size == layers.size)
        require(selectedLayerId == null || layers.any { it.id == selectedLayerId })
        layers.forEach(StudioLayer::requireValid)
        checkStack()
        if (fixedPoster) {
            require(width == POSTER_WIDTH && height == POSTER_HEIGHT)
            require(recipe.crop == null && !recipe.squareCrop && recipe.quarterTurns % 2 == 0 && recipe.maxEdge >= height)
            require(layers.all { it.bounds.insidePoster() }) { "Keep poster frames inside the page" }
        }
        val points = layers.filter { it.kind == StudioLayerKind.INK }.sumOf { layer ->
            requireNotNull(InkCodec.decode(layer.ink)).strokes.sumOf { it.points.size }
        }
        require(points <= MAX_DOCUMENT_POINTS)
    }
    companion object {
        const val POSTER_WIDTH = 1080
        const val POSTER_HEIGHT = 1440
        const val MAX_LAYERS = 32
        const val MAX_DOCUMENT_POINTS = 65_536
        const val MAX_HISTORY = 16
        const val MAX_ENCODED_CHARS = 2_000_000
    }
}

/** One validated command language for touch, text and voice. No command sends a network request. */
sealed interface StudioCommand {
    data class Batch(val commands: List<StudioCommand>) : StudioCommand
    data class Add(val layer: StudioLayer) : StudioCommand
    data class Replace(val layer: StudioLayer) : StudioCommand
    data class Remove(val layerId: String) : StudioCommand
    data class Move(val layerId: String, val index: Int) : StudioCommand
    data class Duplicate(val layerId: String, val name: String? = null, val resultId: String = UUID.randomUUID().toString()) : StudioCommand
    data class Position(
        val layerId: String,
        val horizontal: StudioHorizontalAlignment? = null,
        val vertical: StudioVerticalAlignment? = null,
        val offsetX: Int = 0,
        val offsetY: Int = 0,
    ) : StudioCommand {
        fun boundsFor(bounds: StudioRect): StudioRect {
            require(horizontal != null || vertical != null || offsetX != 0 || offsetY != 0)
            require(offsetX in -3000..3000 && offsetY in -3000..3000)
            val x = when (horizontal) {
                StudioHorizontalAlignment.LEFT -> 0
                StudioHorizontalAlignment.CENTER -> (1000 - bounds.width) / 2
                StudioHorizontalAlignment.RIGHT -> 1000 - bounds.width
                null -> bounds.x
            }
            val y = when (vertical) {
                StudioVerticalAlignment.TOP -> 0
                StudioVerticalAlignment.CENTER -> (1000 - bounds.height) / 2
                StudioVerticalAlignment.BOTTOM -> 1000 - bounds.height
                null -> bounds.y
            }
            return bounds.copy(x = x + offsetX, y = y + offsetY).also(StudioRect::requireValid)
        }
    }
    data class Select(val layerId: String?) : StudioCommand
    data class Transform(val recipe: CanvasImageRecipe) : StudioCommand
    data class Resize(val width: Int, val height: Int) : StudioCommand
    data class Background(val color: Int) : StudioCommand
    data class SetResolution(val dpi: Int) : StudioCommand
    data class EditPath(val layerId: String, val contour: Int, val edit: StudioNodeEdit) : StudioCommand
    data class CombineShapes(val targetId: String, val otherId: String, val operation: StudioShapeOperation,
        val keepSources: Boolean = true, val name: String? = null, val resultId: String = UUID.randomUUID().toString()) : StudioCommand
}

fun StudioDocument.apply(command: StudioCommand): StudioDocument {
    requireValid()
    fun editable(id: String): StudioLayer = requireNotNull(layers.find { it.id == id }).also { require(!it.editLocked) }
    val result = when (command) {
        is StudioStackEdit -> applyStack(command)
        is StudioCommand.Batch -> {
            require(command.commands.size in 1..64 && command.commands.none { it is StudioCommand.Batch })
            command.commands.fold(this) { document, item -> document.apply(item) }
        }
        is StudioCommand.Add -> {
            require(layers.none { it.id == command.layer.id } && command.layer.group == null && command.layer.clipTo == null)
            copy(layers = layers + command.layer, selectedLayerId = command.layer.id)
        }
        is StudioCommand.Replace -> {
            val existing = requireNotNull(layers.find { it.id == command.layer.id })
            // Unlocking is permitted; locked layers cannot otherwise be edited through another surface.
            require(existing.group?.locked != true && command.layer.group == existing.group && command.layer.clipTo == existing.clipTo)
            require(!existing.locked || command.layer == existing.copy(locked = false))
            copy(layers = layers.map { if (it.id == command.layer.id) command.layer else it })
        }
        is StudioCommand.Remove -> removeLayer(editable(command.layerId))
        is StudioCommand.Move -> moveIndividual(editable(command.layerId), command.index)
        is StudioCommand.Duplicate -> {
            val source = editable(command.layerId)
            require(layers.size < StudioDocument.MAX_LAYERS && layers.none { it.id == command.resultId })
            val duplicate = source.copy(id = command.resultId, name = command.name ?: "Copy of ${source.name}".take(120))
            applyStack(StudioStackEdit.Insert(source.id, duplicate))
        }
        is StudioCommand.Position -> {
            val layer = editable(command.layerId)
            val positioned = layer.copy(bounds = command.boundsFor(layer.bounds))
            copy(layers = layers.map { if (it.id == layer.id) positioned else it }, selectedLayerId = layer.id)
        }
        is StudioCommand.Select -> copy(selectedLayerId = command.layerId)
        is StudioCommand.Transform -> copy(recipe = command.recipe)
        is StudioCommand.Resize -> copy(width = command.width, height = command.height)
        is StudioCommand.Background -> copy(background = command.color)
        is StudioCommand.SetResolution -> copy(dpi = command.dpi)
        is StudioCommand.EditPath -> {
            val layer = editable(command.layerId)
            val shape = requireNotNull(layer.vector).editPath(command.contour, command.edit)
            copy(layers = layers.map { if (it.id == layer.id) layer.copy(vector = shape) else it }, selectedLayerId = layer.id)
        }
        is StudioCommand.CombineShapes -> combineShapes(command)
    }
    return result.also(StudioDocument::requireValid)
}
