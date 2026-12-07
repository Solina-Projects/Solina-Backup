/*
 * Solina Backup: unit tests for the vCard export/import format.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.ui

import com.machiav3lli.backup.ui.pages.parseVCards
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The contacts engine writes vCard 3.0 and the restore path parses it back;
 * both sides share the format, so the parser is tested on its own.
 */
class VCardsTest {

    @Test
    fun `parses name, phones and emails of every card`() {
        val text = buildString {
            append("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Ada Lovelace\r\n")
            append("TEL;TYPE=VOICE:+441234\r\nEMAIL:ada@example.com\r\nEND:VCARD\r\n")
            append("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Grace Hopper\r\n")
            append("TEL;TYPE=VOICE:+15550001\r\nEND:VCARD\r\n")
        }

        val cards = parseVCards(text)

        assertEquals(2, cards.size)
        assertEquals("Ada Lovelace", cards[0].name)
        assertEquals(listOf("+441234"), cards[0].phones)
        assertEquals(listOf("ada@example.com"), cards[0].emails)
        assertEquals("Grace Hopper", cards[1].name)
        assertTrue(cards[1].emails.isEmpty())
    }

    @Test
    fun `falls back to the structured N line when FN is missing`() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Hopper;Grace;;;\r\nEND:VCARD\r\n"

        assertEquals("Hopper", parseVCards(text).single().name)
    }

    @Test
    fun `unescapes separators written by the export`() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Smith\\, John\r\n" +
            "TEL:+1\\;2\r\nEND:VCARD\r\n"

        val card = parseVCards(text).single()

        assertEquals("Smith, John", card.name)
        assertEquals(listOf("+1;2"), card.phones)
    }

    @Test
    fun `drops cards that carry no data`() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Kept\r\nEND:VCARD\r\n"

        assertEquals(listOf("Kept"), parseVCards(text).map { it.name })
    }

    @Test
    fun `a file without cards parses to an empty list`() {
        assertTrue(parseVCards("VERSION:3.0\r\n").isEmpty())
    }
}
