package app.olauncher.helper

/**
 * Set while a system file or folder picker is open, so the page that asked isn't closed underneath it (the launcher's
 * Home handling reads it). Kept here, not in a view model, so pages in the experimental activity can set it without
 * making the launcher's [app.olauncher.MainViewModel]; [app.olauncher.MainViewModel.isPickingFile] is this.
 */
object FilePicking {
    @Volatile
    var active = false
}
