package app.olauncher.helper

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.olauncher.data.BackupManager

object DriveFolder {

    private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun readable(context: Context): Boolean {
        val folder = DeviceTime.folder(context).takeIf { it.isNotEmpty() } ?: return false
        return context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == folder }
    }

    fun picked(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        runCatching { resolver.takePersistableUriPermission(uri, READ or WRITE) }
            .onFailure { runCatching { resolver.takePersistableUriPermission(uri, READ) } }
        DeviceTime.setFolder(context, uri)
    }

    fun refresh(context: Context, uri: Uri) {
        runCatching { DeviceTime.refresh(context, force = true) }
        runCatching { Vibecoding.refresh(context, force = true) }
        runCatching { BackupManager.resumeIn(context, uri) }
    }

    fun pickerBlock(context: Context): Lockdown.Block? = runCatching {
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).resolveActivity(context.packageManager)?.packageName
            ?.let { Lockdown.blockFor(context, it, opening = true) }
    }.getOrNull()
}
