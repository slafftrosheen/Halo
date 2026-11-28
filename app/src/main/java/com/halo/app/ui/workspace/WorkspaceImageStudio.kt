package com.halo.app.ui.workspace

import com.halo.app.ai.WorkspaceImageService
import com.halo.app.ai.WorkspaceImageChoice
import com.halo.app.ai.ImageSpendPreview
import com.halo.app.online.OnlineOperationRejected
import com.halo.app.online.OnlineProblem
import com.halo.app.online.onlineProviderProblem
import com.halo.sdk.provider.AiProviderException
import com.halo.app.data.workspace.NoteAttachment
import com.halo.app.data.workspace.NotebookAssetRepository
import com.halo.sdk.provider.AiImageResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.math.BigDecimal

data class ImageStudioState(
    val choices: List<WorkspaceImageChoice> = emptyList(), val selected: WorkspaceImageChoice? = null,
    val prompt: String = "", val result: AiImageResult? = null, val resultPrompt: String = "",
    val busy: Boolean = false, val saving: Boolean = false, val loading: Boolean = false,
    val error: String? = null, val referenceLabel: String? = null,
    val spendPreview: ImageSpendPreview? = null, val onlineError: OnlineProblem? = null,
    val preparingSpend: Boolean = false,
    val referenceBytes: ByteArray? = null,
    val editing: Boolean = false,
    val referenceUnavailable: Boolean = false,
    val resultLabel: String? = null,
    val catalogueWarning: Boolean = false,
)
/** Screen-owned draft: dismissing never publishes an image or destroys an original. */
class WorkspaceImageStudio(
    private val scope: CoroutineScope, private val service: WorkspaceImageService,
    private val assets: NotebookAssetRepository,
    private val save: suspend (AiImageResult, String) -> Unit,
) {
    private val mutable = MutableStateFlow(ImageStudioState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    private var preparation = 0L
    private var modelsLoading = false
    private var selectedIdentity: Pair<String, String>? = null
    private var referenceLoading = false
    private var referenceFailed = false
    private fun loadingChanged() { mutable.value = mutable.value.copy(loading = modelsLoading || referenceLoading) }
    private fun referencePrepared(version: Long) {
        if (version != preparation) return
        referenceLoading = false
        refresh()
        loadingChanged()
    }
    private var origin: com.halo.sdk.provider.RemoteDispatchProvenance? = null
    private var reference: ByteArray? = null
    private var referenceMime = "image/png"
    private var referenceObjectId: String? = null
    private data class Pending(val choice: WorkspaceImageChoice, val prompt: String, val input: ByteArray?, val mime: String,
        val preview: ImageSpendPreview, val referenceObjectId: String?,
        val provenance: com.halo.sdk.provider.RemoteDispatchProvenance?)
    private var pending: Pending? = null
    private fun invalidateApproval() {
        service.discardSpend(pending?.preview)
        pending = null
        mutable.value = mutable.value.copy(spendPreview = null)
    }
    fun dismissSpend() { invalidateApproval() }
    fun refresh() {
        if (modelsLoading || mutable.value.busy || mutable.value.saving) return
        invalidateApproval()
        modelsLoading = true; loadingChanged()
        scope.launch {
            try {
                val catalogue = service.catalogue(); val last = service.lastChoice()
                val choices = catalogue.models.filter { if (referenceObjectId != null) it.model.supportsEditing else !it.model.requiresReference }
                val current = mutable.value
                val preferred = selectedIdentity
                val selected = if (preferred == null) {
                    choices.firstOrNull { it.providerId == last.first && it.model.id == last.second } ?: choices.firstOrNull()
                } else choices.firstOrNull { it.providerId == preferred.first && it.model.id == preferred.second }
                selected?.let { selectedIdentity = it.providerId to it.model.id }
                mutable.value = current.copy(choices = choices, selected = selected,
                    catalogueWarning = catalogue.errors.isNotEmpty(),
                    error = when {
                        current.referenceUnavailable -> current.error
                        choices.isEmpty() && current.editing -> "No available models support editing this image. Check provider setup, then refresh."
                        choices.isEmpty() -> "No image models are available. Check provider setup, then refresh."
                        selected == null -> "The previous image model is unavailable. Choose a model to continue."
                        else -> null
                    })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = mutable.value.copy(error = "Image models could not be loaded. Refresh to try again.") }
            finally { modelsLoading = false; loadingChanged() }
        }
    }
    fun select(choice: WorkspaceImageChoice) {
        val current = mutable.value
        if (current.busy || current.saving || current.loading || choice !in current.choices) return
        invalidateApproval()
        selectedIdentity = choice.providerId to choice.model.id
        mutable.value = mutable.value.copy(selected = choice, error = current.error.takeIf { current.referenceUnavailable }, onlineError = null)
    }
    fun prompt(text: String) {
        if (!mutable.value.busy && !mutable.value.saving) { invalidateApproval(); mutable.value = mutable.value.copy(prompt = text.take(4000)) }
    }
    fun prepare(attachment: NoteAttachment? = null) {
        if (mutable.value.busy || mutable.value.saving) return
        invalidateApproval()
        val version = ++preparation
        selectedIdentity = null
        origin = null
        reference = null; referenceFailed = false
        referenceObjectId = attachment?.noteId
        referenceLoading = attachment != null; loadingChanged()
        referenceMime = attachment?.mimeType ?: "image/png"
        mutable.value = mutable.value.copy(choices = emptyList(), selected = null, result = null, resultLabel = null, resultPrompt = "", referenceBytes = null,
            editing = attachment != null, referenceUnavailable = false,
            prompt = if (attachment != null) "" else mutable.value.prompt, referenceLabel = attachment?.displayName, error = null, onlineError = null)
        if (attachment == null) { refresh(); return }
        scope.launch {
            try { val bytes = assets.readImage(attachment); if (version == preparation) { reference = bytes; mutable.value = mutable.value.copy(referenceBytes = bytes) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (version == preparation) { referenceFailed = true; mutable.value = mutable.value.copy(referenceUnavailable = true, error = "The reference image could not be read. Close and select the image again.") } }
            finally { referencePrepared(version) }
        }
    }
    /** Existing proposal/consent owner can also edit a bounded local Studio composition. */
    fun prepareReference(bytes: ByteArray, mime: String, objectId: String, label: String,
        provenance: com.halo.sdk.provider.RemoteDispatchProvenance? = null) {
        if (mutable.value.busy || mutable.value.saving) return
        invalidateApproval()
        val version = ++preparation
        selectedIdentity = null
        origin = provenance?.copy(categories = provenance.categories.toSet())
        reference = null; referenceFailed = false; referenceObjectId = objectId; referenceMime = mime
        referenceLoading = true; loadingChanged()
        mutable.value = mutable.value.copy(choices = emptyList(), selected = null, result = null, resultLabel = null, resultPrompt = "", referenceBytes = null,
            editing = true, referenceUnavailable = false, prompt = "", referenceLabel = label, error = null, onlineError = null)
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    require(bytes.size in 1..32_000_000 && mime in setOf("image/png", "image/jpeg", "image/webp"))
                    val copy = bytes.copyOf()
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(copy, 0, copy.size, bounds)
                    require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384)
                    copy
                }
                if (version == preparation) { reference = snapshot; mutable.value = mutable.value.copy(referenceBytes = snapshot) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (version == preparation) {
                referenceFailed = true; mutable.value = mutable.value.copy(referenceUnavailable = true,
                    error = "The reference image could not be read. Close and select the image again.")
            } }
            finally { referencePrepared(version) }
        }
    }
    /** First tap prepares a local quote/consent screen; it never sends a generation request. */
    fun generate(editPreview: Boolean = false) {
        val current = mutable.value
        val choice = current.selected ?: return
        if (current.busy || current.saving || current.loading || current.prompt.isBlank() || referenceFailed) return
        invalidateApproval()
        val input = if (editPreview) current.result?.bytes ?: reference else reference
        val mime = if (editPreview) current.result?.mimeType ?: referenceMime else referenceMime
        val provenance = origin
        val version = ++generation
        mutable.value = mutable.value.copy(busy = true, preparingSpend = true, error = null, onlineError = null)
        job = scope.launch {
            try {
                val sourceId = referenceObjectId
                val preview = withContext(com.halo.sdk.provider.RemoteDispatchContext.provenance.asContextElement(provenance)) {
                    service.prepareSpend(choice, current.prompt, input, mime, sourceId)
                }
                if (version == generation) {
                    pending = Pending(choice, current.prompt, input, mime, preview, sourceId, provenance)
                    mutable.value = mutable.value.copy(spendPreview = preview)
                } else service.discardSpend(preview)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: OnlineOperationRejected) { if (version == generation) mutable.value = mutable.value.copy(onlineError = error.problem) }
            catch (_: com.halo.sdk.provider.RemoteDispatchBlocked) { if (version == generation) mutable.value = mutable.value.copy(onlineError = OnlineProblem.PRIVACY) }
            catch (error: AiProviderException) { if (version == generation) mutable.value = mutable.value.copy(onlineError = onlineProviderProblem(error)) }
            catch (error: com.halo.app.ai.WorkspaceImageUnavailable) { if (version == generation) mutable.value = mutable.value.copy(error = error.message) }
            catch (_: Exception) { if (version == generation) mutable.value = mutable.value.copy(error = "Couldn't generate an image. Check cloud sharing, provider credentials, and model access, then retry.") }
            finally { if (version == generation) mutable.value = mutable.value.copy(busy = false, preparingSpend = false) }
        }
    }
    fun confirmSpend(reservationUsd: BigDecimal) {
        val request = pending ?: return
        if (mutable.value.busy || mutable.value.saving) return
        pending = null // Double taps cannot launch two jobs with the same consent.
        val version = ++generation
        mutable.value = mutable.value.copy(busy = true, spendPreview = null, error = null, onlineError = null)
        job = scope.launch {
            try {
                val image = withContext(com.halo.sdk.provider.RemoteDispatchContext.provenance.asContextElement(request.provenance)) {
                    service.generate(request.choice, request.prompt, request.input, request.mime,
                        request.preview, reservationUsd, acknowledgeUnknownCost = true, referenceObjectId = request.referenceObjectId)
                }
                if (version == generation) mutable.value = mutable.value.copy(result = image, resultPrompt = request.prompt,
                    resultLabel = "${request.choice.providerName} · ${request.choice.model.displayName}")
            } catch (cancelled: TimeoutCancellationException) { if (version == generation) mutable.value = mutable.value.copy(error = "Image generation timed out. Your previous preview is kept.") }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: OnlineOperationRejected) { if (version == generation) mutable.value = mutable.value.copy(onlineError = error.problem) }
            catch (_: com.halo.sdk.provider.RemoteDispatchBlocked) { if (version == generation) mutable.value = mutable.value.copy(onlineError = OnlineProblem.PRIVACY) }
            catch (error: AiProviderException) { if (version == generation) mutable.value = mutable.value.copy(onlineError = onlineProviderProblem(error)) }
            catch (error: com.halo.app.ai.WorkspaceImageUnavailable) { if (version == generation) mutable.value = mutable.value.copy(error = error.message) }
            catch (_: Exception) { if (version == generation) mutable.value = mutable.value.copy(error = "Couldn't generate an image. Check cloud sharing, provider credentials, and model access, then retry.") }
            finally { if (version == generation) mutable.value = mutable.value.copy(busy = false, preparingSpend = false) }
        }
    }
    fun cancel() { generation++; job?.cancel(); invalidateApproval(); mutable.value = mutable.value.copy(busy = false, preparingSpend = false) }
    fun discardDraft() {
        preparation++; cancel()
        selectedIdentity = null
        origin = null; reference = null; referenceObjectId = null; referenceFailed = false; referenceLoading = false
        val current = mutable.value
        mutable.value = ImageStudioState(choices = current.choices, selected = current.selected)
    }
    fun saveResult(onSaved: () -> Unit) {
        val current = mutable.value; val image = current.result ?: return
        if (current.busy || current.saving) return
        invalidateApproval()
        mutable.value = mutable.value.copy(saving = true, error = null)
        scope.launch {
            try { save(image, current.resultPrompt); mutable.value = mutable.value.copy(result = null); onSaved() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = mutable.value.copy(error = "Couldn't save. The preview is kept so you can retry.") }
            finally { mutable.value = mutable.value.copy(saving = false) }
        }
    }
}
