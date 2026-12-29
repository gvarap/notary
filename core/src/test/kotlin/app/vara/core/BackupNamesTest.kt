package app.vara.core

import app.vara.core.backup.BackupNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BackupNamesTest {
    @Test fun newNames() {
        assertEquals("Notary backup 2026-12-29 0805.notary", BackupNames.autoBackupName(LocalDateTime.of(2026, 12, 29, 8, 5)))
        assertEquals("Notary export 2026-12-29.notary", BackupNames.exportName(LocalDate.of(2026, 12, 29)))
    }

    @Test fun backupsFromTheOldNameStillCount() {
        assertTrue(BackupNames.isAutoBackup("Vara backup 2026-12-29 0700.vara"))
        assertTrue(BackupNames.isAutoBackup("Notary backup 2026-12-30 0700.notary"))
        assertFalse(BackupNames.isAutoBackup("Vara export 2026-12-29.vara"))
        assertFalse(BackupNames.isAutoBackup("holiday.jpg"))
    }

    @Test fun pruningKeepsTheNewestAcrossOldAndNewNames() {
        val names = listOf(
            "Vara backup 2026-12-27 0700.vara",
            "Vara backup 2026-12-28 0700.vara",
            "Notary backup 2026-12-29 0900.notary",
            "Notary backup 2026-12-30 0900.notary",
            "My own file.txt",
        )
        assertEquals(listOf("Vara backup 2026-12-28 0700.vara", "Vara backup 2026-12-27 0700.vara"), BackupNames.toPrune(names, 2))
        assertEquals(emptyList<String>(), BackupNames.toPrune(names, 10))
    }
}
