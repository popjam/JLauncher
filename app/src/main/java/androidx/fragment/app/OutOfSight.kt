package androidx.fragment.app

object OutOfSight {

    var now = false
        private set

    fun start(activity: FragmentActivity) {
        now = true
        activity.mFragments.dispatchStart()
    }

    fun stop(activity: FragmentActivity) {
        now = false
        activity.mFragments.dispatchStop()
    }

    fun over() {
        now = false
    }
}
