package com.example.domain.tool

import com.example.domain.model.ToolSpec
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Holds local built-in tools plus dynamically synced remote MCP tools.
 */
class ToolRegistry(localTools: List<AgentTool>) {
    private val localOrdered = localTools.toList()
    private val remoteOrdered = CopyOnWriteArrayList<AgentTool>()

    @Synchronized
    fun replaceRemoteTools(tools: List<AgentTool>) {
        remoteOrdered.clear()
        val localNames = localOrdered.mapTo(HashSet()) { it.spec.name }
        remoteOrdered.addAll(tools.filter { it.spec.name !in localNames })
    }

    @Synchronized
    fun clearRemoteTools() {
        remoteOrdered.clear()
    }

    fun remoteCount(): Int = remoteOrdered.size

    fun specs(includeRemote: Boolean = true): List<ToolSpec> {
        val base = localOrdered.map { it.spec }
        return if (includeRemote) base + remoteOrdered.map { it.spec } else base
    }

    fun get(name: String, includeRemote: Boolean = true): AgentTool? {
        localOrdered.firstOrNull { it.spec.name == name }?.let { return it }
        return if (includeRemote) remoteOrdered.firstOrNull { it.spec.name == name } else null
    }

    fun names(includeRemote: Boolean = true): Set<String> {
        return specs(includeRemote).mapTo(LinkedHashSet()) { it.name }
    }
}
