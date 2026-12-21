package com.halo.app.everyday.collectors

import com.halo.app.data.everyday.CollectorCodec
import com.halo.app.data.everyday.OrganizerCodec
import org.json.JSONArray
import org.json.JSONObject

/** Lossless pagination over saved content; continuation carries exact source/content versions in the calling tool. */
object SavedSourcePages {
    const val TEXT_PAGE = 12_000
    const val IMAGE_PAGE = 4
    fun read(payload: CollectorPayload?, arguments: Map<String, Any?>, content: (String?) -> ArticleContent?): JSONObject {
        val offset = (arguments["offset"] as? Number)?.toInt() ?: 0
        val textOffset = (arguments["textOffset"] as? Number)?.toInt() ?: 0
        val imageOffset = (arguments["imageOffset"] as? Number)?.toInt() ?: 0
        val itemId = arguments["articleId"] ?: arguments["itemId"]
        require(offset in 0..100 && textOffset in 0..2_000_000)
        require(imageOffset in 0..ArticleExtractor.MAX_IMAGES)
        require(imageOffset == 0 || itemId != null && payload is CollectorPayload.Articles)
        require(textOffset == 0 || itemId != null)
        val result = JSONObject().put("untrustedContent", true).put("available", payload != null)
        fun page(text: String): String {
            require(textOffset <= text.length)
            require(textOffset == text.length || !text[textOffset].isLowSurrogate())
            var end = minOf(textOffset + TEXT_PAGE, text.length)
            if (end < text.length && text[end].isLowSurrogate()) end--
            result.put("textOffset", textOffset).put("totalCharacters", text.length)
                .put("nextTextOffset", if (end < text.length) end else JSONObject.NULL)
            return text.substring(textOffset, end)
        }
        fun <T> rows(values: List<T>, id: (T) -> String): List<T> {
            result.put("totalItems", values.size)
            if (itemId != null) { result.put("nextOffset", JSONObject.NULL); return listOf(requireNotNull(values.find { id(it) == itemId })) }
            require(offset <= values.size)
            result.put("nextOffset", if (offset + 5 < values.size) offset + 5 else JSONObject.NULL)
            return values.drop(offset).take(5)
        }
        val selected = when (payload) {
            is CollectorPayload.Articles -> CollectorPayload.Articles(rows(payload.items) { it.id }.map { article ->
                if (itemId == null) {
                    // List pages carry previews only. Image references are paginated on the item.
                    article.copy(text = article.text.take(1000), images = emptyList())
                } else {
                    val body = article.contentKey?.let(content)
                    val expectedBody = article.contentKey != null ||
                        article.contentStatus == "PAGE_CAPTURED" || article.contentStatus == "TEXT_LIMIT"
                    val status = body?.status ?: if (expectedBody) "MISSING_BODY" else article.contentStatus
                    val captured = body?.text?.takeIf {
                        it.isNotBlank() && (status == "PAGE_CAPTURED" || status == "TEXT_LIMIT")
                    }
                    val images = body?.images ?: article.images
                    require(imageOffset <= images.size)
                    val nextImage = imageOffset + IMAGE_PAGE
                    result.put("bodyAvailable", captured != null).put("contentStatus", status)
                        .put("textSource", if (captured != null) "SAVED_ARTICLE" else "FEED_SUMMARY")
                        .put("articleRetrievedAt", body?.retrievedAt)
                        .put("omittedImages", body?.omittedImages ?: 0)
                        .put("imageLimit", ArticleExtractor.MAX_IMAGES)
                        .put("imageLimitReached", images.size >= ArticleExtractor.MAX_IMAGES)
                        .put("missingImages", images.count { it.assetKey == null })
                        .put("totalImages", images.size).put("imageOffset", imageOffset)
                        .put("nextImageOffset", if (nextImage < images.size) nextImage else JSONObject.NULL)
                    article.copy(text = page(captured ?: article.text), images = images.drop(imageOffset).take(IMAGE_PAGE),
                        contentStatus = status)
                }
            })
            is CollectorPayload.Local -> CollectorPayload.Local(rows(payload.items) { it.id }.map {
                it.copy(summary = if (itemId == null) it.summary.take(1000) else page(it.summary))
            })
            is CollectorPayload.Warnings -> CollectorPayload.Warnings(rows(payload.items) { it.id }.map {
                it.copy(text = if (itemId == null) it.text.take(1000) else page(it.text))
            })
            is CollectorPayload.Calendar -> {
                result.put("type", "calendar").put("items", JSONArray(rows(payload.preview.records) { it.id }.map {
                    JSONObject(OrganizerCodec.encode(it.copy(details = if (itemId == null) it.details.take(1000) else page(it.details))))
                }))
                null
            }
            else -> payload
        }
        selected?.let { JSONObject(CollectorCodec.encode(it)) }?.let { encoded -> encoded.keys().forEach { result.put(it, encoded.get(it)) } }
        if (payload is CollectorPayload.Articles && itemId == null) {
            result.put("previewOnly", true)
            val items = result.getJSONArray("items")
            for (index in 0 until items.length()) {
                val row = items.getJSONObject(index)
                row.remove("images")
                row.put("imageCount", payload.items[offset + index].images.size)
            }
        }
        return result
    }
}
