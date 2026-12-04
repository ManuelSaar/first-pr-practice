package de.einsatzalarm.uhr

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiveraParseTest {
    private val now = 1_765_000_000L

    private val pull = JSONObject(
        """
        {
          "status": {"status_id": 11, "status_set_date": ${now - 7200}},
          "cluster": {
            "status": {
              "10": {"id": 10, "name": "Komme", "color_hex": "#2e7d32", "show_on_statusgeber": false},
              "11": {"id": 11, "name": "Verfügbar", "color_hex": "00e676"},
              "12": {"id": 12, "name": "Nicht verfügbar", "color_hex": "#ff3b30"},
              "13": {"id": 13, "name": "Alt", "hidden": true}
            },
            "statussorting_statusgeber": [11, 12, 13]
          },
          "events": {
            "items": {
              "5": {"id": 5, "title": "Übungsdienst", "start": ${now + 86400}, "end": ${now + 86400 + 9000},
                    "participation": 1, "answerable": true, "participationcount": {"1": 14, "2": 0, "3": 3}},
              "6": {"id": 6, "title": "Vergangen", "start": ${now - 86400}, "end": ${now - 80000}},
              "7": {"id": 7, "title": "Atemschutz", "start": ${now + 3600}, "participation": null, "answerable": true},
              "8": {"id": 8, "title": "Gelöscht", "start": ${now + 3600}, "deleted": true}
            },
            "sorting": [5, 6, 7, 8]
          },
          "news": {
            "items": {
              "3": {"id": 3, "title": "Alt", "date": ${now - 90000}, "new": false},
              "4": {"id": 4, "title": "Neu", "text": "Hallo", "date": ${now - 60}, "new": true}
            }
          }
        }
        """.trimIndent(),
    )

    @Test
    fun parsesPullAll() {
        val s = DiveraParse.snapshot(pull, null, null, now)
        assertEquals(listOf(11, 12), s.statuses.map { it.id })
        assertEquals("Verfügbar", s.currentStatus?.name)
        assertEquals(now - 7200, s.statusSince)

        val upcoming = s.upcoming(now)
        assertEquals(listOf(7, 5), upcoming.map { it.id })
        val drill = upcoming.first { it.id == 5 }
        assertEquals(1, drill.participation)
        assertEquals(14, drill.yes)
        assertEquals(3, drill.no)
        assertTrue(drill.countsVisible)
        assertEquals(1, s.openEvents(now))

        assertEquals(listOf(4, 3), s.news.map { it.id })
        assertEquals(1, s.unreadNews)
    }

    @Test
    fun emptyListsAndFallbacks() {
        val p = JSONObject("""{"cluster": {"status": []}, "status": {}}""")
        val events = JSONObject("""{"items": {"9": {"id": 9, "title": "Aus v2/events", "start": ${now + 60}}}}""")
        val news = JSONObject("""{"items": []}""")
        val s = DiveraParse.snapshot(p, events, news, now)
        assertTrue(s.statuses.isEmpty())
        assertEquals(listOf(9), s.upcoming(now).map { it.id })
        assertTrue(s.news.isEmpty())
    }

    @Test
    fun statusFallbackWithoutStatusgeberSorting() {
        val cluster = JSONObject(
            """{"status": {"2": {"id": 2, "name": "B", "sorting": 2}, "1": {"id": 1, "name": "A", "sorting": 1},
                "3": {"id": 3, "name": "Nur Alarm", "show_on_statusgeber": false}}}""",
        )
        assertEquals(listOf("A", "B"), DiveraParse.statuses(cluster).map { it.name })
    }

    @Test
    fun snapshotRoundTripAndUpdates() {
        val s = DiveraParse.snapshot(pull, null, null, now)
        val back = Snapshot.fromJson(s.toJson())
        assertEquals(s, back)

        val changed = back.withParticipation(5, 3)
        val drill = changed.events.first { it.id == 5 }
        assertEquals(3, drill.participation)
        assertEquals(13, drill.yes)
        assertEquals(4, drill.no)

        assertEquals(12, back.withStatus(12, now).statusId)
        assertEquals(0, back.withNewsRead(4).unreadNews)
    }

    @Test
    fun alarmTitleAndAnswers() {
        assertEquals("F2" to "Wohnungsbrand", AlarmData.splitTitle("F2 – Wohnungsbrand"))
        assertEquals("THL 1" to "VU eingeklemmte Person", AlarmData.splitTitle("THL 1 VU eingeklemmte Person"))
        assertEquals("B3" to "Gebäudebrand", AlarmData.splitTitle("B3: Gebäudebrand"))
        assertEquals("" to "Probealarm", AlarmData.splitTitle("Probealarm"))

        assertEquals(Answer.POSITIVE, Answer.classify("Komme"))
        assertEquals(Answer.NEGATIVE, Answer.classify("Komme nicht"))
        assertEquals(Answer.LATER, Answer.classify("Komme später als 10min"))
        assertEquals(Answer.OTHER, Answer.classify("Bereitschaft"))
        assertFalse(Answer.classify("Ja") == Answer.NEGATIVE)
    }
}
