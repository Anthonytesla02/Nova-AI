package com.nova.assistant

import com.nova.assistant.data.local.NoteTaskEntity
import com.nova.assistant.domain.DirectNotesCommand
import com.nova.assistant.domain.NoteTaskType
import com.nova.assistant.domain.NotesTasksHelper
import com.nova.assistant.domain.WeatherFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class WeatherAndNotesTest {

    @Test
    fun parsesOpenMeteoGeocodingAndForecastInMetricAndImperialUnits() {
        val geoJson = """
            {
              "results": [
                {
                  "name": "Accra",
                  "latitude": 5.55602,
                  "longitude": -0.1969,
                  "country": "Ghana",
                  "admin1": "Greater Accra"
                }
              ]
            }
        """.trimIndent()

        val geocoded = WeatherFormatter.parseOpenMeteoGeocoding(geoJson)
        assertNotNull(geocoded)
        assertEquals("Accra, Greater Accra, Ghana", geocoded!!.name)
        assertEquals(5.55602, geocoded.latitude, 0.0001)

        val forecastJson = """
            {
              "current_units": { "temperature_2m": "°C" },
              "current": {
                "temperature_2m": 29.4,
                "apparent_temperature": 32.1,
                "relative_humidity_2m": 74,
                "weather_code": 2,
                "wind_speed_10m": 14.2
              },
              "hourly": {
                "temperature_2m": [29.4, 29.0, 28.5, 28.0, 27.2],
                "precipitation_probability": [10, 15, 25, 40, 35],
                "weather_code": [2, 2, 3, 80, 61]
              },
              "daily": {
                "time": ["2026-12-12", "2026-12-13", "2026-12-14"],
                "weather_code": [2, 80, 1],
                "temperature_2m_max": [31.0, 30.2, 31.8],
                "temperature_2m_min": [24.2, 23.8, 24.0],
                "precipitation_probability_max": [35, 65, 15]
              }
            }
        """.trimIndent()

        val report = WeatherFormatter.parseOpenMeteoForecast(
            rawJson = forecastJson,
            placeLabel = "Accra, Greater Accra",
            useFahrenheit = false
        )
        assertNotNull(report)
        assertEquals("°C", report!!.temperatureUnitSymbol)
        assertEquals("partly cloudy", report.currentCondition)
        assertEquals(3, report.daily.size)

        val todaySpeech = WeatherFormatter.formatSpokenReport(report, "today")
        assertTrue(todaySpeech.contains("Accra, Greater Accra"))
        assertTrue(todaySpeech.contains("29°C"))
        assertTrue(todaySpeech.contains("partly cloudy"))
        assertTrue(todaySpeech.contains("31°C"))

        val tomorrowSpeech = WeatherFormatter.formatSpokenReport(report, "tomorrow")
        assertTrue(tomorrowSpeech.contains("Tomorrow in Accra, Greater Accra"))
        assertTrue(tomorrowSpeech.contains("slight rain showers"))
        assertTrue(tomorrowSpeech.contains("65%"))

        val weekSpeech = WeatherFormatter.formatSpokenReport(report, "week")
        assertTrue(weekSpeech.contains("Today: partly cloudy"))
        assertTrue(weekSpeech.contains("Tomorrow: slight rain showers"))

        assertTrue(WeatherFormatter.prefersFahrenheit(Locale.US))
        assertFalse(WeatherFormatter.prefersFahrenheit(Locale.UK))
    }

    @Test
    fun resolvesOrdinalsSplitsBatchItemsAndFormatsOrderedTasks() {
        assertEquals(1, NotesTasksHelper.parseOrdinalIndex("first task"))
        assertEquals(3, NotesTasksHelper.parseOrdinalIndex("what is my third task"))
        assertEquals(3, NotesTasksHelper.parseOrdinalIndex("task #3"))
        assertEquals(4, NotesTasksHelper.parseOrdinalIndex("check my 4th task"))
        assertEquals(-1, NotesTasksHelper.parseOrdinalIndex("tell me my last task"))
        assertNull(NotesTasksHelper.parseOrdinalIndex("what tasks do I have"))

        val batch = NotesTasksHelper.splitBatchItems("1. Buy milk, Call Sam, and Finish Nova presentation")
        assertEquals(listOf("Buy milk", "Call Sam", "Finish Nova presentation"), batch)

        val now = 1_700_000_000_000L
        val entries = listOf(
            NoteTaskEntity(id = 1, entryType = NoteTaskType.TASK.name, title = "Done task", isCompleted = true, position = 1, createdAt = now, updatedAt = now),
            NoteTaskEntity(id = 2, entryType = NoteTaskType.TASK.name, title = "Buy milk", isCompleted = false, position = 1, createdAt = now, updatedAt = now),
            NoteTaskEntity(id = 3, entryType = NoteTaskType.TASK.name, title = "Call Sam", isCompleted = false, position = 2, createdAt = now, updatedAt = now),
            NoteTaskEntity(id = 4, entryType = NoteTaskType.TASK.name, title = "Review slides", dueHint = "Today 5pm", isCompleted = false, position = 3, createdAt = now, updatedAt = now),
            NoteTaskEntity(id = 5, entryType = NoteTaskType.NOTE.name, title = "Launch Checklist", content = "Verify Codemagic APK signature", createdAt = now, updatedAt = now)
        )

        val thirdReply = NotesTasksHelper.formatSingleTaskReply(entries, 3)
        assertTrue(thirdReply.contains("task number 3"))
        assertTrue(thirdReply.contains("Review slides"))
        assertTrue(thirdReply.contains("Today 5pm"))

        val lastTask = NotesTasksHelper.resolveTaskByIndexOrQuery(entries, index = -1)
        assertEquals("Review slides", lastTask?.title)

        val listSpeech = NotesTasksHelper.formatTaskListForVoice(entries)
        assertTrue(listSpeech.contains("3 active tasks"))
        assertTrue(listSpeech.contains("1. Buy milk"))
        assertTrue(listSpeech.contains("3. Review slides"))

        val notesSpeech = NotesTasksHelper.formatNotesListForVoice(entries)
        assertTrue(notesSpeech.contains("Launch Checklist"))
    }

    @Test
    fun parsesDirectVoiceAndTextNotesCommands() {
        val q3 = NotesTasksHelper.parseDirectCommand("What is my third task?")
        assertEquals(DirectNotesCommand.GetTaskByIndex(3), q3)

        val addBatch = NotesTasksHelper.parseDirectCommand("Add these to my tasks: buy groceries, email Alex and book dentist")
        assertTrue(addBatch is DirectNotesCommand.AddTasks)
        assertEquals(
            listOf("buy groceries", "email Alex", "book dentist"),
            (addBatch as DirectNotesCommand.AddTasks).items
        )

        val complete = NotesTasksHelper.parseDirectCommand("Mark my second task done")
        assertTrue(complete is DirectNotesCommand.CompleteTask)
        assertEquals(2, (complete as DirectNotesCommand.CompleteTask).index)

        val share = NotesTasksHelper.parseDirectCommand("Send my tasks to Google Keep")
        assertEquals(DirectNotesCommand.ShareToExternalApp(appName = "Google Keep", query = null), share)

        val note = NotesTasksHelper.parseDirectCommand("Take a note: Remember to test offline weather fallback")
        assertTrue(note is DirectNotesCommand.SaveNote)
        assertEquals("Remember to test offline weather fallback", (note as DirectNotesCommand.SaveNote).content)

        assertNull(NotesTasksHelper.parseDirectCommand("Tell me a joke about robots"))
    }

    @Test
    fun resolvesAndUpdatesExistingNotesInPlaceWithoutCreatingDuplicates() {
        val now = 1_700_000_000_000L
        val entries = listOf(
            NoteTaskEntity(
                id = 10,
                entryType = NoteTaskType.NOTE.name,
                title = "Shopping List",
                content = "Bread\nButter",
                createdAt = now - 5_000L,
                updatedAt = now - 5_000L
            ),
            NoteTaskEntity(
                id = 11,
                entryType = NoteTaskType.NOTE.name,
                title = "Family Reminder",
                content = "Call Auntie",
                createdAt = now,
                updatedAt = now
            )
        )

        val byTitle = NotesTasksHelper.resolveNoteByIndexOrQuery(entries, index = null, query = "shopping")
        assertEquals(10L, byTitle?.id)

        val latest = NotesTasksHelper.resolveNoteByIndexOrQuery(entries, index = -1, query = null)
        assertEquals(11L, latest?.id)

        val appended = NotesTasksHelper.mergeUpdatedNoteContent("Bread\nButter", "Eggs and Milk", append = true)
        assertEquals("Bread\nButter\nEggs and Milk", appended)

        val replaced = NotesTasksHelper.mergeUpdatedNoteContent("Bread\nButter", "Only Milk", append = false)
        assertEquals("Only Milk", replaced)

        val appendCmd = NotesTasksHelper.parseDirectCommand("Add eggs and milk to my shopping note")
        assertTrue(appendCmd is DirectNotesCommand.UpdateNote)
        val u1 = appendCmd as DirectNotesCommand.UpdateNote
        assertTrue(u1.append)
        assertEquals("shopping", u1.titleQuery)
        assertEquals("eggs and milk", u1.newContent)

        val editCmd = NotesTasksHelper.parseDirectCommand("Edit my last note to say Mom is coming back")
        assertTrue(editCmd is DirectNotesCommand.UpdateNote)
        val u2 = editCmd as DirectNotesCommand.UpdateNote
        assertEquals(-1, u2.index)
        assertEquals("Mom is coming back", u2.newContent)

        val readCmd = NotesTasksHelper.parseDirectCommand("Read my shopping note")
        assertTrue(readCmd is DirectNotesCommand.GetNote)
        assertEquals("shopping", (readCmd as DirectNotesCommand.GetNote).query)

        val deleteCmd = NotesTasksHelper.parseDirectCommand("Delete my shopping note")
        assertTrue(deleteCmd is DirectNotesCommand.DeleteNote)
        assertEquals("shopping", (deleteCmd as DirectNotesCommand.DeleteNote).query)
    }
}
