package com.suzu.downloader.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeViewModelSyncTest {

    @Test
    fun enqueueSync_preservesForceRestoreWhenTriggeredDuringActiveSync() {
        val coordinator = HistorySyncCoordinator(initialHasPermission = false)

        // Sync awal dari HomeViewModel.init berjalan dengan forceRestore = false
        assertTrue(coordinator.enqueueSync(forceRestore = false))
        assertEquals(false, coordinator.nextPassOrFinish())

        // Pengguna langsung menekan Izinkan saat sync awal masih berlangsung:
        // ON_RESUME (false) lalu permissionLauncher (true) tidak boleh dibuang
        assertFalse(coordinator.enqueueSync(forceRestore = false))
        assertFalse(coordinator.enqueueSync(forceRestore = true))

        // Pass berikutnya harus membawa forceRestore = true hasil penggabungan
        assertEquals(true, coordinator.nextPassOrFinish())
        assertNull(coordinator.nextPassOrFinish())
    }

    @Test
    fun evaluatePermissionUpdate_triggersForceRestoreAndEpochBumpOnceOnGrant() {
        val coordinator = HistorySyncCoordinator(initialHasPermission = false)

        // Sebelum izin diberikan: tidak ada aksi restore/reload
        assertNull(coordinator.evaluatePermissionUpdate(hasPermission = false, forceRestoreIfGranted = false))

        // ON_RESUME atau callback pertama mendeteksi transisi false -> true
        assertEquals(
            true to true,
            coordinator.evaluatePermissionUpdate(hasPermission = true, forceRestoreIfGranted = false),
        )

        // Callback launcher yang datang 5ms kemudian tidak memicu toast/forceRestore ganda
        assertNull(
            coordinator.evaluatePermissionUpdate(hasPermission = true, forceRestoreIfGranted = true),
        )

        // ON_RESUME berikutnya berjalan sebagai sinkronisasi reguler tanpa toast restore
        assertEquals(
            false to false,
            coordinator.evaluatePermissionUpdate(hasPermission = true, forceRestoreIfGranted = false),
        )
    }

    @Test
    fun abortIfRunning_allowsCleanRestartAfterFailure() {
        val coordinator = HistorySyncCoordinator(initialHasPermission = true)

        assertTrue(coordinator.enqueueSync(forceRestore = false))
        assertEquals(false, coordinator.nextPassOrFinish())
        coordinator.abortIfRunning()

        assertTrue(coordinator.enqueueSync(forceRestore = true))
        assertEquals(true, coordinator.nextPassOrFinish())
        assertNull(coordinator.nextPassOrFinish())
    }
}
