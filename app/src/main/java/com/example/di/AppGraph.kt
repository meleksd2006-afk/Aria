package com.example.di

import android.content.Context
import com.example.accessibility.AccessibilityBridge
import com.example.data.chat.ChatRepository
import com.example.data.memory.MemoryStore
import com.example.data.prefs.SettingsStore
import com.example.domain.policy.ApprovalGate
import com.example.domain.policy.CommandPolicy
import com.example.domain.tool.ToolRegistry
import com.example.domain.tool.tools.McpTool
import com.example.domain.tool.tools.MemoryTools
import com.example.domain.tool.tools.ScreenTools
import com.example.domain.tool.tools.ShellExecTool
import com.example.network.McpClient
import com.example.network.OpenAiClient
import com.example.root.RootShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Lightweight manual dependency container.
 * Fixes PDF compile error by calling `.all()` on ScreenTools and MemoryTools,
 * and wires MCP tool discovery directly into ToolRegistry.
 */
class AppGraph private constructor(context: Context) {

    val settings = SettingsStore(context)
    val memory = MemoryStore(File(context.filesDir, "memory").apply { mkdirs() })
    val chat = ChatRepository(File(context.filesDir, "chat").apply { mkdirs() })
    val gate = ApprovalGate()
    val policy = CommandPolicy()
    val root = RootShell(context.applicationContext)
    val screen = AccessibilityBridge(context.applicationContext)
    val api = OpenAiClient(settings)
    val mcp = McpClient(settings)

    private val _mcpToolCount = MutableStateFlow(0)
    val mcpToolCount: StateFlow<Int> = _mcpToolCount.asStateFlow()

    val tools = ToolRegistry(
        buildList {
            add(ShellExecTool(root, policy) { settings.autoApproveReadOnly.value })
            addAll(ScreenTools(screen) { settings.autoApproveUi.value }.all())
            addAll(MemoryTools(memory).all())
        }
    )

    suspend fun syncMcpTools(): Result<Int> {
        if (!settings.mcpEnabled.value) {
            tools.clearRemoteTools()
            _mcpToolCount.value = 0
            return Result.success(0)
        }
        return mcp.discoverAllTools().map { discovered ->
            val wrapped = discovered.map { item ->
                McpTool(
                    serverName = item.serverName,
                    remoteName = item.remoteName,
                    spec = item.spec,
                    client = mcp
                )
            }
            tools.replaceRemoteTools(wrapped)
            _mcpToolCount.value = tools.remoteCount()
            tools.remoteCount()
        }
    }

    companion object {
        @Volatile
        private var instance: AppGraph? = null

        fun install(context: Context) {
            if (instance == null) {
                synchronized(this) {
                    if (instance == null) {
                        instance = AppGraph(context.applicationContext)
                    }
                }
            }
        }

        fun get(): AppGraph = instance ?: error("AppGraph not installed")
    }
}
