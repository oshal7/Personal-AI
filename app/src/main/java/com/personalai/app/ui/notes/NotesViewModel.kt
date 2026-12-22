package com.personalai.app.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.data.repository.NoteRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NotesViewModel(private val noteRepository: NoteRepository) : ViewModel() {

    /** Null until loaded, so the empty state doesn't flash on opening. */
    val notes: StateFlow<List<NoteEntity>?> = noteRepository.observeNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Adds a note, or updates [existing]. */
    fun save(existing: NoteEntity?, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            if (existing == null) noteRepository.addNote(body.trim()) else noteRepository.updateNote(existing.id, body.trim())
        }
    }

    fun delete(note: NoteEntity) {
        viewModelScope.launch { noteRepository.delete(note.id) }
    }
}
