package com.example.root

import android.content.Context
import com.example.BuildConfig
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class ShellOutcome(val ok: Boolean, val out: String, val err: String, val code: Int)

enum class RootStatus { UNKNOWN, GRANTED, DENIED }

class RootShell(@Suppress("unused") private val context: Context) {

    private val _status = MutableStateFlow(RootStatus.UNKNOWN)
    val status: StateFlow<RootStatus> = _status.asStateFlow()

    suspend fun probe(): RootStatus = withContext(Dispatchers.IO) {
        _status.value = RootStatus.UNKNOWN
        val result = runCatching {
            val shell = Shell.getShell()
            if (shell.isRoot && Shell.isAppGrantedRoot() == true) {
                RootStatus.GRANTED
            } else {
                RootStatus.DENIED
            }
        }.getOrDefault(RootStatus.DENIED)
        _status.value = result
        result
    }

    suspend fun exec(command: String, timeoutSec: Long = 30): ShellOutcome =
        withContext(Dispatchers.IO) {
            val shell = runCatching { Shell.getShell() }.getOrElse {
                return@withContext ShellOutcome(false, "", "root shell unavailable: ${it.message}", -1)
            }
            if (!shell.isRoot) {
                _status.value = RootStatus.DENIED
                return@withContext ShellOutcome(false, "", "صلاحية root غير متاحة على هذا الجهاز", -1)
            }
            try {
                val safeTimeout = timeoutSec.coerceIn(1, 120)
                val res = withTimeoutOrNull(safeTimeout * 1000L) {
                    suspendCancellableCoroutine<Shell.Result> { cont ->
                        shell.newJob()
                            .add(command)
                            .submit { result ->
                                if (cont.isActive) cont.resume(result)
                            }
                    }
                }
                if (res == null) {
                    ShellOutcome(false, "", "انتهت مهلة تنفيذ الأمر (${safeTimeout}s)", -1)
                } else {
                    ShellOutcome(
                        ok = res.isSuccess,
                        out = res.out.joinToString("\n"),
                        err = res.err.joinToString("\n"),
                        code = res.code
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ShellOutcome(false, "", "exec failed: ${e.message}", -1)
            }
        }

    companion object {
        fun init() {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(20)
            )
        }
    }
}
