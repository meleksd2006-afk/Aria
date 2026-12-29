package com.example.domain.tool.tools

import com.example.accessibility.AccessibilityBridge
import com.example.domain.model.ApprovalSpec
import com.example.domain.model.Risk
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import com.example.domain.tool.AgentTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

class ScreenTools(
    private val screen: AccessibilityBridge,
    private val autoApproveUi: () -> Boolean
) {
    fun all(): List<AgentTool> = listOf(
        Snapshot(),
        Tap(),
        SetText(),
        Scroll(),
        Global()
    )

    private fun gate(spec: ApprovalSpec): ApprovalSpec? =
        if (autoApproveUi()) null else spec

    inner class Snapshot : AgentTool {
        override val spec = ToolSpec(
            name = "screen_snapshot",
            description = "يقرأ الشجرة الحالية لعناصر الشاشة ويعيد قائمة مرقّمة. استخدمه دائمًا قبل النقر.",
            parameters = """{"type":"object","properties":{}}"""
        )

        override fun approval(args: JsonObject): ApprovalSpec? = null

        override suspend fun run(args: JsonObject): ToolResult {
            if (!screen.isConnected.value) {
                return ToolResult("خدمة إمكانية الوصول غير مفعّلة", false)
            }
            val snap = screen.snapshot()
                ?: return ToolResult("لا توجد نافذة نشطة حاليًا", false)
            return ToolResult(snap.render(), true)
        }
    }

    inner class Tap : AgentTool {
        override val spec = ToolSpec(
            name = "screen_tap",
            description = "ينقر العنصر ذو الرقم المعطى من آخر screen_snapshot.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "index": { "type": "integer", "description": "رقم العنصر" }
                  },
                  "required": ["index"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject): ApprovalSpec? {
            val idx = args["index"]?.jsonPrimitive?.intOrNull?.toString() ?: "?"
            return gate(ApprovalSpec("نقر على عنصر", "index=$idx", Risk.MUTATING))
        }

        override suspend fun run(args: JsonObject): ToolResult {
            if (!screen.isConnected.value) {
                return ToolResult("خدمة إمكانية الوصول غير مفعّلة", false)
            }
            val index = args["index"]?.jsonPrimitive?.intOrNull
                ?: return ToolResult("missing 'index'", false)
            val ok = screen.tap(index)
            return ToolResult(
                if (ok) "تم النقر على [$index]" else "فشل النقر على [$index] — أعد التقاط screen_snapshot وحاول مجددًا",
                ok
            )
        }
    }

    inner class SetText : AgentTool {
        override val spec = ToolSpec(
            name = "screen_set_text",
            description = "يكتب نصًا داخل حقل نصي بعد النقر عليه أو تحديد رقمه من screen_snapshot.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "index": { "type": "integer" },
                    "text": { "type": "string" }
                  },
                  "required": ["index", "text"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject): ApprovalSpec {
            val idx = args["index"]?.jsonPrimitive?.intOrNull?.toString() ?: "?"
            val text = args["text"]?.jsonPrimitive?.contentOrNull ?: ""
            return ApprovalSpec(
                title = "كتابة نص في الحقل",
                detail = "index=$idx -> \"$text\"",
                risk = Risk.MUTATING
            )
        }

        override suspend fun run(args: JsonObject): ToolResult {
            if (!screen.isConnected.value) {
                return ToolResult("خدمة إمكانية الوصول غير مفعّلة", false)
            }
            val index = args["index"]?.jsonPrimitive?.intOrNull
                ?: return ToolResult("missing 'index'", false)
            val text = args["text"]?.jsonPrimitive?.contentOrNull
                ?: return ToolResult("missing 'text'", false)
            val ok = screen.setText(index, text)
            return ToolResult(if (ok) "تم إدخال النص" else "فشل إدخال النص في [$index]", ok)
        }
    }

    inner class Scroll : AgentTool {
        override val spec = ToolSpec(
            name = "screen_scroll",
            description = "يمرر الشاشة للأمام أو للخلف.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "direction": { "type": "string", "enum": ["forward", "backward"] }
                  },
                  "required": ["direction"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject): ApprovalSpec? = gate(
            ApprovalSpec(
                title = "تمرير الشاشة",
                detail = args["direction"]?.jsonPrimitive?.contentOrNull ?: "forward",
                risk = Risk.READ_ONLY
            )
        )

        override suspend fun run(args: JsonObject): ToolResult {
            if (!screen.isConnected.value) {
                return ToolResult("خدمة إمكانية الوصول غير مفعّلة", false)
            }
            val forward = args["direction"]?.jsonPrimitive?.contentOrNull != "backward"
            val ok = screen.scroll(forward)
            return ToolResult(if (ok) "تم التمرير" else "فشل التمرير", ok)
        }
    }

    inner class Global : AgentTool {
        override val spec = ToolSpec(
            name = "screen_global",
            description = "إجراء عام: back, home, recents, notifications.",
            parameters = """
                {
                  "type": "object",
                  "properties": {
                    "action": { "type": "string", "enum": ["back", "home", "recents", "notifications"] }
                  },
                  "required": ["action"]
                }
            """.trimIndent()
        )

        override fun approval(args: JsonObject) = ApprovalSpec(
            title = "إجراء عام",
            detail = args["action"]?.jsonPrimitive?.contentOrNull ?: "back",
            risk = Risk.MUTATING
        )

        override suspend fun run(args: JsonObject): ToolResult {
            if (!screen.isConnected.value) {
                return ToolResult("خدمة إمكانية الوصول غير مفعّلة", false)
            }
            val action = args["action"]?.jsonPrimitive?.contentOrNull
                ?: return ToolResult("missing 'action'", false)
            val ok = screen.global(action)
            return ToolResult(if (ok) "تم: $action" else "فشل: $action", ok)
        }
    }
}
