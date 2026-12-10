package com.lielu.todo.ui.update

import com.lielu.githubupdater.UpdateManager
import com.lielu.githubupdater.UpdateState
import java.io.File

/** Reprend une installation explicitement demandée après le retour des réglages Android. */
internal class UpdateInstallRequest(
    private val manager: UpdateManager,
) {
    private var waitingForPermission: File? = null

    suspend fun install(apk: File) {
        if (manager.canInstallPackages()) {
            manager.installUpdateAsync(apk)
        } else {
            manager.openInstallPermissionSettings()
            waitingForPermission = apk
        }
    }

    suspend fun resumeAfterPermission() {
        val apk = waitingForPermission ?: return
        waitingForPermission = null
        if (manager.state.value == UpdateState.Downloaded(apk) && manager.canInstallPackages()) {
            manager.installUpdateAsync(apk)
        }
    }
}
