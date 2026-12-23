package app.lawnchair.s25

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.lawnchair.flowerpot.Flowerpot
import app.lawnchair.flowerpot.rules.Rules
import app.lawnchair.predictions.LawnchairPredictionManager
import app.lawnchair.predictions.PredictionAppKey
import com.android.launcher3.BaseActivity
import com.android.launcher3.BubbleTextView
import com.android.launcher3.R
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import com.android.launcher3.views.ActivityContext
import java.util.concurrent.TimeUnit

/** The groups of the App Library, in the order they are shown when they hold equally many apps. */
enum class S25Category(val label: Int, vararg val pots: String) {
    RECENT(R.string.s25_recently_added),
    SOCIAL(R.string.s25_social, "SOCIAL", "COMMUNICATION", "DATING"),
    PRODUCTIVITY(R.string.s25_productivity, "PRODUCTIVITY", "BUSINESS"),
    ENTERTAINMENT(R.string.s25_entertainment, "MUSIC", "VIDEO", "ENTERTAINMENT", "COMICS", "SPORTS", "EVENTS"),
    GAMES(R.string.s25_games, "GAME"),
    CREATIVITY(R.string.s25_creativity, "PHOTOGRAPHY", "ART_AND_DESIGN"),
    FINANCE(R.string.s25_finance, "FINANCE"),
    SHOPPING(R.string.s25_shopping, "SHOPPING", "FOOD_AND_DRINK", "BEAUTY", "LIFESTYLE", "HOUSE_AND_HOME"),
    TRAVEL(R.string.s25_travel, "MAPS_AND_NAVIGATION", "AUTO_AND_VEHICLES"),
    HEALTH(R.string.s25_health, "HEALTH_AND_FITNESS", "MEDICAL"),
    READING(R.string.s25_reading, "NEWS", "BOOKS_AND_REFERENCE", "EDUCATION", "PARENTING"),
    UTILITIES(R.string.s25_utilities, "TOOLS", "PERSONALIZATION", "WEATHER", "LIBRARIES_AND_DEMO"),
    OTHER(R.string.s25_other),
}

data class S25Group(val category: S25Category, val apps: List<AppInfo>) {
    /** As they are now: an app keeps its object when its icon changes. */
    private val icons = apps.map { it.bitmap }

    fun looksLike(other: S25Group) = category == other.category && apps.size == other.apps.size &&
        apps.indices.all { apps[it] === other.apps[it] && icons[it] === other.icons[it] }
}

/** Sorts apps into the groups of the App Library. */
class S25Library(private val context: Context) {
    @Volatile
    private var known: Map<String, S25Category>? = null

    /** Slow the first time: it reads the lists of apps by category. */
    fun sort(apps: List<AppInfo>): List<S25Group> {
        val rank = popularity()
        val groups = apps.groupBy(::categoryOf).map { (category, members) -> S25Group(category, order(members, rank)) }
        val recent = recentlyAdded(apps)
        return listOfNotNull(recent.takeIf { it.isNotEmpty() }?.let { S25Group(S25Category.RECENT, it) }) +
            groups.sortedWith(compareBy<S25Group> { it.category == S25Category.OTHER }.thenByDescending { it.apps.size }.thenBy { it.category })
    }

    /** What [apps] someone is likely to look for: the ones used most, then the newest. */
    fun suggest(apps: List<AppInfo>, count: Int): List<AppInfo> {
        val rank = popularity()
        val used = apps.filter { keyOf(it) in rank }.sortedBy { rank[keyOf(it)] }
        return (used + recentlyAdded(apps)).distinctBy(::keyOf).take(count)
    }

    /** The most used apps come first because the card shows those large; the others keep the alphabet. */
    private fun order(apps: List<AppInfo>, rank: Map<String, Int>): List<AppInfo> {
        val top = apps.sortedBy { rank[keyOf(it)] ?: Int.MAX_VALUE }.take(S25LibraryCard.LARGE)
        return top + (apps - top.toSet())
    }

    private fun keyOf(app: AppInfo) = app.componentName?.let { PredictionAppKey.create(it, UserCache.INSTANCE.get(context).getSerialNumberForUser(app.user).toString()) }.orEmpty()

    private fun popularity() = LawnchairPredictionManager.getInstance(context).run { (allAppsStore.getEntries() + hotseatStore.getEntries()) }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.withIndex().associate { (i, entry) -> entry.key to i }

    private fun recentlyAdded(apps: List<AppInfo>): List<AppInfo> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(RECENT_DAYS)
        return apps.mapNotNull { app ->
            val added = runCatching { launcherApps.resolveActivity(app.intent, app.user)?.firstInstallTime }.getOrNull() ?: 0
            if (added > since) app to added else null
        }.sortedByDescending { it.second }.map { it.first }.take(RECENT_MAX)
    }

    /** What a folder with [apps] is about: the group that at least half of them share. */
    fun nameFor(apps: List<ItemInfo>): String? {
        val (category, count) = apps.groupingBy(::categoryOf).eachCount().maxByOrNull { it.value } ?: return null
        return if (category == S25Category.OTHER || count * 2 < apps.size) null else context.getString(category.label)
    }

    private fun categoryOf(app: ItemInfo): S25Category {
        val name = app.targetPackage ?: return S25Category.OTHER
        Ours.entries.firstOrNull { (prefix, _) -> name == prefix || name.startsWith("$prefix.") }?.let { return it.value }
        knownApps()[name]?.let { return it }
        val info = runCatching { context.packageManager.getApplicationInfo(name, PackageManager.MATCH_UNINSTALLED_PACKAGES) }.getOrNull()
        when (info?.category) {
            ApplicationInfo.CATEGORY_GAME -> return S25Category.GAMES
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> return S25Category.ENTERTAINMENT
            ApplicationInfo.CATEGORY_IMAGE -> return S25Category.CREATIVITY
            ApplicationInfo.CATEGORY_SOCIAL -> return S25Category.SOCIAL
            ApplicationInfo.CATEGORY_NEWS -> return S25Category.READING
            ApplicationInfo.CATEGORY_MAPS -> return S25Category.TRAVEL
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> return S25Category.PRODUCTIVITY
            ApplicationInfo.CATEGORY_ACCESSIBILITY -> return S25Category.UTILITIES
        }
        val words = "$name ${app.title}".lowercase()
        Words.firstOrNull { (pattern, _) -> pattern.containsMatchIn(words) }?.let { return it.second }
        return if (info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0) S25Category.UTILITIES else S25Category.OTHER
    }

    /** Lawnchair's lists. An app can be in several, and the first group here wins. */
    private fun knownApps() = known ?: HashMap<String, S25Category>().also { map ->
        val manager = Flowerpot.Manager.getInstance(context)
        for (category in S25Category.entries) for (pot in category.pots) {
            manager.getPot(pot)?.rules?.forEach { if (it is Rules.Package) map.putIfAbsent(it.filter, category) }
        }
        known = map
    }

    private companion object {
        const val RECENT_DAYS = 30L
        const val RECENT_MAX = 12

        /** Newer than the lists, or in the wrong one. The longer name has to come before the shorter one it starts with. */
        val Ours = linkedMapOf(
            "com.samsung.android.app.contacts" to S25Category.SOCIAL,
            "com.samsung.android.dialer" to S25Category.SOCIAL,
            "com.samsung.android.messaging" to S25Category.SOCIAL,
            "com.google.android.dialer" to S25Category.SOCIAL,
            "com.google.android.contacts" to S25Category.SOCIAL,
            "com.google.android.apps.messaging" to S25Category.SOCIAL,
            "com.instagram" to S25Category.SOCIAL,
            "com.reddit" to S25Category.SOCIAL,
            "com.discord" to S25Category.SOCIAL,
            "com.samsung.android.calendar" to S25Category.PRODUCTIVITY,
            "com.samsung.android.app.reminder" to S25Category.PRODUCTIVITY,
            "com.samsung.android.app.notes" to S25Category.PRODUCTIVITY,
            "com.samsung.android.email" to S25Category.PRODUCTIVITY,
            "com.google.android.gm" to S25Category.PRODUCTIVITY,
            "com.google.android.calendar" to S25Category.PRODUCTIVITY,
            "com.google.android.keep" to S25Category.PRODUCTIVITY,
            "com.google.android.apps.tasks" to S25Category.PRODUCTIVITY,
            "com.google.android.apps.docs" to S25Category.PRODUCTIVITY,
            "com.google.android.apps.bard" to S25Category.PRODUCTIVITY,
            "com.google.android.apps.labs.language.tailwind" to S25Category.PRODUCTIVITY,
            "com.google.android.apps.classroom" to S25Category.READING,
            "com.microsoft.xboxone" to S25Category.GAMES,
            "com.microsoft.bing" to S25Category.UTILITIES,
            "com.microsoft" to S25Category.PRODUCTIVITY,
            "com.openai" to S25Category.PRODUCTIVITY,
            "ai.perplexity" to S25Category.PRODUCTIVITY,
            "ai.x" to S25Category.PRODUCTIVITY,
            "com.github" to S25Category.PRODUCTIVITY,
            "com.samsung.android.game" to S25Category.GAMES,
            "com.valvesoftware" to S25Category.GAMES,
            "com.supercell" to S25Category.GAMES,
            "org.dolphinemu" to S25Category.GAMES,
            "com.swordfish.lemuroid" to S25Category.GAMES,
            "com.sec.android.gallery3d" to S25Category.CREATIVITY,
            "com.sec.android.app.camera" to S25Category.CREATIVITY,
            "com.samsung.android.app.cameraassistant" to S25Category.CREATIVITY,
            "com.samsung.android.app.galaxyraw" to S25Category.CREATIVITY,
            "com.samsung.android.app.sketchbook" to S25Category.CREATIVITY,
            "com.samsung.android.imageenhancer" to S25Category.CREATIVITY,
            "com.sec.penup" to S25Category.CREATIVITY,
            "com.google.android.GoogleCamera" to S25Category.CREATIVITY,
            "com.android.camera2" to S25Category.CREATIVITY,
            "com.google.android.apps.photos" to S25Category.CREATIVITY,
            "com.canva" to S25Category.CREATIVITY,
            "com.figma" to S25Category.CREATIVITY,
            "com.lemon.lvoverseas" to S25Category.CREATIVITY,
            "com.google.android.youtube" to S25Category.ENTERTAINMENT,
            "com.google.android.apps.youtube" to S25Category.ENTERTAINMENT,
            "app.revanced.android.youtube" to S25Category.ENTERTAINMENT,
            "app.revanced.android.apps.youtube" to S25Category.ENTERTAINMENT,
            "com.stremio" to S25Category.ENTERTAINMENT,
            "com.google.android.apps.maps" to S25Category.TRAVEL,
            "com.google.earth" to S25Category.TRAVEL,
            "com.ubercab" to S25Category.TRAVEL,
            "com.careem" to S25Category.TRAVEL,
            "com.yandex.yango" to S25Category.TRAVEL,
            "sinet.startup.inDriver" to S25Category.TRAVEL,
            "com.sec.android.app.shealth" to S25Category.HEALTH,
            "com.samsung.android.wellbeing" to S25Category.HEALTH,
            "com.samsung.android.spay" to S25Category.FINANCE,
            "com.google.android.apps.walletnfcrel" to S25Category.FINANCE,
            "com.tradingview" to S25Category.FINANCE,
            "com.einnovation.temu" to S25Category.SHOPPING,
            "com.olx" to S25Category.SHOPPING,
            "com.mojang" to S25Category.GAMES,
            "com.activision" to S25Category.GAMES,
            "com.tencent.ig" to S25Category.GAMES,
            "com.playrix" to S25Category.GAMES,
            "com.android.vending" to S25Category.UTILITIES,
            "com.google.android.googlequicksearchbox" to S25Category.UTILITIES,
            "com.android.settings" to S25Category.UTILITIES,
            "org.fdroid" to S25Category.UTILITIES,
            "com.termux" to S25Category.UTILITIES,
            "com.x8bit.bitwarden" to S25Category.UTILITIES,
            "org.localsend" to S25Category.UTILITIES,
            "com.nordvpn" to S25Category.UTILITIES,
            "com.samsung.android.oneconnect" to S25Category.UTILITIES,
            "com.sec.android.app.sbrowser" to S25Category.UTILITIES,
            "com.samsung" to S25Category.UTILITIES,
            "com.sec" to S25Category.UTILITIES,
        )

        /** For apps in no list whose maker did not say what they are. */
        val Words = listOf(
            Regex("""\b(bank|banking|wallet|pay|payment|payments|finance|trading|broker|crypto|invest)|\w*pay\b|\w*bank\b""") to S25Category.FINANCE,
            Regex("""\b(games?|clash|puzzle|ludo|surfers?|racing|arcade|emulator)\b""") to S25Category.GAMES,
            Regex("""\b(shop|shopping|store|mart|food|kfc|pizza|restaurant|delivery)\b""") to S25Category.SHOPPING,
            Regex("""\b(news|feeder|reader|books?|quran|bible|dictionary|learn|school|university)\b""") to S25Category.READING,
            Regex("""\b(fitness|health|workout|doctor|clinic)\b""") to S25Category.HEALTH,
            Regex("""\b(music|video|movies?|podcast|radio|tv|player)\b""") to S25Category.ENTERTAINMENT,
            Regex("""\b(photos?|camera|design|draw|sketch|scan)\b""") to S25Category.CREATIVITY,
            Regex("""\b(maps?|taxi|ride|travel|flight|hotel|transit|wheels)\b""") to S25Category.TRAVEL,
            Regex("""\b(chat|messenger|social|mail)\b""") to S25Category.SOCIAL,
            Regex("""\b(vpn|authenticator|password|files?|manager|editor|terminal|telenor|telecom|tools?|light)\b""") to S25Category.UTILITIES,
        )
    }
}

/** What the drawer shows, one instance for each drawer. */
class S25LibraryItems(private val context: Context, private val changed: Runnable) {
    private val library = S25Library(context)
    private var groups: List<S25Group>? = null
    private var sorted: List<AppInfo>? = null

    /** The cards for [apps], or nothing while they are being sorted; [changed] then runs once they are. */
    fun of(apps: List<AppInfo>): List<AdapterItem> {
        if (apps != sorted) {
            sorted = apps.toList()
            refresh()
        }
        // Removed apps have to go at once, new ones can wait until they are sorted.
        val left = apps.toHashSet()
        return groups.orEmpty().mapNotNull { group -> group.apps.filter { it in left }.takeIf { it.isNotEmpty() }?.let { CardItem(group.copy(apps = it)) } }
    }

    /** Sorts them again, as which are used most changes without any app being installed. */
    fun refresh() {
        val apps = sorted ?: return
        UI_HELPER_EXECUTOR.execute {
            val new = library.sort(apps)
            MAIN_EXECUTOR.execute {
                if (sorted === apps && new != groups) { groups = new; changed.run() }
            }
        }
    }

    class SwitchItem : AdapterItem(VIEW_TYPE)

    class CardItem(val group: S25Group) : AdapterItem(CARD_TYPE) {
        override fun isSameAs(other: AdapterItem) = other is CardItem && other.group.category == group.category
        override fun isContentSame(other: AdapterItem) = other is CardItem && other.group.looksLike(group)
        override fun isCountedForAccessibility() = true
    }

    companion object {
        // Above those of LawnchairSearchAdapterProvider, which share the list.
        const val VIEW_TYPE = 1 shl 24
        const val CARD_TYPE = 1 shl 25
        @JvmStatic fun isSwitch(viewType: Int) = viewType == VIEW_TYPE
        @JvmStatic fun isCard(viewType: Int) = viewType == CARD_TYPE
    }
}

/** A group in the App Library: its three most used apps, and the others small in the fourth corner, which opens them all. */
class S25LibraryCard(context: Context) : FrameLayout(context) {
    private val activity = ActivityContext.lookupContext<BaseActivity>(context)
    private val density = resources.displayMetrics.density
    private val theme = S25Theme.of(context)
    private val profile = activity.deviceProfile.allAppsProfile
    private var group: S25Group? = null
    private val panel = FrameLayout(context).apply {
        clipChildren = false
        background = S25Card(theme.field, S25Style.PANEL_CORNER * density)
    }
    private val title = TextView(context).apply {
        setTextColor(theme.ink)
        textSize = S25Style.TITLE_TEXT
        typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
    }

    init {
        clipChildren = false
        clipToPadding = false
        val gap = (S25Style.EDGE / 2 * density).toInt()
        setPadding(gap, gap, gap, gap)
        addView(panel)
        addView(title)
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun show(new: S25Group, onLongClick: OnLongClickListener) {
        if (group?.looksLike(new) == true) return
        group = new
        val name = context.getString(new.category.label)
        title.text = name
        panel.removeAllViews()
        val large = if (new.apps.size <= LARGE + 1) new.apps else new.apps.take(LARGE)
        for (app in large) {
            val icon = activity.layoutInflater.inflate(R.layout.all_apps_icon, panel, false) as BubbleTextView
            icon.applyFromApplicationInfo(app)
            icon.setTextVisibility(false)
            icon.setPadding(0, 0, 0, 0)
            icon.compoundDrawablePadding = 0
            icon.setOnClickListener(activity.itemOnClickListener)
            icon.setOnLongClickListener(onLongClick)
            panel.addView(icon)
        }
        if (large.size == new.apps.size) return
        val info = FolderInfo().apply {
            title = name
            (new.apps.drop(LARGE) + large).forEach { add(it) }
        }
        panel.addView(FolderIcon.inflateFolderAndIcon(R.layout.all_apps_folder_icon, activity, panel, info).apply {
            setTextVisible(false)
            setPadding(0, 0, 0, 0)
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val side = width - paddingLeft - paddingRight
        panel.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY))
        title.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val slot = profile.iconSizePx
        for (i in 0 until panel.childCount) panel.getChildAt(i).measure(MeasureSpec.makeMeasureSpec(slot, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(slot, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, paddingTop + side + paddingTop + title.measuredHeight + paddingBottom)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val side = panel.measuredWidth
        panel.layout(paddingLeft, paddingTop, paddingLeft + side, paddingTop + side)
        title.layout(paddingLeft, panel.bottom + paddingTop, paddingLeft + side, panel.bottom + paddingTop + title.measuredHeight)
        val slot = profile.iconSizePx
        val gap = (side - 2 * slot) / 3
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until panel.childCount) {
            val column = if (rtl) 1 - i % 2 else i % 2
            val x = gap + column * (slot + gap)
            val y = gap + i / 2 * (slot + gap)
            panel.getChildAt(i).layout(x, y, x + slot, y + slot)
        }
    }

    companion object {
        const val LARGE = 3
    }
}
