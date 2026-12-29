package com.example.domain.tool.tools

import com.example.domain.model.ApprovalSpec
import com.example.domain.model.Risk
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import com.example.domain.tool.AgentTool
import com.example.network.McpClient
import kotlinx.serialization.json.JsonObject

/**
 * Wraps a remote MCP tool as a local AgentTool behind the ApprovalGate.
 */
class McpTool(
    private val serverName: String,
    private val remoteName: String,
    override val spec: ToolSpec,
    private val client: McpClient
) : AgentTool {

    override fun approval(args: JsonObject) = ApprovalSpec(
        title = "أداة MCP: $remoteName",
        detail = "الخادم: $serverName",
        risk = Risk.MUTATING,
        preview = args.toString()
    )

    override suspend fun run(args: JsonObject): ToolResult {
        val result = client.callTool(serverName, remoteName, args)
        return ToolResult(result.content, result.ok)
    }
}
