package com.example.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.di.AppGraph
import com.example.domain.model.McpServerConfig
import com.example.root.RootStatus
import com.example.ui.theme.AriaThemeTokens
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val graph = remember { AppGraph.get() }
    val settings = graph.settings
    val gate = graph.gate
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val baseUrl by settings.baseUrl.collectAsStateWithLifecycle()
    val apiKey by settings.apiKey.collectAsStateWithLifecycle()
    val model by settings.model.collectAsStateWithLifecycle()
    val maxIter by settings.maxIterations.collectAsStateWithLifecycle()
    val autoRead by settings.autoApproveReadOnly.collectAsStateWithLifecycle()
    val autoUi by settings.autoApproveUi.collectAsStateWithLifecycle()
    val mcpEnabled by settings.mcpEnabled.collectAsStateWithLifecycle()
    val mcpServers by settings.mcpServers.collectAsStateWithLifecycle()
    val mcpToolCount by graph.mcpToolCount.collectAsStateWithLifecycle()
    val alwaysApproved by gate.alwaysApproved.collectAsStateWithLifecycle()
    val rootStatus by graph.root.status.collectAsStateWithLifecycle()

    var showApiKey by remember { mutableStateOf(false) }
    var maxIterText by remember(maxIter) { mutableStateOf(maxIter.toString()) }
    var newServerName by remember { mutableStateOf("") }
    var newServerUrl by remember { mutableStateOf("") }
    var syncingMcp by remember { mutableStateOf(false) }

    val invalidMcpMsg = stringResource(R.string.settings_mcp_invalid)
    val resetDoneMsg = stringResource(R.string.settings_reset_done)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(stringResource(R.string.settings_section_api))

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { settings.setBaseUrl(it) },
                    label = { Text(stringResource(R.string.settings_base_url)) },
                    supportingText = { Text(stringResource(R.string.settings_base_url_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("base_url_input")
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { settings.setApiKey(it) },
                    label = { Text(stringResource(R.string.settings_api_key)) },
                    supportingText = { Text(stringResource(R.string.settings_api_key_hint)) },
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_password)
                            )
                        }
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input")
                )

                OutlinedTextField(
                    value = model,
                    onValueChange = { settings.setModel(it) },
                    label = { Text(stringResource(R.string.settings_model)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("model_input")
                )
            }

            OutlinedTextField(
                value = maxIterText,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(2)
                    maxIterText = digits
                    digits.toIntOrNull()?.let { v -> settings.setMaxIterations(v) }
                },
                label = { Text(stringResource(R.string.settings_max_iter)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("max_iterations_input")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader(stringResource(R.string.settings_section_policy))

            ToggleRow(
                label = stringResource(R.string.settings_auto_read),
                checked = autoRead,
                testTag = "auto_read_switch",
                onChange = { settings.setAutoApproveReadOnly(it) }
            )
            ToggleRow(
                label = stringResource(R.string.settings_auto_ui),
                checked = autoUi,
                testTag = "auto_ui_switch",
                onChange = { settings.setAutoApproveUi(it) }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.settings_always_count, alwaysApproved.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        gate.resetAlways()
                        scope.launch { snackbarHostState.showSnackbar(resetDoneMsg) }
                    },
                    enabled = alwaysApproved.isNotEmpty(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reset_always_button")
                ) {
                    Text(stringResource(R.string.action_reset_always))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader(stringResource(R.string.settings_section_device))

            val rootLabel = stringResource(
                when (rootStatus) {
                    RootStatus.GRANTED -> R.string.status_root_granted
                    RootStatus.DENIED -> R.string.status_root_denied
                    RootStatus.UNKNOWN -> R.string.status_root_unknown
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { scope.launch { graph.root.probe() } },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("recheck_root_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_recheck_root))
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_accessibility_button")
                ) {
                    Icon(Icons.Default.AccessibilityNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_accessibility))
                }
            }
            Text(
                text = rootLabel,
                style = MaterialTheme.typography.bodySmall,
                color = when (rootStatus) {
                    RootStatus.GRANTED -> AriaThemeTokens.colors.statusOk
                    RootStatus.DENIED -> AriaThemeTokens.colors.statusErr
                    RootStatus.UNKNOWN -> AriaThemeTokens.colors.statusWarn
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader(stringResource(R.string.settings_section_mcp))

            ToggleRow(
                label = stringResource(R.string.settings_mcp_enabled),
                checked = mcpEnabled,
                testTag = "mcp_enabled_switch",
                onChange = { enabled ->
                    settings.setMcpEnabled(enabled)
                    scope.launch { graph.syncMcpTools() }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.settings_mcp_tools_count, mcpToolCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        syncingMcp = true
                        scope.launch {
                            val res = graph.syncMcpTools()
                            syncingMcp = false
                            res.onSuccess { count ->
                                snackbarHostState.showSnackbar("تمت مزامنة $count أداة MCP")
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(err.message ?: "فشلت المزامنة")
                            }
                        }
                    },
                    enabled = mcpEnabled && !syncingMcp,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sync_mcp_button")
                ) {
                    if (syncingMcp) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_sync_mcp))
                }
            }

            OutlinedTextField(
                value = newServerName,
                onValueChange = { newServerName = it },
                label = { Text(stringResource(R.string.settings_mcp_name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mcp_name_input")
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = newServerUrl,
                    onValueChange = { newServerUrl = it },
                    label = { Text(stringResource(R.string.settings_mcp_url)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mcp_url_input")
                )
            }
            Button(
                onClick = {
                    val name = newServerName.trim()
                    val url = newServerUrl.trim()
                    val validUrl = url.startsWith("http://") || url.startsWith("https://")
                    if (name.isEmpty() || !validUrl) {
                        scope.launch { snackbarHostState.showSnackbar(invalidMcpMsg) }
                    } else {
                        val updated = mcpServers.filterNot { it.name == name } + McpServerConfig(name, url)
                        settings.saveServers(updated)
                        newServerName = ""
                        newServerUrl = ""
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("add_mcp_button")
            ) {
                Text(stringResource(R.string.action_add))
            }

            if (mcpServers.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_mcp_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                mcpServers.forEach { server ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(server.name, style = MaterialTheme.typography.labelLarge)
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        server.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    settings.saveServers(mcpServers - server)
                                }
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = AriaThemeTokens.colors.riskDestructive
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
