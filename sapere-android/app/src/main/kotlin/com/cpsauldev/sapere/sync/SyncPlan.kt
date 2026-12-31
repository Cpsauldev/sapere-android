package com.cpsauldev.sapere.sync

/** A file on this device. */
data class LocalFile(val size: Long, val modified: Long)

/** How a file was after the last time that it was synced. */
data class Synced(val local: LocalFile, val version: String)

enum class SyncAction {
    Upload,
    Download,

    /** Downloads a file that was changed on both sides, so the one here has to be kept somewhere. */
    Replace,
    /** Uploads one that was changed on both sides, so the one on the server has to be kept somewhere. */
    Overwrite,
    DeleteHere,
    DeleteOnServer,

    /** Both are the same already. */
    Remember,
    Forget,
    Nothing,
}

/**
 * What to do with a file that is here, on the server, or was synced before.
 *
 * The side that changed wins. If both did, the newest one wins, like in the
 * Flutter app. An empty file on the server is one that was deleted.
 */
fun plan(local: LocalFile?, remote: RemoteFile?, synced: Synced?): SyncAction {
    val isHereChanged = local != synced?.local
    val isServerChanged = remote?.version != synced?.version
    val isOnServer = remote != null && remote.size > 0
    if (local == null) return when {
        !isOnServer -> if (synced == null) SyncAction.Nothing else SyncAction.Forget
        synced == null || isServerChanged -> SyncAction.Download
        else -> SyncAction.DeleteOnServer
    }
    if (remote == null) return SyncAction.Upload

    // The server only has whole seconds
    val difference = remote.modified / 1000 - local.modified / 1000
    if (!isOnServer) {
        val isNewer = if (synced == null) difference > 0 else !isHereChanged || difference > 0
        return if (isNewer) SyncAction.DeleteHere else SyncAction.Upload
    }
    return when {
        !isHereChanged && !isServerChanged -> SyncAction.Nothing
        !isHereChanged -> SyncAction.Download
        !isServerChanged -> SyncAction.Upload
        difference == 0L -> SyncAction.Remember
        difference > 0 -> SyncAction.Replace
        else -> SyncAction.Overwrite
    }
}
