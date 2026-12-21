package com.halo.app.ui.screens.settings

import com.halo.providers.litert.models.LiteRtCatalogModel
import com.halo.providers.litert.models.LocalModelDescriptor
import com.halo.providers.litert.models.LiteRtArtifactTask
import com.halo.providers.litert.models.LiteRtGenerationAdmission
import com.halo.app.ai.CuratedLocalCatalog
import com.halo.providers.litert.models.DownloadState

internal enum class ModelSizeLimit(val gb: Int) {
    ANY(0), ONE(1), TWO(2), FOUR(4);
    fun matches(bytes: Long) = this == ANY || bytes in 1L..(gb * 1_000_000_000L)
}

internal fun transferCounts(states: Map<String, DownloadState>, files: List<LocalModelDescriptor>,
    visibleIds: Set<String>): Pair<Int, Int> {
    val inventory = files.associateBy { it.id }
    fun count(filter: LocalInventoryFilter) = visibleIds.count { id ->
        filter.matches(inventory[id], states[id] ?: DownloadState.NotInstalled)
    }
    return count(LocalInventoryFilter.TRANSFERRING) to count(LocalInventoryFilter.ATTENTION)
}

internal enum class DownloadScope {
    ALL, MINE, PUBLIC;

    fun matches(model: LiteRtCatalogModel?, installed: Boolean, state: DownloadState?): Boolean = when (this) {
        ALL -> true
        MINE -> installed || (state != null && state != DownloadState.NotInstalled && state != DownloadState.Installed)
        PUBLIC -> model?.directDownloadAllowed == true
    }
}

internal fun transferPriority(state: DownloadState?): Int = when (state) {
    DownloadState.Queued, DownloadState.Preparing, is DownloadState.Downloading, is DownloadState.Verifying -> 0
    is DownloadState.Paused, is DownloadState.Failed -> 1
    else -> 2
}

internal fun DownloadState?.hasSavedPartial(): Boolean =
    this is DownloadState.Paused || (this is DownloadState.Failed && resumable)

internal enum class LocalModelUse(val label: String) {
    ALL("All models"), TEXT("Text only"), VISION("Image understanding"), AUDIO("Audio understanding"), EMBEDDINGS("Embeddings / search"), TOOLS("Tool candidates");
    fun matches(vision: Boolean, audio: Boolean, tools: Boolean): Boolean = when (this) {
        ALL -> true
        EMBEDDINGS -> false
        TEXT -> !vision && !audio
        VISION -> vision
        AUDIO -> audio
        TOOLS -> tools
    }
}

internal fun localGenerationIsCurrent(descriptor: LocalModelDescriptor?, proven: Boolean): Boolean =
    descriptor?.valid == true && proven

internal fun canRequestHubAccess(model: LiteRtCatalogModel, developer: Boolean): Boolean =
    model.requiresLicenseAcceptance && (developer || CuratedLocalCatalog.entry(model) != null)

private fun compactModelName(text: String) = text.filter(Char::isLetterOrDigit)

internal fun browseLocalModels(models: List<LiteRtCatalogModel>, query: String, use: LocalModelUse): List<LiteRtCatalogModel> {
    val search = query.trim()
    val compact = compactModelName(search)
    return models.filter { model ->
        (if (use == LocalModelUse.EMBEDDINGS) model.task == LiteRtArtifactTask.EMBEDDING
         else if (use == LocalModelUse.ALL) true
         else LiteRtGenerationAdmission.permitted(model, model.filename) &&
             use.matches(model.supportsVision, model.supportsAudio, model.supportsTools || model.toolCallPreference != com.halo.providers.litert.models.LiteRtToolCallPreference.NONE)) &&
        (search.isEmpty() || listOf(model.displayName, model.id, model.repoId, model.filename, model.family)
            .any { it.contains(search, true) || (compact.isNotEmpty() && compactModelName(it).contains(compact, true)) })
    }
}

internal enum class LocalInventoryFilter(val label: String) {
    ALL("All files and downloads"), ON_DEVICE("On this phone"), AVAILABLE("Available to download"),
    TRANSFERRING("In progress"), ATTENTION("Needs attention");
    fun matches(descriptor: LocalModelDescriptor?, state: com.halo.providers.litert.models.DownloadState): Boolean {
        val active = state is com.halo.providers.litert.models.DownloadState.Queued ||
            state is com.halo.providers.litert.models.DownloadState.Preparing ||
            state is com.halo.providers.litert.models.DownloadState.Downloading ||
            state is com.halo.providers.litert.models.DownloadState.Verifying
        return when (this) {
            ALL -> true
            ON_DEVICE -> descriptor != null
            AVAILABLE -> descriptor == null && !active && state !is com.halo.providers.litert.models.DownloadState.Paused
            TRANSFERRING -> active || state is com.halo.providers.litert.models.DownloadState.Paused
            ATTENTION -> descriptor?.valid == false || state is com.halo.providers.litert.models.DownloadState.Failed
        }
    }
}
