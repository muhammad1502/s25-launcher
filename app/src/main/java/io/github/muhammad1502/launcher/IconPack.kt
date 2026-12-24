package io.github.muhammad1502.launcher

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/** An installed icon pack, as launchers have known them since ADW: an app that lists a picture for each activity. */
class IconPack(val name: String, private val resources: Resources, private val pictures: Map<String, String>) {
    /** The pack's picture for an [activity], written "package/class", or null when it has none. */
    @Suppress("DiscouragedApi") // packs name their pictures, so there is no other way
    fun icon(activity: String): Drawable? = pictures[activity]?.let { picture ->
        runCatching { resources.getIdentifier(picture, "drawable", name).takeIf { it != 0 }?.let { resources.getDrawable(it, null) } }.getOrNull()
    }
}

/** The packs on this phone, by package, with the names they give themselves. */
fun iconPacks(context: Context): Map<String, String> =
    context.packageManager.queryIntentActivities(Intent("org.adw.launcher.THEMES"), 0)
        .associate { it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(context.packageManager).toString() }

/** Slow. Null when the pack is gone or cannot be read, so that the icons fall back to the usual ones. */
fun loadIconPack(context: Context, name: String): IconPack? = runCatching {
    val resources = context.packageManager.getResourcesForApplication(name)
    @Suppress("DiscouragedApi") val xml = resources.getIdentifier("appfilter", "xml", name)
    val pictures = if (xml != 0) resources.getXml(xml).use(::readFilter)
    else resources.assets.open("appfilter.xml").use { readFilter(Xml.newPullParser().apply { setInput(it, null) }) }
    IconPack(name, resources, pictures)
}.getOrNull()

private fun readFilter(xml: XmlPullParser): Map<String, String> = buildMap {
    while (xml.next() != XmlPullParser.END_DOCUMENT) {
        if (xml.eventType != XmlPullParser.START_TAG || xml.name != "item") continue
        val activity = xml.getAttributeValue(null, "component")?.let(::activityIn) ?: continue
        put(activity, xml.getAttributeValue(null, "drawable") ?: continue)
    }
}

/** "ComponentInfo{a.b/.Main}" as "a.b/a.b.Main". Null for the wildcards some packs have. */
fun activityIn(component: String): String? {
    val (app, name) = component.substringAfter('{', "").substringBefore('}', "").split('/').takeIf { it.size == 2 && it.none(String::isBlank) } ?: return null
    return "$app/${if (name.startsWith('.')) app + name else name}"
}
