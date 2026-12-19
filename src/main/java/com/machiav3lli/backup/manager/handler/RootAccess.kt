package com.machiav3lli.backup.manager.handler

import com.machiav3lli.backup.MODE_APK
import com.machiav3lli.backup.MODE_DATA

internal object RootAccess {
    fun canBackup(special: Boolean, name: String, mode: Int, rooted: Boolean): Boolean {
        if (rooted) return true
        if (!special) return mode == MODE_APK
        return mode == MODE_DATA && (name == "special.smsmms.json" || name == "special.calllogs.json")
    }
}
