package com.halo.providers.litert.models

/**
 * Distinguishes a publisher's modalities from what Halo's native EmbeddingEngine
 * adapter actually accepts. Do not reuse generation-model supportsVision:
 * it means image-conditioned *generation*, not cross-modal retrieval.
 */
enum class EmbeddingInputModality { TEXT, IMAGE, AUDIO, VIDEO }

data class LocalEmbeddingModalityStatus(
    val publisherModalities: Set<EmbeddingInputModality>,
    /** Consumer source/index/retrieval path, including host-side composition such as sampled video frames. */
    val wiredModalities: Set<EmbeddingInputModality>,
    val userDescription: String,
    /** Native adapter source exists; modalities not in wired still need a consumer workflow or device proof. */
    val nativeAdapterModalities: Set<EmbeddingInputModality> = wiredModalities,
) {
    fun canEmbed(modality: EmbeddingInputModality): Boolean = modality in wiredModalities
}

object LocalEmbeddingModalityPolicy {
    fun forCatalog(model: LiteRtCatalogModel): LocalEmbeddingModalityStatus {
        if (model.task != LiteRtArtifactTask.EMBEDDING) return LocalEmbeddingModalityStatus(
            emptySet(), emptySet(), "This model does not provide semantic embeddings."
        )
        if (model == LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M) return LocalEmbeddingModalityStatus(
            publisherModalities = setOf(EmbeddingInputModality.TEXT),
            wiredModalities = setOf(EmbeddingInputModality.TEXT),
            userDescription = "Search text locally. This smaller model works with text only.",
        )
        // Exact known publisher family. An imported model with a similar name
        // must not inherit permissions or capabilities from this catalog entry.
        val isGemma2 = model.id == LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id &&
            model.sha256 == LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.sha256 &&
            model.revision == LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.revision
        return if (isGemma2) LocalEmbeddingModalityStatus(
            publisherModalities = setOf(EmbeddingInputModality.TEXT, EmbeddingInputModality.IMAGE,
                EmbeddingInputModality.AUDIO, EmbeddingInputModality.VIDEO),
            wiredModalities = setOf(EmbeddingInputModality.TEXT,EmbeddingInputModality.IMAGE,
                EmbeddingInputModality.AUDIO,EmbeddingInputModality.VIDEO),
            userDescription = "EmbeddingGemma 2 can represent text, pictures, audio and video. " +
                "Halo can search text, explicitly selected Notebook pictures, audio attachments, and short video clips locally. " +
                "Picture search uses full PNG/JPEG images; audio search converts recordings to mono 16 kHz; " +
                "video search averages four evenly sampled interior frames and does not process audio tracks. " +
                "Media search requires compatible CPU encoders and device qualification is pending. " +
                "This model finds related content, but does not generate image descriptions.",
            nativeAdapterModalities = setOf(EmbeddingInputModality.TEXT,
                EmbeddingInputModality.IMAGE,EmbeddingInputModality.AUDIO),
        ) else LocalEmbeddingModalityStatus(
            publisherModalities = emptySet(),
            wiredModalities = emptySet(),
            userDescription = "This embedding artifact has not been qualified for Halo. " +
                "Inspect its exact model metadata and verify the supported input types on this device.",
        )
    }
}
