package com.machiav3lli.backup

import com.machiav3lli.backup.manager.handler.RootAccess
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RootAccessTest {
    @Test fun nonRootAllowsOnlyApkForRegularApps() {
        assertTrue(RootAccess.canBackup(false, "sample", MODE_APK, false))
        assertFalse(RootAccess.canBackup(false, "sample", MODE_DATA, false))
        assertFalse(RootAccess.canBackup(false, "sample", MODE_APK or MODE_DATA, false))
        assertFalse(RootAccess.canBackup(false, "sample", MODE_DATA_DE, false))
    }

    @Test fun providerExportsAreDistinctFromRootSpecials() {
        assertTrue(RootAccess.canBackup(true, "special.smsmms.json", MODE_DATA, false))
        assertTrue(RootAccess.canBackup(true, "special.calllogs.json", MODE_DATA, false))
        assertFalse(RootAccess.canBackup(true, "special.wifi.access.points", MODE_DATA, false))
    }

    @Test fun rootAllowsPrivateArchives() {
        assertTrue(RootAccess.canBackup(false, "sample", MODE_APK or MODE_DATA, true))
        assertTrue(RootAccess.canBackup(true, "special.wifi.access.points", MODE_DATA, true))
    }
}
