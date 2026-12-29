package com.example.domain.tool.tools

import com.example.data.memory.MemoryStore
import com.example.domain.model.ApprovalSpec
import com.example.domain.model.MemoryFile
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import com.example.domain.tool.AgentTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

class MemoryTools(private val memory: MemoryStore) {

    fun all(): List<AgentTool> = listOf(WriteNote(), ReadMemory())

    inner class WriteNote : AgentTool {
        override val spec = ToolSpec(
            name = "memory_append",
            description = "يضيف سطرًا إلى الذاكرة النصية. USER.md لحقائق المستخدم و AGENT.md لملاحظات الوكيل.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "file": { "type": "string", "enum": ["USER.md", "AGENT.md"] },
                    "text": { "type": "string" }
                  },
                  "required": ["file", "text"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject): ApprovalSpec? = null

        override suspend fun run(args: JsonObject): ToolResult {
            val file = args["file"]?.jsonPrimitive?.contentOrNull ?: "AGENT.md"
            val text = args["text"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return ToolResult("missing or empty 'text'", false)
            val target = if (file == "USER.md") MemoryFile.USER else MemoryFile.AGENT
            memory.append(target, text)
            return ToolResult("أُضيف إلى ${target.fileName}", true)
        }
    }

    inner class ReadMemory : AgentTool {
        override val spec = ToolSpec(
            name = "memory_read",
            description = "يقرأ محتوى ملف ذاكرة كاملًا.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "file": { "type": "string", "enum": ["USER.md", "AGENT.md"] }
                  },
                  "required": ["file"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject): ApprovalSpec? = null

        override suspend fun run(args: JsonObject): ToolResult {
            val file = args["file"]?.jsonPrimitive?.contentOrNull ?: "AGENT.md"
            val target = if (file == "USER.md") MemoryFile.USER else MemoryFile.AGENT
            return ToolResult(memory.read(target).ifBlank { "(فارغ)" }, true)
        }
    }
}
