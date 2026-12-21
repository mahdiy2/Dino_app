package com.dino.message.chatfeature.presentation.component

import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationDraftTest {
    @Test fun identicalRetypeAndDuplicateCompletionCannotClearAnotherEdit() {
        val draft = ConversationDraft { true }
        draft.edit("same")
        lateinit var done: (Boolean) -> Unit
        draft.submit("same") { _, callback -> done = callback }
        draft.edit("")
        draft.edit("same")
        done(true)
        assertEquals("same", draft.text)
        draft.submit("same") { _, callback -> done(true); callback(false) }
        assertEquals("same", draft.text)
        draft.submit("same") { _, callback -> callback(true) }
        assertEquals("", draft.text)
    }

    @Test fun alternateSendReadsCurrentEditEvenBeforeTheNextRender() {
        var active = true
        val draft = ConversationDraft { active }
        draft.edit("rendered")
        val click = {
            draft.submitCurrent { text, accepted ->
                assertEquals("latest", text)
                draft.edit("after click")
                accepted()
            }
        }
        draft.edit("latest")
        click()
        assertEquals("after click", draft.text)
        draft.edit("")
        draft.submitCurrent { caption, _ -> assertEquals("", caption) }
        active = false
        draft.submitCurrent { _, _ -> error("stale login") }
        active = true
        draft.dispose()
        draft.submitCurrent { _, _ -> error("disposed screen") }
    }

    @Test fun alternateCompletionRequiresOriginalScreenLoginAndRevision() {
        var current = true
        val original = ConversationDraft { current }
        original.edit("same")
        val edited = original.accepted()
        original.edit("")
        original.edit("same")
        edited()
        val retired = original.accepted()
        current = false
        retired()
        assertEquals("same", original.text)
        current = true
        val disposed = original.accepted()
        original.dispose()
        val other = ConversationDraft { true }
        other.edit("same")
        disposed()
        assertEquals("same", original.text)
        assertEquals("same", other.text)
    }
}
