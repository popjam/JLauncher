package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.MassageSync

// Massage's folder tree ([ProjectFolders]). Owned by the Massage builder: fill in the hints, actions,
// the Past and Cancelled sources, Takings' page and the folder settings here. See .dev/folders/API.md.

/** The "Sign in" row pinned at the top of Massage and each of its folders while signed out */
internal fun massageSignInAction(context: android.content.Context): List<ListAction> =
    if (MassageSync.signedIn(context)) emptyList()
    else listOf(ListAction(context.getString(R.string.massage_sign_in), FolderIcons.KEY) { f ->
        f.massageSignIn { (f as? DataListPageFragment)?.reload() }
    })

internal fun massageFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.MASSAGE, actions = ::massageSignInAction, children = listOf(
        folder("appointments", R.string.massage_appointments, FolderIcons.CALENDAR, actions = ::massageSignInAction, children = listOf(
            data("upcoming", R.string.massage_upcoming, FolderIcons.CALENDAR, MassageLists.UPCOMING, actions = ::massageSignInAction),
            // Placeholders until their sources exist (t10)
            data("past", R.string.folder_past, FolderIcons.HISTORY, "massage.past", actions = ::massageSignInAction),
            data("cancelled", R.string.folder_cancelled, FolderIcons.CANCELLED, "massage.cancelled", actions = ::massageSignInAction),
        )),
        data("availability", R.string.folder_availability, FolderIcons.CLOCK, MassageLists.FREE, actions = ::massageSignInAction),
        data("clients", R.string.massage_clients, StatIcons.SOCIAL, MassageLists.CLIENTS, actions = ::massageSignInAction),
        data("vouchers", R.string.massage_vouchers, FolderIcons.TICKET, MassageLists.VOUCHERS, actions = ::massageSignInAction),
        // Placeholder: opens MassageTakingsPageFragment once it exists
        page("takings", R.string.massage_takings, FolderIcons.COINS) { null },
        website(MassageSync.SITE),
    ))
}
