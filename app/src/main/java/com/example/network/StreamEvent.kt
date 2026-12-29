package com.example.network

sealed interface StreamEvent {
    data class Text(val chunk: String) : StreamEvent
    data class ToolCallStart(val index: Int, val id: String, val name: String) : StreamEvent
    data class ToolCallArgs(val index: Int, val chunk: String) : StreamEvent
    data object Done : StreamEvent
    data class Failure(val message: String) : StreamEvent
}
