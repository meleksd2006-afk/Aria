package com.example.domain.tool

import com.example.domain.model.ApprovalSpec
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import kotlinx.serialization.json.JsonObject

interface AgentTool {
    val spec: ToolSpec

    /** Return null to execute without prompting the user. */
    fun approval(args: JsonObject): ApprovalSpec?

    suspend fun run(args: JsonObject): ToolResult
}
