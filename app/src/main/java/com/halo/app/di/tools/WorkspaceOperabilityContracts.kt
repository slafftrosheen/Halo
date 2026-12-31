package com.halo.app.di.tools

import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolDefinition

/** Explicit integration metadata only. Dispatch, authorization and availability never derive from these names. */
object WorkspaceOperabilityContracts {
    private data class Operation(val owner: String, val operation: ToolOperation, val encoding: ToolResultEncoding = ToolResultEncoding.JSON)
    private val operations = buildMap<String, Operation> {
        fun group(owner: String, operation: ToolOperation, vararg names: String, encoding: ToolResultEncoding = ToolResultEncoding.JSON) {
            names.forEach { put(it, Operation(owner, operation, encoding)) }
        }
        group("NotebookCanvasRepository", ToolOperation.QUERY, "halo_canvas_get", "halo_canvas_review_comment")
        group("CurrentCanvasContextOwner", ToolOperation.QUERY, "halo_canvas_current")
        group("CrossDeviceInkController", ToolOperation.QUERY, "halo_ink_status", "halo_ink_document", "halo_ink_selection")
        group("CrossDeviceInkController", ToolOperation.CREATE, "halo_ink_start")
        group("CrossDeviceInkController", ToolOperation.EDIT, "halo_ink_stop")
        group("NotebookCanvasRepository", ToolOperation.CREATE, "halo_canvas_create", "halo_canvas_add_text")
        group("NotebookCanvasRepository", ToolOperation.CREATE, "halo_canvas_add_group", "halo_canvas_tag",
            "halo_canvas_duplicate", "halo_canvas_add_comment", "halo_canvas_vector")
        group("NotebookCanvasRepository", ToolOperation.EDIT, "halo_canvas_show_page", "halo_canvas_edit_text", "halo_canvas_move", "halo_canvas_connect")
        group("NotebookCanvasRepository", ToolOperation.EDIT, "halo_canvas_clear_sketch")
        group("NotebookCanvasRepository", ToolOperation.EDIT, "halo_canvas_rename", "halo_canvas_arrange", "halo_canvas_delete",
            "halo_canvas_ungroup", "halo_canvas_disconnect", "halo_canvas_group_lock", "halo_canvas_update_comment")
        group("WorkspaceContinuity", ToolOperation.QUERY, "halo_workspace_describe", "halo_workspace_canvases", "halo_workspace_handoff_status")
        group("WorkspaceContinuity", ToolOperation.PRESENT, "halo_workspace_open_with")
        group("WorkspaceContinuity", ToolOperation.EDIT, "halo_workspace_insert")
        group("WorkspaceContextStore", ToolOperation.SELECT, "halo_workspace_select")
        group("StudioService", ToolOperation.QUERY, "halo_studio_list", "halo_studio_get", "halo_studio_current", "halo_studio_status")
        group("StudioService", ToolOperation.CREATE, "halo_studio_create")
        group("StudioService", ToolOperation.EDIT, "halo_studio_edit", "halo_studio_save", "halo_studio_insert")
        group("StudioService", ToolOperation.EXPORT, "halo_studio_export")
        group("StudioService", ToolOperation.PRESENT, "halo_studio_open", "halo_studio_ai_draft")
        group("WorkspaceFileTools", ToolOperation.QUERY, "halo_file_tool_capabilities", "halo_text_get", "halo_sheets_analyze", "halo_file_batch_status", "halo_video_info", "halo_pdf_page_info", "halo_pdf_annotation_get")
        group("WorkspaceFileTools", ToolOperation.CREATE, "halo_text_create", "halo_text_import", "halo_video_trim", "halo_image_transform", "halo_image_batch", "halo_image_collage", "halo_pdf_annotation_create")
        group("WorkspaceFileTools", ToolOperation.EDIT, "halo_text_edit", "halo_sheets_delete", "halo_pdf_annotation_edit", "halo_file_attach_canvas")
        group("WorkspaceFileTools", ToolOperation.EXPORT, "halo_text_export", "halo_pdf_page_copy", "halo_pdf_extract_page_image", "halo_pdf_annotation_export_page_image")
        group("WorkspaceTextDocuments", ToolOperation.QUERY, "halo_sheets_note_preview")
        group("WorkspaceTextDocuments", ToolOperation.CREATE, "halo_sheets_note_save")
        group("WorkspaceSheetReports", ToolOperation.QUERY, "halo_sheets_chart", "halo_sheets_report_status")
        group("WorkspaceSheetReports", ToolOperation.CREATE, "halo_sheets_save_report")
        group("WorkspaceFileTools", ToolOperation.PRESENT, "halo_file_tools_open")
        group("NotebookRepository", ToolOperation.CREATE, "halo_create_note", "halo_create_empty_note", "halo_save_screen_to_notebook", encoding = ToolResultEncoding.TEXT)
        group("NotebookCanvasRepository", ToolOperation.CREATE, "halo_note_to_canvas")
        group("NotebookDocumentRepository", ToolOperation.QUERY, "halo_note_get", "halo_note_read_block", "halo_note_review_block")
        group("NotebookDocumentRepository", ToolOperation.EDIT, "halo_note_rename", "halo_note_insert_block", "halo_note_edit_block", "halo_note_move_block", "halo_note_indent_block",
            "halo_note_split_block", "halo_note_merge_block", "halo_note_duplicate_block", "halo_note_delete_block", "halo_note_insert_reference",
            "halo_note_set_reference", "halo_note_replace_content", "halo_note_set_format", "halo_note_set_page_settings", "halo_note_comment",
            "halo_note_resolve_changes")
        group("NotebookUseCases", ToolOperation.EDIT, "halo_note_archive", "halo_note_trash", "halo_note_restore", "halo_note_remove_from_inbox")
        group("NotebookPurgeOwner", ToolOperation.QUERY, "halo_note_purge_status")
        group("NotebookPurgeOwner", ToolOperation.EDIT, "halo_note_purge", "halo_note_purge_retry")
        group("NotebookAssetRepository", ToolOperation.QUERY, "halo_note_attachments")
        group("NotebookAssetRepository", ToolOperation.EDIT, "halo_note_reuse_image", "halo_note_unlink_attachment")
        group("WorkspaceRepository", ToolOperation.QUERY, "halo_search_notebook", "halo_get_workspace_object", encoding = ToolResultEncoding.TEXT)
        group("RoomMemoryRepository", ToolOperation.QUERY, "halo_memory_page_connections")
        group("RoomMemoryRepository", ToolOperation.CREATE, "halo_remember", encoding = ToolResultEncoding.TEXT)
        group("BoundedMemoryContextSource", ToolOperation.QUERY, "halo_search_memory", "halo_read_memory", encoding = ToolResultEncoding.TEXT)
        group("RoomMemoryRepository", ToolOperation.EDIT, "halo_memory_page_link", "halo_memory_page_tag")
        group("StudyUseCases", ToolOperation.CREATE, "halo_study_with_halo", encoding = ToolResultEncoding.TEXT)
        group("StudyUseCases", ToolOperation.QUERY, "halo_get_study_session", encoding = ToolResultEncoding.TEXT)
        group("StudyUseCases", ToolOperation.QUERY, "halo_study_sessions", "halo_study_state", "halo_study_card_get")
        group("StudyUseCases", ToolOperation.SELECT, "halo_study_select_exercise")
        group("StudyUseCases", ToolOperation.CREATE, "halo_study_submit_attempt", "halo_study_card_create")
        group("StudyUseCases", ToolOperation.EDIT, "halo_study_set_preferences", "halo_study_complete", "halo_study_card_edit", "halo_study_card_accept", "halo_study_card_review")
        group("StudyUseCases", ToolOperation.EDIT, "halo_study_delete", "halo_study_card_delete")
        group("WorkspaceContextStore", ToolOperation.SELECT, "halo_add_to_working_set", "halo_remove_from_working_set", encoding = ToolResultEncoding.TEXT)
    }
    private fun videoReceipt(save: Boolean): Map<String, Any> {
        fun exact(fields: Map<String, Any>) = mapOf("type" to "object", "additionalProperties" to false,
            "properties" to fields, "required" to fields.keys.toList())
        val text = mapOf("type" to "string")
        val int = mapOf("type" to "integer", "minimum" to 0)
        val flag = mapOf("type" to "boolean")
        val id = mapOf("objectId" to text, "version" to text)
        val details = id + mapOf("durationMs" to int, "width" to int, "height" to int, "audio" to flag)
        val captions = id + mapOf("sourceId" to text, "sourceVersion" to text, "startMs" to int, "endMs" to int,
            "captionFormat" to mapOf("type" to "string", "enum" to listOf("SRT", "WEBVTT")),
            "sourceLines" to int, "outside" to int, "crossing" to int, "includeBoundary" to flag, "lines" to int,
            "saved" to mapOf("type" to "boolean", "enum" to listOf(save)),
            "videoEncoded" to mapOf("type" to "boolean", "enum" to listOf(false)),
            "firstOutputTimingsMs" to mapOf("type" to "array", "maxItems" to 12, "items" to
                mapOf("type" to "array", "minItems" to 2, "maxItems" to 2, "items" to int)))
        fun output(vararg types: String) = if (save) mapOf("name" to text,
            "mimeType" to mapOf("type" to "string", "enum" to types.toList())) else emptyMap()
        val media = "video/mp4"
        val sub = "application/x-subrip"
        val vtt = "text/vtt"
        return mapOf("type" to "object", "additionalProperties" to false, "required" to (id + output(media)).keys.toList(),
            "properties" to details + captions + output(media, sub, vtt),
            "oneOf" to listOf(exact(details + output(media)), exact(captions + output(sub, vtt))))
    }

    fun forDefinition(definition: ToolDefinition): ToolOperability? {
        if (definition.name == "halo_battery_status") return ToolOperability(
            capabilityId = CapabilityId("host.battery.read"), owner = "DeviceInsightTools",
            operation = ToolOperation.QUERY, resultEncoding = ToolResultEncoding.TEXT,
            resultSchema = mapOf("type" to "string", "maxLength" to 1024),
            sourceVersionArguments = setOf("glassesSample"),
            limitations = setOf("Glasses require a fresh reading from the same connected transport. No BLE discovery."))
        val operation = operations[definition.name] ?: return null
        val fields = definition.parameters["properties"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val resultFields = when (operation.owner) {
            "CrossDeviceInkController" -> mapOf("enabled" to "boolean", "devices" to "array", "sessions" to "array",
                "boardId" to "string", "documentId" to "string", "sessionId" to "string", "revision" to "string",
                "started" to "boolean", "stopped" to "boolean", "connected" to "boolean", "sourceRevision" to "string",
                "strokeIds" to "array", "bounds" to "object")
            "NotebookAssetRepository" -> mapOf("noteId" to "string", "version" to "string", "attachmentId" to "string", "attachmentCount" to "integer", "lifecycle" to "string", "hasRecoveryDraft" to "boolean", "attachments" to "array", "nextOffset" to "integer", "saved" to "boolean", "changed" to "boolean", "fileCleanupPerformed" to "boolean")
            "NotebookPurgeOwner" -> mapOf("noteId" to "string", "receiptVersion" to "string", "sourceVersion" to "string", "status" to "string", "originalDeletionRecorded" to "boolean", "deleted" to "boolean", "sourcePresent" to "boolean", "cleanupComplete" to "boolean", "pendingAssets" to "integer", "exclusiveAssetsCleared" to "integer", "sharedAssetsRetained" to "integer", "externalAssetsRetained" to "integer", "reason" to "string")
            "NotebookDocumentRepository", "NotebookUseCases" -> mapOf("noteId" to "string", "version" to "string", "revision" to "integer", "title" to "string", "lifecycle" to "string", "hasRecoveryDraft" to "boolean", "blocks" to "array", "block" to "object", "blockIds" to "array", "saved" to "boolean", "changed" to "boolean", "pageSettings" to "object", "review" to "object", "comparison" to "object", "structure" to "object", "commentId" to "string")
            "NotebookCanvasRepository" -> mapOf("canvasId" to "string", "version" to "string", "nodeId" to "string", "nodeIds" to "array", "edgeId" to "string", "title" to "string", "changed" to "boolean", "nodes" to "array", "edges" to "array", "nodesTruncated" to "boolean", "edgesTruncated" to "boolean", "comment" to "object", "saved" to "boolean", "operation" to "string", "layers" to "array",
                "fromNodeId" to "string", "toNodeId" to "string", "label" to "string", "cardCount" to "integer",
                "nodeCount" to "integer", "edgeCount" to "integer", "nextNodeOffset" to "integer", "nextEdgeOffset" to "integer",
                "framesOnly" to "boolean", "nodeIdsTruncated" to "boolean", "movedCount" to "integer",
                "groups" to "integer", "connections" to "integer", "references" to "integer", "x" to "number", "y" to "number")
            "RoomMemoryRepository" -> mapOf("id" to "string", "version" to "integer", "pages" to "array", "tags" to "array",
                "links" to "array", "truncated" to "boolean", "targetId" to "string", "targetVersion" to "integer", "linked" to "boolean",
                "tag" to "string", "tagged" to "boolean")
            "CurrentCanvasContextOwner" -> mapOf("canvasId" to "string", "version" to "string", "selectedNodeIds" to "array", "selectionToken" to "string")
            "StudioService" -> mapOf("projectId" to "string", "revision" to "integer", "objectId" to "string", "version" to "string", "outputId" to "string", "fileVersion" to "string", "requestId" to "string", "nodeId" to "string",
                "selectedLayerId" to "string", "vectorPath" to "object", "layers" to "array", "brushes" to "array")
            "WorkspaceFileTools" -> mapOf("noteId" to "string", "revision" to "integer", "objectId" to "string", "version" to "string", "nodeId" to "string", "requestId" to "string")
            "StudyUseCases" -> mapOf("sessionId" to "string", "version" to "string", "localDataVersion" to "string", "itemId" to "string", "itemVersion" to "string", "attemptId" to "string", "sessions" to "array", "cards" to "array", "saved" to "boolean", "deleted" to "boolean", "graded" to "boolean",
                "compact" to "boolean", "includeFinished" to "boolean", "offset" to "integer", "nextOffset" to "integer",
                "total" to "integer", "truncated" to "boolean")
            else -> mapOf("objectId" to "string", "version" to "string", "nodeId" to "string", "requestId" to "string", "resultId" to "string", "resultVersion" to "string")
        }
        val resultIds = when (definition.name) {
            "halo_sheets_note_save" -> setOf("noteId", "blockId", "sourceId")
            "halo_sheets_note_preview", "halo_sheets_chart" -> setOf("noteId")
            "halo_sheets_save_report", "halo_sheets_report_status" -> setOf("reportId")
            "halo_ink_document" -> setOf("boardId", "documentId")
            "halo_ink_start", "halo_ink_stop", "halo_ink_selection" -> setOf("sessionId")
            "halo_note_to_canvas" -> setOf("noteId", "canvasId", "nodeId", "sourceNodeId")
            "halo_note_attachments" -> setOf("noteId")
            "halo_note_reuse_image", "halo_note_unlink_attachment" -> setOf("noteId", "attachmentId")
            "halo_note_purge", "halo_note_purge_status", "halo_note_purge_retry" -> setOf("noteId")
            "halo_note_get", "halo_note_read_block", "halo_note_rename", "halo_note_insert_block", "halo_note_edit_block", "halo_note_move_block", "halo_note_indent_block",
            "halo_note_split_block", "halo_note_merge_block", "halo_note_duplicate_block", "halo_note_delete_block", "halo_note_insert_reference", "halo_note_set_reference", "halo_note_replace_content",
            "halo_note_archive", "halo_note_trash", "halo_note_restore", "halo_note_remove_from_inbox", "halo_note_review_block",
            "halo_note_set_format", "halo_note_set_page_settings", "halo_note_comment", "halo_note_resolve_changes" -> setOf("noteId")
            "halo_study_sessions" -> emptySet()
            "halo_study_state", "halo_study_select_exercise", "halo_study_set_preferences", "halo_study_complete", "halo_study_delete" -> setOf("sessionId")
            "halo_study_submit_attempt" -> setOf("sessionId", "attemptId")
            "halo_study_card_get", "halo_study_card_create", "halo_study_card_edit", "halo_study_card_accept", "halo_study_card_review", "halo_study_card_delete" -> setOf("sessionId", "itemId")
            "halo_canvas_create", "halo_canvas_get", "halo_canvas_current" -> setOf("canvasId")
            "halo_canvas_show_page" -> setOf("canvasId", "nodeId", "objectId")
            "halo_canvas_rename" -> setOf("canvasId")
            "halo_canvas_add_group", "halo_canvas_tag", "halo_canvas_duplicate", "halo_canvas_add_comment", "halo_canvas_review_comment",
            "halo_canvas_vector", "halo_canvas_update_comment" -> setOf("canvasId", "nodeId")
            "halo_canvas_arrange", "halo_canvas_delete", "halo_canvas_ungroup", "halo_canvas_group_lock" -> setOf("canvasId", "nodeIds")
            "halo_canvas_add_text", "halo_canvas_edit_text", "halo_canvas_move", "halo_canvas_clear_sketch" -> setOf("canvasId", "nodeId")
            "halo_canvas_connect", "halo_canvas_disconnect" -> setOf("canvasId", "edgeId")
            "halo_studio_create", "halo_studio_get", "halo_studio_edit", "halo_studio_save" -> setOf("projectId")
            "halo_studio_export" -> setOf("outputId")
            "halo_studio_open", "halo_studio_ai_draft", "halo_studio_status", "halo_file_tools_open", "halo_workspace_open_with", "halo_workspace_handoff_status" -> setOf("requestId")
            "halo_workspace_insert", "halo_studio_insert", "halo_file_attach_canvas" -> setOf("nodeId")
            "halo_text_create", "halo_text_import", "halo_text_get", "halo_text_edit", "halo_sheets_analyze", "halo_sheets_delete", "halo_image_batch", "halo_file_batch_status", "halo_pdf_annotation_create", "halo_pdf_annotation_get", "halo_pdf_annotation_edit" -> setOf("noteId")
            "halo_text_export", "halo_video_trim", "halo_video_info", "halo_image_transform", "halo_image_collage", "halo_pdf_page_copy", "halo_pdf_extract_page_image", "halo_pdf_annotation_export_page_image", "halo_workspace_describe", "halo_workspace_select" -> setOf("objectId")
            "halo_memory_page_connections", "halo_memory_page_link", "halo_memory_page_tag" -> setOf("id")
            else -> emptySet()
        }
        return ToolOperability(capabilityId = CapabilityId(if (operation.operation in setOf(ToolOperation.QUERY, ToolOperation.PRESENT)) "workspace.read" else "workspace.write"), owner = operation.owner,
            operation = operation.operation, resultEncoding = operation.encoding,
            resultSchema = StudioArtworkReceipts.schema(definition.name) ?: if (definition.name == "halo_sheets_chart") SheetReportContract.chart
                else if (definition.name == "halo_note_to_canvas") {
                    val fields = (resultIds + setOf("version", "canvasVersion", "revision")).associateWith {
                        if (it == "revision") mapOf("type" to "integer") else mapOf("type" to "string")
                    }
                    mapOf("type" to "object", "properties" to fields, "required" to fields.keys.toList(), "additionalProperties" to false)
                }
                else if (definition.name == "halo_canvas_vector") {
                    val id = mapOf("type" to "string", "pattern" to com.halo.app.data.workspace.WorkspaceActionIds.PATTERN)
                    mapOf("type" to "object", "additionalProperties" to false,
                        "required" to listOf("canvasId", "nodeId", "version", "operation"), "properties" to mapOf(
                            "canvasId" to id, "nodeId" to id, "version" to mapOf("type" to "string", "pattern" to "^canvas:[1-9][0-9]{0,9}$"),
                            "operation" to mapOf("type" to "string", "enum" to com.halo.app.data.notebook.CanvasVectorKind.entries.map { it.name })))
                }
                else if (definition.name == "halo_canvas_arrange") {
                    val ids = mapOf("type" to "array", "maxItems" to 100, "uniqueItems" to true,
                        "items" to mapOf("type" to "string", "pattern" to com.halo.app.data.workspace.WorkspaceActionIds.PATTERN))
                    mapOf("type" to "object", "additionalProperties" to false,
                        "required" to listOf("canvasId", "version", "nodeIds"), "properties" to mapOf(
                            "canvasId" to mapOf("type" to "string", "pattern" to com.halo.app.data.workspace.WorkspaceActionIds.PATTERN),
                            "version" to mapOf("type" to "string", "pattern" to "^canvas:[1-9][0-9]{0,9}$"),
                            "nodeIds" to ids, "movedNodeIds" to ids, "changed" to mapOf("type" to "boolean"),
                            "nodeCount" to mapOf("type" to "integer"), "movedCount" to mapOf("type" to "integer"),
                            "nodeIdsTruncated" to mapOf("type" to "boolean"), "layers" to mapOf("type" to "array"),
                            "operation" to mapOf("type" to "string", "maxLength" to 20)))
                }
                else if (operation.owner == "WorkspaceTextDocuments") SheetNoteOperations.receipt(definition.name == "halo_sheets_note_save")
                else if (definition.name == "halo_sheets_analyze") SheetReportContract.analysis
                else if (definition.name == "halo_sheets_report_status") SheetReportContract.status
                else if (definition.name == "halo_sheets_save_report") SheetReportContract.receipt
                else if (definition.name == "halo_pdf_page_copy") {
                    val fields = mutableMapOf<String, Any>("pages" to mapOf("type" to "array", "minItems" to 1, "maxItems" to 6,
                        "items" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 1_000_000)),
                        "imageOnly" to mapOf("type" to "boolean", "enum" to listOf(true)),
                        "archive" to mapOf("type" to "boolean"), "masked" to mapOf("type" to "boolean", "enum" to listOf(false)),
                        "mimeType" to mapOf("type" to "string", "enum" to listOf("application/pdf")))
                    for (field in listOf("objectId", "version", "name"))
                        fields[field] = mapOf("type" to "string", "minLength" to 1, "maxLength" to 256)
                    mapOf("type" to "object", "additionalProperties" to false, "required" to fields.keys.toList(), "properties" to fields)
                }
                else if (definition.name == "halo_canvas_show_page") {
                    val receipt = listOf("canvasId", "version", "nodeId", "objectId", "sourceVersion")
                        .associateWith { mapOf("type" to "string", "minLength" to 1, "maxLength" to 200) } + mapOf(
                        "displayPage" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 9999),
                        "pageCount" to mapOf("type" to "integer", "minimum" to 1),
                        "changed" to mapOf("type" to "boolean"))
                    mapOf("type" to "object", "additionalProperties" to false, "required" to receipt.keys.toList(), "properties" to receipt)
                }
                else if (definition.name == "halo_video_trim" || definition.name == "halo_video_info")
                    videoReceipt(definition.name == "halo_video_trim")
                else if (definition.name == "halo_text_export") mapOf("type" to "object", "additionalProperties" to false,
                    "required" to listOf("objectId", "version", "name", "mimeType"), "properties" to
                        listOf("objectId", "version", "name", "mimeType").associateWith { mapOf("type" to "string", "maxLength" to 256) })
                else if (operation.owner == "NotebookAssetRepository") WorkspaceNoteAttachmentActions.resultSchema(definition.name)
                else if (operation.owner == "CrossDeviceInkController") RemoteInkActions.resultSchema(definition.name)
                else if (operation.owner == "CurrentCanvasContextOwner") mapOf("type" to "object", "properties" to mapOf(
                    "canvasId" to mapOf("type" to "string", "pattern" to com.halo.app.data.workspace.WorkspaceActionIds.PATTERN),
                    "version" to mapOf("type" to "string", "pattern" to "^canvas:[1-9][0-9]{0,9}$"),
                    "selectedCount" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 100),
                    "nextOffset" to mapOf("type" to listOf("integer", "null"), "minimum" to 0, "maximum" to 100),
                    "selectedNodeIds" to mapOf("type" to "array", "maxItems" to 100, "uniqueItems" to true,
                        "items" to mapOf("type" to "string", "pattern" to com.halo.app.data.workspace.WorkspaceActionIds.PATTERN)),
                    "selectionToken" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 100)),
                    "required" to listOf("canvasId", "version", "selectedNodeIds", "selectionToken"), "additionalProperties" to false)
                // Kept as TEXT for legacy callers. Compact is explicitly requested, then the string contains JSON.
                else if (definition.name == "halo_search_notebook") mapOf("type" to "string", "maxLength" to 4000,
                    "description" to "With compact=true, JSON up to 3600 characters. items contains up to 8 id, version, kind, origin, title and preview strings. offset is the first row. Pass nextOffset as offset with the same filters for more results. total counts verified matches within the search window. truncated indicates more candidates or results. With related=true, local approved text only. Returns state and up to three passages with kind, title, version and excerpt. No paging or object reads for passages.")
                else if (definition.name == "halo_get_workspace_object") mapOf("type" to "string", "maxLength" to 4000,
                    "description" to "With compact=true, JSON up to 3600 characters. Includes id, version, kind and title. Text pages include offset. Optional text is omitted for metadata-only results. For another page pass nextOffset as offset and version as sourceVersion.")
                else if (definition.name == "halo_read_memory") mapOf("type" to "string", "maxLength" to 24000,
                    "description" to "Compact reads return JSON up to 3600 characters with id, version, kind, scope, content and truncated. Require version from current memory search.")
                else if (operation.encoding == ToolResultEncoding.TEXT) mapOf("type" to "string", "maxLength" to 24000)
                else mapOf("type" to "object", "properties" to resultFields.mapValues { mapOf("type" to listOf(it.value, "null")) },
                    "required" to (resultIds + (if (operation.owner == "NotebookCanvasRepository") setOf("version") else emptySet()) +
                        (if (definition.name == "halo_canvas_clear_sketch") setOf("changed") else emptySet()) +
                        (if (operation.owner == "StudyUseCases" && operation.encoding == ToolResultEncoding.JSON && definition.name != "halo_study_sessions") setOf("version") else emptySet()) +
                        (if (definition.name in setOf("halo_study_state", "halo_study_delete")) setOf("localDataVersion") else emptySet()) +
                        (if (operation.owner == "RoomMemoryRepository") setOf("id", "version") else emptySet()) +
                        (if (operation.owner in setOf("NotebookDocumentRepository", "NotebookUseCases")) setOf("version", "revision") else emptySet()) +
                        (if (operation.owner == "NotebookAssetRepository") setOf("version", "attachmentCount", "hasRecoveryDraft") else emptySet()) +
                        (if ("itemId" in resultIds) setOf("itemVersion") else emptySet())).toList(), "additionalProperties" to true),
            sourceVersionArguments = fields.keys.filterIsInstance<String>().filter { it in setOf("version", "compareVersion", "recoveryVersion", "captionVersion", "priorReceiptVersion", "receiptVersion", "targetVersion", "itemVersion", "localDataVersion", "revision", "sourceVersion", "fileVersion", "proof", "canvasVersion", "expectedRevision", "previewRevision", "selectionToken") }.toSet(),
            resultIdFields = resultIds,
            limitations = setOf("Voice-final and typed requests share the registered semantic action; metadata is not STT/device acceptance.",
                "Existing permission, Kids, Private/Power and confirmation owners remain mandatory; success truth comes from the result receipt.",
                "No automatic replay of uncertain writes; read the saved object and its revision before continuing.") +
                (if ("captionFormat" in fields) setOf("Subtitle mode projects one SRT or WebVTT track. It never writes MP4. Text crossing a cut requires explicit inclusion.") else emptySet()) +
                (if (operation.owner == "WorkspaceTextDocuments") setOf("Exact sheet selection, rows and formula mode are part of the proof. Only that table goes to a new note. An earlier identical copy is reported as created false.") else emptySet()) +
                (if ("copyRequest" in fields) setOf("Table copy binds an exact saved block and revision to one request. Formula-like text is escaped.") else emptySet()) +
                (if ("includeHidden" in fields) setOf("Ask separately before retaining hidden layers and before embedding full source planes in HALO. PSD and ORA contain raster planes.") else emptySet()) +
                (if (definition.name == "halo_canvas_current" || "selectionToken" in fields)
                    setOf("Active-view selectionToken is ephemeral; view/selection changes, navigation or process death invalidate it. Exact pinned-ID/version calls remain separate from UI selection authority.") else emptySet()))
    }
}
