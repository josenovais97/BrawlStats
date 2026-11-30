package net.brawlzone.bubble

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Bubble Supporter app icons (1.47): the classic icon, or the Supporter ring,
 * Obsidian or Holo, swapped by turning launcher entries on and off.
 *
 * Each icon is an `<activity-alias>` of HomeActivity in the manifest. The
 * classic one keeps the component name `.MainActivity`, which is what the
 * launcher entry was called before 1.47, so updating does not break icons
 * people already pinned to their home screen. Code always starts HomeActivity
 * itself, which is never switched off, so notifications, widgets and
 * shortcuts work whichever icon is on.
 */
object AppIcons {

    data class Icon(val id: String, val alias: String, val icon: Int, val label: Int)

    val ALL = listOf(
        Icon("classic", "net.brawlzone.bubble.MainActivity", R.mipmap.ic_launcher, R.string.icon_classic),
        Icon("supporter", "net.brawlzone.bubble.IconSupporter", R.mipmap.ic_launcher_supporter, R.string.ring_supporter),
        Icon("obsidian", "net.brawlzone.bubble.IconObsidian", R.mipmap.ic_launcher_obsidian, R.string.theme_obsidian),
        Icon("holo", "net.brawlzone.bubble.IconHolo", R.mipmap.ic_launcher_holo, R.string.theme_holo),
    )

    private fun component(context: Context, icon: Icon) = ComponentName(context.packageName, icon.alias)

    /** Whether the launcher shows this entry; the manifest's own value unless the app changed it. */
    private fun shown(context: Context, icon: Icon): Boolean =
        when (context.packageManager.getComponentEnabledSetting(component(context, icon))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon.id == "classic"
            else -> false
        }

    fun current(context: Context): Icon =
        runCatching { ALL.drop(1).firstOrNull { shown(context, it) } }.getOrNull() ?: ALL[0]

    /**
     * Puts this icon on the launcher. The new entry goes on before the old
     * ones go off, so the app is never without one. False when it could not
     * (a locked icon, or the system refused).
     */
    fun set(context: Context, id: String): Boolean {
        val target = ALL.firstOrNull { it.id == id } ?: return false
        if (target.id != "classic" && !Supporter.active(context)) return false
        val pm = context.packageManager
        return runCatching {
            pm.setComponentEnabledSetting(
                component(context, target),
                // The classic entry is on in the manifest: back to that rather than forced.
                if (target.id == "classic") PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            for (other in ALL) {
                if (other == target) continue
                pm.setComponentEnabledSetting(
                    component(context, other),
                    if (other.id == "classic") PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP,
                )
            }
            true
        }.getOrDefault(false)
    }

    /** No longer a supporter (a refund): the classic icon comes back. */
    fun check(context: Context) {
        if (!Supporter.active(context) && current(context).id != "classic") set(context, "classic")
    }
}
