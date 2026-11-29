package com.milangtoth.rackwarden.domain.model

import com.milangtoth.rackwarden.util.ServiceType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    private val instances = mapOf(
        ServiceType.BESZEL to listOf("beszel-a", "beszel-b"),
        ServiceType.DOCKGE to listOf("dockge"),
        ServiceType.RADARR to listOf("radarr")
    )

    private fun migrate(order: List<ServiceType>, hidden: Set<ServiceType> = emptySet()) =
        WidgetLayout.migrated(order, hidden) { instances[it].orEmpty() }

    @Test
    fun `updating keeps the visible connected services in order`() {
        val layout = migrate(listOf(ServiceType.DOCKGE, ServiceType.RADARR, ServiceType.BESZEL))
        assertEquals(listOf("dockge", "beszel-a", "beszel-b"), layout[WidgetTab.HOME].map { it.instanceId })
        assertEquals(listOf("radarr"), layout[WidgetTab.SERVARR].map { it.instanceId })
    }

    @Test
    fun `hidden services stay hidden and missing ones still appear`() {
        assertEquals(
            listOf("dockge"),
            migrate(listOf(ServiceType.DOCKGE), setOf(ServiceType.BESZEL))[WidgetTab.HOME].map { it.instanceId }
        )
        assertEquals(
            listOf("beszel-a", "beszel-b", "dockge"),
            migrate(listOf(ServiceType.BESZEL))[WidgetTab.HOME].map { it.instanceId }
        )
    }

    @Test
    fun `new installs start empty`() {
        val layout = WidgetLayout.migrated(emptyList(), emptySet()) { emptyList() }
        assertTrue(layout.home.isEmpty() && layout.servarr.isEmpty())
    }

    @Test
    fun `an instance is only added once per tab`() {
        val layout = WidgetLayout().append("dockge", WidgetTab.HOME).append("dockge", WidgetTab.HOME)
        assertEquals(1, layout.home.size)
    }

    @Test
    fun `moving and removing`() {
        var layout = WidgetLayout()
        listOf("a", "b", "c").forEach { layout = layout.append(it, WidgetTab.HOME) }
        val last = layout.home.last().id
        layout = layout.move(last, 0, WidgetTab.HOME)
        assertEquals(listOf("c", "a", "b"), layout.home.map { it.instanceId })
        layout = layout.moveBy(last, 1, WidgetTab.HOME)
        assertEquals(listOf("a", "c", "b"), layout.home.map { it.instanceId })
        layout = layout.move(last, 99, WidgetTab.HOME)
        assertEquals(listOf("a", "b", "c"), layout.home.map { it.instanceId })
        layout = layout.remove(last, WidgetTab.HOME)
        assertEquals(listOf("a", "b"), layout.home.map { it.instanceId })
    }

    @Test
    fun `deleted services lose their widgets`() {
        val layout = WidgetLayout().append("dockge", WidgetTab.HOME).append("radarr", WidgetTab.SERVARR)
            .prune(setOf("radarr"))
        assertTrue(layout.home.isEmpty())
        assertEquals(1, layout.servarr.size)
    }

    @Test
    fun `layouts from later versions still load`() {
        val layout = Json { ignoreUnknownKeys = true }.decodeFromString(
            WidgetLayout.serializer(),
            """{"home":[{"id":"w","instanceId":"dockge","size":"wide","pinned":true}]}"""
        )
        assertEquals(WidgetSize.SMALL, layout.home.single().widgetSize)
        assertTrue(layout.servarr.isEmpty())
    }
}
