package com.lielu.todo.ui.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteCategoriesTest {
    @Test
    fun firstSpacedDotDefinesTheCategory() {
        assertEquals("contact", noteCategoryKey("  Contact · Anne · IMT Mines Alès"))
        assertEquals("événement", noteCategoryKey("Événement · Retour"))
        for (invalid in listOf("Notes libres", "A·B", "Contact · ", " · Titre", "")) {
            assertEquals("", noteCategoryKey(invalid))
        }
    }

    @Test
    fun groupsCaseVariantsAndKeepsUncategorizedNotesReachable() {
        val categories = noteCategories(listOf("Produit · Tests", "Contact · Anne", "contact · Patrice", "Idée libre"))
        assertEquals(listOf("contact", "produit", ""), categories.map { it.key })
        assertEquals(listOf("Contact", "Produit", "Sans préfixe"), categories.map { it.label })
        assertEquals(emptyList<NoteCategory>(), noteCategories(listOf("Une note", "Une autre")))
    }
}
