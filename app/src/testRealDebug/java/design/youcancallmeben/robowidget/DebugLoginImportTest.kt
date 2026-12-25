package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.Session
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DebugLoginImportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun validSessionWithEmptyEmailIsSavedAndInputRemoved() {
        val session = fixtureSession().copy(loginBaseUrl = "https://region.invalid")
        var saved: Session? = null
        val input = folder.newFile("login-import.json").apply { writeText(Json.encodeToString(session)) }
        assertTrue(importDebugLogin(input) { saved = it })
        assertEquals(session, saved)
        assertFalse(input.exists())
    }

    @Test fun malformedInputIsRemovedWithoutReplacingExistingLogin() {
        val original = fixtureSession().copy(loginBaseUrl = "https://region.invalid")
        var saved = original
        val input = folder.newFile("login-import.json").apply { writeText("""{"token":""") }
        assertFalse(importDebugLogin(input) { saved = it })
        assertEquals(original, saved)
        assertFalse(input.exists())
    }

    @Test fun saveFailureStillDeletesInput() {
        val valid = fixtureSession().copy(loginBaseUrl = "https://region.invalid")
        val input = folder.newFile("login-import.json").apply { writeText(Json.encodeToString(valid)) }
        assertFalse(importDebugLogin(input) { error("fixture persistence failure") })
        assertFalse(input.exists())
    }

    @Test fun invalidFieldsAreRefusedBeforeSave() {
        val invalid = fixtureSession().copy(loginBaseUrl = "http://region.invalid")
        val input = folder.newFile("login-import.json").apply { writeText(Json.encodeToString(invalid)) }
        assertFalse(importDebugLogin(input) { fail("Invalid session reached save") })
        assertFalse(input.exists())
    }
}
