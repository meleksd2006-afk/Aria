package com.example.domain.tool.tools

import com.example.domain.model.ApprovalSpec
import com.example.domain.model.Risk
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import com.example.domain.policy.CommandPolicy
import com.example.domain.tool.AgentTool
import com.example.root.RootShell
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

class ShellExecTool(
    private val root: RootShell,
    private val policy: CommandPolicy,
    private val autoApproveReadOnly: () -> Boolean
) : AgentTool {

    override val spec = ToolSpec(
        name = "shell_exec",
        description = "تنفيذ أمر shell على الجهاز بصلاحيات root. يعيد stdout و stderr ورمز الخروج. استخدم أوامر قرائية للاستكشاف (getprop, dumpsys, pm list packages, ls) وأوامر تعديل فقط عند الحاجة. لا تستخدم أوامر تفاعلية.",
        parameters = """
            {
              "type": "object",
              "properties": {
                "command": { "type": "string", "description": "الأمر الكامل المراد تنفيذه" },
                "timeout_sec": { "type": "integer", "minimum": 1, "maximum": 120, "default": 30 }
              },
              "required": ["command"]
            }
        """.trimIndent()
    )

    override fun approval(args: JsonObject): ApprovalSpec? {
        val command = args["command"]?.jsonPrimitive?.contentOrNull?.trim()
        if (command.isNullOrEmpty()) return null
        val risk = policy.classify(command)
        if (risk == Risk.READ_ONLY && autoApproveReadOnly()) return null
        return ApprovalSpec(
            title = when (risk) {
                Risk.READ_ONLY -> "أمر قرائي"
                Risk.MUTATING -> "أمر تعديل"
                Risk.DESTRUCTIVE -> "أمر خطير"
            },
            detail = command,
            risk = risk
        )
    }

    override suspend fun run(args: JsonObject): ToolResult {
        val command = args["command"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return ToolResult("missing or empty 'command'", false)
        val timeout = args["timeout_sec"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 120) ?: 30
        val outcome = root.exec(command, timeout.toLong())
        val body = buildString {
            if (outcome.out.isNotBlank()) appendLine("stdout:\n${outcome.out.trimEnd()}")
            if (outcome.err.isNotBlank()) appendLine("stderr:\n${outcome.err.trimEnd()}")
            if (outcome.out.isBlank() && outcome.err.isBlank()) appendLine("(no output)")
            appendLine("exit=${outcome.code} success=${outcome.ok}")
        }
        return ToolResult(body.trim(), outcome.ok)
    }
}
