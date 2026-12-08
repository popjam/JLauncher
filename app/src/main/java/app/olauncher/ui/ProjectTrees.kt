package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.MeowfiaData

// The folder trees of Newsletter, Goosepipe, JLauncher and Meowfia ([ProjectFolders]); Massage's is in MassageFolders.kt

internal fun newsletterFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.NEWSLETTER, children = listOf(
        folder("issues", R.string.folder_issues, StatIcons.NEWSPAPER, children = listOf(
            data("daily", R.string.folder_daily, FolderIcons.DAILY, NewsletterIssueList.SOURCE, "daily"),
            data("weekly", R.string.folder_weekly, FolderIcons.WEEKLY, NewsletterIssueList.SOURCE, "weekly"),
            data("custom", R.string.folder_custom, FolderIcons.SLIDERS, NewsletterIssueList.SOURCE, "custom"),
        )),
    ))
}

internal fun goosepipeFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.GOOSEPIPE, children = listOf(
        website(GoosepipeUpdates.SITE),
    ))
}

internal fun jlauncherFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.JLAUNCHER, children = listOf(
        data("changes", R.string.project_changes, FolderIcons.LIST, DataLists.JLAUNCHER_CHANGES),
    ))
}

internal fun meowfiaFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.MEOWFIA, children = listOf(
        data("roles", R.string.project_roles, FolderIcons.CARDS, DataLists.MEOWFIA_ROLES, "roles"),
        data("flowers", R.string.project_flowers, FolderIcons.FLOWER, DataLists.MEOWFIA_ROLES, "flowers"),
        data("lab", R.string.project_lab, FolderIcons.FLASK, DataLists.MEOWFIA_LAB),
        website(MeowfiaData.SITE),
    ))
}
