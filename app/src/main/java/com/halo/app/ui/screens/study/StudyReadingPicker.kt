package com.halo.app.ui.screens.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.halo.app.data.ObjectProvenance
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.zone6.Zone6ButtonSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun StudyReadingOption(model: StudyHomeViewModel, topic: String, child: Boolean, enabled: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(uiText("Find lesson sources")) }
    if (open) StudyReadingPicker(model, topic, child) { open = false }
}

@Composable
private fun StudyReadingPicker(model: StudyHomeViewModel, topic: String, child: Boolean, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf(topic.take(160)) }
    var searched by rememberSaveable { mutableStateOf(query.trim()) }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val chosen by model.selectedIds.collectAsStateWithLifecycle()
    val results by produceState<List<com.halo.app.study.StudyPublicReading>?>(null, searched, child) {
        value = null
        if (searched.isBlank()) value = emptyList()
        else try { value = Graph.studyPublicReading.find(searched, child) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Couldn’t search saved lesson sources."; value = emptyList() }
    }
    Zone6ButtonSheet(uiText("Find lesson sources"), { if (!adding) close() }) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 565.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                HaloTextField(query, { query = it }, VoiceFieldKind.SEARCH, maxChars = 160,
                    label = { Text(uiText("Topic or keywords")) }, enabled = !adding)
                TextButton(onClick = { error = null; searched = query.trim().take(160) },
                    enabled = !adding && query.isNotBlank()) { Text(uiText("Search downloaded and saved material")) }
                error?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
                if (results == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (results.orEmpty().isEmpty() && searched.isNotBlank())
                    Text(uiText("No matching downloaded wiki pages or saved articles. Try fewer keywords."))
            }
            items(results.orEmpty()) { reading ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(reading.title, style = MaterialTheme.typography.titleMedium)
                    Text(reading.publisher, style = MaterialTheme.typography.labelMedium)
                    Text(reading.excerpt.take(500), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        adding = true
                        error = null
                        scope.launch {
                            try {
                                val family = Graph.kidsPreferences
                                val revision = if (child) family.presentationRevision() else family.adultActionRevision()
                                fun verify() {
                                    Graph.haloPause.requireActive()
                                    if (child) {
                                        check(family.enabled.value)
                                        family.requirePresentation(revision)
                                    } else family.requireAdultAction(revision)
                                    check(model.selectedIds.value.size < com.halo.app.study.StudySourceLimits.MAX_SOURCES)
                                }
                                verify()
                                val note = reading.article?.let { article ->
                                    if (child) check(Graph.collectorRepository.state(article.sourceId)?.source?.childApproved == true)
                                    Graph.articleWorkspace.keep(article, ::verify)
                                } ?: run {
                                    val hit = Graph.studyPublicReading.requireWiki(reading)
                                    Graph.appDatabase.withTransaction {
                                        verify()
                                        val saved = Graph.notebookUseCases.createNote(
                                            "${hit.pack.publisher}\n${hit.entry.url}\nDownloaded ${hit.retrievedAt}\n\n${hit.entry.text}",
                                            hit.entry.title.take(120))
                                        Graph.appDatabase.workspaceContextDao().provenance(ObjectProvenance(saved.id,
                                            hit.pack.id, hit.revision, JSONObject().put("operation", "study-wikipedia")
                                                .put("url", hit.entry.url).toString()))
                                        verify()
                                        saved
                                    }
                                }
                                verify()
                                model.select(note.id)
                                close()
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { error = "This source could not be added. Search for it again." }
                            finally { adding = false }
                        }
                    }, modifier = Modifier.heightIn(min = if (child) 56.dp else 48.dp),
                        enabled = !adding && chosen.size < com.halo.app.study.StudySourceLimits.MAX_SOURCES) {
                        Text(uiText("Add saved copy to lesson"))
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
