package com.dparadox.bondcam.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.ThemeMode
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsDataStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun defaultsThenPersistedUpdates() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "settings.preferences_pb")
        }
        val store = SettingsDataStore(dataStore)

        assertEquals(AppSettings(), store.settings.first())

        store.setThemeMode(ThemeMode.AMOLED)
        store.setDynamicColor(true)
        store.setReduceMotion(true)
        store.setLegalNoticeAcceptedVersion(AppSettings.CURRENT_LEGAL_NOTICE_VERSION)

        val updated = store.settings.first()
        assertEquals(ThemeMode.AMOLED, updated.themeMode)
        assertEquals(true, updated.dynamicColor)
        assertEquals(true, updated.reduceMotion)
        assertTrue(updated.legalNoticeAccepted)
    }
}
