package com.example.ui.memory

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.di.AppGraph
import com.example.domain.model.MemoryFile
import com.example.ui.theme.AriaThemeTokens
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)

    val memory = remember { AppGraph.get().memory }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val savedMessage = stringResource(R.string.memory_saved_msg)

    var tab by remember { mutableIntStateOf(0) }
    var user by remember { mutableStateOf("") }
    var agent by remember { mutableStateOf("") }
    var savedUser by remember { mutableStateOf("") }
    var savedAgent by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val loadedUser = memory.read(MemoryFile.USER)
        val loadedAgent = memory.read(MemoryFile.AGENT)
        user = loadedUser
        agent = loadedAgent
        savedUser = loadedUser
        savedAgent = loadedAgent
    }

    val dirty = user != savedUser || agent != savedAgent

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.memory_title))
                        if (dirty) {
                            Text(
                                text = stringResource(R.string.memory_unsaved_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = AriaThemeTokens.colors.statusWarn
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("memory_back_button")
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
                .padding(14.dp)
        ) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = {
                        Text(
                            stringResource(R.string.memory_tab_user),
                            fontFamily = JetBrainsMonoFamily
                        )
                    },
                    modifier = Modifier.testTag("memory_tab_user")
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = {
                        Text(
                            stringResource(R.string.memory_tab_agent),
                            fontFamily = JetBrainsMonoFamily
                        )
                    },
                    modifier = Modifier.testTag("memory_tab_agent")
                )
            }

            Spacer(Modifier.height(12.dp))
            val value = if (tab == 0) user else agent
            OutlinedTextField(
                value = value,
                onValueChange = { if (tab == 0) user = it else agent = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("memory_editor_input"),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                label = { Text(stringResource(R.string.memory_label_markdown)) }
            )

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    scope.launch {
                        memory.write(MemoryFile.USER, user)
                        memory.write(MemoryFile.AGENT, agent)
                        savedUser = user
                        savedAgent = agent
                        snackbarHostState.showSnackbar(savedMessage)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("save_memory_button")
            ) {
                Icon(Icons.Default.Save, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(stringResource(R.string.action_save))
            }
        }
    }
}
