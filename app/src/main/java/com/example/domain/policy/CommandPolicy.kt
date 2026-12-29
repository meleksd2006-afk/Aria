package com.example.domain.policy

import com.example.domain.model.Risk

/**
 * Classifies shell commands into READ_ONLY, MUTATING, or DESTRUCTIVE before execution.
 * Fixes the PDF bugs:
 * - setprop <key> <value> is MUTATING (previously both branches returned READ_ONLY).
 * - mount with arguments is MUTATING (only bare mount is READ_ONLY).
 * - Shell wrappers (sh -c, bash -c, ash -c, eval, xargs) are conservatively treated as at least
 *   MUTATING and their inner command string is scanned for destructive markers.
 * - Quote-aware segment splitting prevents semicolons inside quotes from breaking tokenization.
 * - Detects sed -i / find -delete / find -exec / rm -fr / dd of=/dev/.
 */
class CommandPolicy {

    private val readOnlyBins = setOf(
        "ls", "cat", "head", "tail", "wc", "pwd", "echo", "printf", "grep", "egrep",
        "fgrep", "stat", "file", "du", "df", "free", "uptime", "uname", "id",
        "whoami", "ps", "getprop", "logcat", "date", "which", "type", "readlink",
        "realpath", "md5sum", "sha1sum", "sha256sum", "cut", "tr", "sort", "uniq",
        "env", "printenv", "test", "true", "false", "sleep", "basename",
        "dirname", "seq", "jq", "getenforce", "pgrep", "pidof", "dmesg", "ss",
        "netstat", "ifconfig", "lsblk", "lsof", "vmstat", "lsusb", "lspci"
    )

    private val shellWrappers = setOf("sh", "bash", "ash", "dash", "zsh", "mksh")
    private val privilegePrefixes = setOf("sudo", "toybox", "busybox", "su", "command", "nohup")

    private val contextual = mapOf(
        "pm" to setOf("list", "path", "dump", "get-"),
        "am" to setOf("get-", "stack", "task"),
        "settings" to setOf("get", "list"),
        "cmd" to setOf("get", "list"),
        "svc" to setOf("get"),
        "wm" to setOf("get", "size", "density"),
        "dumpsys" to emptySet(),
        "service" to setOf("list", "check"),
        "iptables" to setOf("-L", "-S", "-t"),
        "ip" to setOf("addr", "a", "route", "r", "link", "neigh", "-s")
    )

    private val destructiveMarkers = listOf(
        "rm -rf", "rm -fr", "rm -r ", "rm -rf/", "rm -fr/",
        "mkfs", "wipe", "fastboot flash", "fastboot erase",
        "pm uninstall", "pm clear", "reboot", "shutdown", "poweroff", "format",
        "mount -o rw", "mount -o remount", "chmod 777 /", "chmod -r 777 /",
        ">/dev/block", "> /dev/block", "mv /system", "cp -r /system",
        "dd of=/dev/", ":(){ :|:& };:"
    )

    private val redirectionRegex = Regex("""(?<![0-9&])>>?(?!\s*/dev/null)(?!&)""")
    private val numberedWriteRedirectRegex = Regex("""(?<![0-9])1>>?(?!\s*/dev/null)(?!&)""")
    private val findMutateRegex = Regex("""\s-(delete|exec|execdir|ok|okdir)\b""")

    fun classify(command: String): Risk = classifyInternal(command, depth = 0)

    private fun classifyInternal(command: String, depth: Int): Risk {
        if (depth > 3) return Risk.MUTATING
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return Risk.READ_ONLY

        val lower = trimmed.lowercase().replace(Regex("\\s+"), " ")
        if (destructiveMarkers.any { lower.contains(it) }) return Risk.DESTRUCTIVE
        if (lower.contains("dd ") && lower.contains("if=") && lower.contains("of=")) {
            return if (lower.contains("of=/dev/")) Risk.DESTRUCTIVE else Risk.MUTATING
        }
        if (lower.contains("rm ") && (lower.contains(" -r") || lower.contains(" -fr") || lower.contains(" -rf"))) {
            return Risk.DESTRUCTIVE
        }

        val segments = splitSegmentsQuoteAware(trimmed)
        if (segments.isEmpty()) return Risk.MUTATING

        var risk = Risk.READ_ONLY
        for (segment in segments) {
            val segRisk = classifySegment(segment, depth)
            if (segRisk.ordinal > risk.ordinal) risk = segRisk
            if (risk == Risk.DESTRUCTIVE) break
        }
        return risk
    }

    private fun classifySegment(segment: String, depth: Int): Risk {
        if (redirectionRegex.containsMatchIn(segment) ||
            numberedWriteRedirectRegex.containsMatchIn(segment)
        ) {
            return Risk.MUTATING
        }
        if (segment.contains("<<")) return Risk.MUTATING

        val tokens = tokenizeQuoteAware(segment)
        if (tokens.isEmpty()) return Risk.READ_ONLY

        var i = 0
        while (i < tokens.size && tokens[i] in privilegePrefixes) {
            if (tokens[i] == "su" && i + 1 < tokens.size && tokens[i + 1] == "-c") {
                val inner = tokens.drop(i + 2).joinToString(" ")
                val innerRisk = classifyInternal(inner, depth + 1)
                return maxRisk(Risk.MUTATING, innerRisk)
            }
            i++
        }
        if (i >= tokens.size) return Risk.MUTATING

        val bin = tokens[i].substringAfterLast('/')
        val args = tokens.drop(i + 1)
        val sub = args.firstOrNull()

        // Shell wrappers (sh -c "...") can hide arbitrary commands — classify conservatively.
        if (bin in shellWrappers) {
            val cIdx = args.indexOfFirst { it == "-c" || it == "-lc" }
            if (cIdx != -1 && cIdx + 1 < args.size) {
                val innerRisk = classifyInternal(args[cIdx + 1], depth + 1)
                return maxRisk(Risk.MUTATING, innerRisk)
            }
            return Risk.MUTATING
        }

        if (bin == "eval" || bin == "exec" || bin == "xargs") {
            val innerRisk = classifyInternal(args.joinToString(" "), depth + 1)
            return maxRisk(Risk.MUTATING, innerRisk)
        }

        if (bin == "setprop") {
            return if (args.size >= 2) Risk.MUTATING else Risk.READ_ONLY
        }

        if (bin == "mount") {
            return if (args.isEmpty()) Risk.READ_ONLY else Risk.MUTATING
        }

        if (bin == "sed" || bin == "awk") {
            val hasInPlace = args.any { it == "-i" || it.startsWith("-i") || it == "--in-place" }
            return if (hasInPlace) Risk.MUTATING else Risk.READ_ONLY
        }

        if (bin == "find") {
            return if (findMutateRegex.containsMatchIn(" " + args.joinToString(" "))) {
                Risk.MUTATING
            } else {
                Risk.READ_ONLY
            }
        }

        if (bin == "ip" && sub == "route" && args.any { it in setOf("add", "del", "delete", "change", "replace", "flush") }) {
            return Risk.MUTATING
        }

        if (bin in readOnlyBins) return Risk.READ_ONLY

        val allowedSubs = contextual[bin]
        if (allowedSubs != null) {
            if (allowedSubs.isEmpty()) return Risk.READ_ONLY
            if (sub != null && allowedSubs.any { sub.startsWith(it) }) return Risk.READ_ONLY
            return Risk.MUTATING
        }

        return Risk.MUTATING
    }

    private fun maxRisk(a: Risk, b: Risk): Risk = if (a.ordinal >= b.ordinal) a else b

    private fun splitSegmentsQuoteAware(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                current.append(c)
                escaped = false
                i++
                continue
            }
            if (c == '\\' && !inSingle) {
                current.append(c)
                escaped = true
                i++
                continue
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle
                current.append(c)
                i++
                continue
            }
            if (c == '"' && !inSingle) {
                inDouble = !inDouble
                current.append(c)
                i++
                continue
            }
            if (!inSingle && !inDouble) {
                val two = if (i + 1 < input.length) input.substring(i, i + 2) else ""
                if (two == "&&" || two == "||") {
                    val seg = current.toString().trim()
                    if (seg.isNotEmpty()) result += seg
                    current.clear()
                    i += 2
                    continue
                }
                if (c == ';' || c == '|' || c == '\n') {
                    val seg = current.toString().trim()
                    if (seg.isNotEmpty()) result += seg
                    current.clear()
                    i++
                    continue
                }
            }
            current.append(c)
            i++
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) result += tail
        return result
    }

    private fun tokenizeQuoteAware(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (c in input) {
            if (escaped) {
                current.append(c)
                escaped = false
                continue
            }
            if (c == '\\' && !inSingle) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle
                continue
            }
            if (c == '"' && !inSingle) {
                inDouble = !inDouble
                continue
            }
            if (c.isWhitespace() && !inSingle && !inDouble) {
                if (current.isNotEmpty()) {
                    tokens += current.toString()
                    current.clear()
                }
            } else {
                current.append(c)
            }
        }
        if (current.isNotEmpty()) tokens += current.toString()
        return tokens
    }
}
