package com.milangtoth.rackwarden.domain.model

import com.milangtoth.rackwarden.util.ServiceType
import kotlinx.serialization.Serializable
import java.util.UUID

/** The tabs that show widgets. */
enum class WidgetTab {
    HOME,
    SERVARR;

    val serviceTypes: List<ServiceType>
        get() = ServiceType.entries.filter { it != ServiceType.UNKNOWN && tabFor(it) == this }

    companion object {
        fun tabFor(type: ServiceType): WidgetTab = if (type.isArrStack) SERVARR else HOME
    }
}

/** Only one size exists so far. Sizes a later version adds are read as small. */
enum class WidgetSize(val key: String) {
    SMALL("small");

    companion object {
        fun from(key: String?): WidgetSize = entries.firstOrNull { it.key == key } ?: SMALL
    }
}

/** One service instance placed on a tab. */
@Serializable
data class Widget(
    val id: String = UUID.randomUUID().toString(),
    val instanceId: String,
    // Kept as text so sizes from later versions still load.
    val size: String = WidgetSize.SMALL.key
) {
    val widgetSize: WidgetSize get() = WidgetSize.from(size)
}

/** The widgets on each tab, in order. Removing a widget never deletes its service. */
@Serializable
data class WidgetLayout(
    val home: List<Widget> = emptyList(),
    val servarr: List<Widget> = emptyList()
) {
    operator fun get(tab: WidgetTab): List<Widget> = if (tab == WidgetTab.HOME) home else servarr

    private fun with(tab: WidgetTab, widgets: List<Widget>): WidgetLayout =
        if (tab == WidgetTab.HOME) copy(home = widgets) else copy(servarr = widgets)

    fun contains(instanceId: String, tab: WidgetTab): Boolean = get(tab).any { it.instanceId == instanceId }

    /** Adds the instance at the end of the tab, unless it is already there. */
    fun append(instanceId: String, tab: WidgetTab): WidgetLayout =
        if (contains(instanceId, tab)) this else with(tab, get(tab) + Widget(instanceId = instanceId))

    fun remove(widgetId: String, tab: WidgetTab): WidgetLayout = with(tab, get(tab).filterNot { it.id == widgetId })

    /** Moves a widget to the place another widget had, as when dragging it there. */
    fun move(widgetId: String, toIndex: Int, tab: WidgetTab): WidgetLayout {
        val widgets = get(tab).toMutableList()
        val from = widgets.indexOfFirst { it.id == widgetId }
        if (from < 0) return this
        val target = toIndex.coerceIn(0, widgets.lastIndex)
        if (from == target) return this
        widgets.add(target, widgets.removeAt(from))
        return with(tab, widgets)
    }

    /** One step earlier (negative) or later (positive), for screen reader actions. */
    fun moveBy(widgetId: String, offset: Int, tab: WidgetTab): WidgetLayout {
        val from = get(tab).indexOfFirst { it.id == widgetId }
        return if (from < 0) this else move(widgetId, from + offset, tab)
    }

    /** Drops widgets whose service was deleted. */
    fun prune(instanceIds: Set<String>): WidgetLayout = WidgetLayout(
        home = home.filter { it.instanceId in instanceIds },
        servarr = servarr.filter { it.instanceId in instanceIds }
    )

    companion object {
        /**
         * The layout for someone updating from 2.0.0: what their tabs showed, minus the cards for
         * services they had not set up. New installs have no instances, so they start empty.
         */
        fun migrated(
            order: List<ServiceType>,
            hidden: Set<ServiceType>,
            instancesOfType: (ServiceType) -> List<String>
        ): WidgetLayout {
            val fullOrder = (order + ServiceType.entries).filter { it != ServiceType.UNKNOWN }.distinct()
            var layout = WidgetLayout()
            for (type in fullOrder) {
                if (type in hidden) continue
                instancesOfType(type).forEach { layout = layout.append(it, WidgetTab.tabFor(type)) }
            }
            return layout
        }
    }
}
