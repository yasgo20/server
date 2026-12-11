package io.github.yassir.freemcserver.ui.screens.server

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.server.LogParser
import io.github.yassir.freemcserver.service.ServerRuntimeState
import kotlinx.coroutines.launch

private val COMMON_COMMANDS = listOf(
    "say ",
    "time set day",
    "weather clear",
    "gamemode survival ",
    "gamemode creative ",
    "tp ",
    "op ",
    "deop ",
    "whitelist add ",
    "kick ",
    "ban ",
    "list",
    "tps",
    "save-all"
)

@Composable
fun ConsoleTab(
    server: ServerEntity,
    runtime: ServerRuntimeState?,
    container: AppContainer
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var searchQuery by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }
    var commandText by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    var historyIdx by remember { mutableIntStateOf(-1) }

    val allLogs = runtime?.logs.orEmpty()
    val visibleLogs = remember(allLogs, searchQuery) {
        if (searchQuery.isBlank()) allLogs
        else allLogs.filter { LogParser.stripCodes(it).contains(searchQuery, ignoreCase = true) }
    }

    val suggestions = remember(commandText) {
        if (commandText.isBlank()) emptyList()
        else COMMON_COMMANDS.filter { it.startsWith(commandText.trim(), ignoreCase = true) }.take(5)
    }

    LaunchedEffect(visibleLogs.size, autoScroll) {
        if (autoScroll && visibleLogs.isNotEmpty()) {
            listState.scrollToItem(visibleLogs.lastIndex)
        }
    }

    fun submitCommand(cmd: String = commandText) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        history.add(0, trimmed)
        if (history.size > 50) history.removeAt(history.lastIndex)
        historyIdx = -1
        commandText = ""
        scope.launch {
            container.processManager.sendCommand(server.id, trimmed)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_logs)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = autoScroll,
                onClick = { autoScroll = !autoScroll },
                label = { Text(stringResource(R.string.auto_scroll)) }
            )
        }

        // Quick command buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "say Hello!" to "say",
                "time set day" to "time set day",
                "weather clear" to "weather clear",
                "gamemode creative " to "gamemode",
                "tp " to "tp",
                "list" to "list"
            ).forEach { (cmd, label) ->
                AssistChip(
                    onClick = {
                        if (cmd.endsWith(" ")) commandText = cmd else submitCommand(cmd)
                    },
                    label = { Text(label) }
                )
            }
        }

        // Terminal log window
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF020617), RoundedCornerShape(12.dp))
                .padding(10.dp)
        ) {
            items(visibleLogs) { line ->
                val styled = remember(line) { LogParser.toAnnotatedString(line, Color(0xFFE2E8F0)) }
                Text(
                    text = styled,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }

        if (suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestions.forEach { sug ->
                    SuggestionChip(
                        onClick = { commandText = sug },
                        label = { Text(sug) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (history.isNotEmpty()) {
                        historyIdx = (historyIdx + 1).coerceAtMost(history.lastIndex)
                        commandText = history[historyIdx]
                    }
                }
            ) {
                Icon(Icons.Default.ArrowUpward, contentDescription = "Previous command")
            }
            IconButton(
                onClick = {
                    if (historyIdx > 0) {
                        historyIdx--
                        commandText = history[historyIdx]
                    } else {
                        historyIdx = -1
                        commandText = ""
                    }
                }
            ) {
                Icon(Icons.Default.ArrowDownward, contentDescription = "Next command")
            }
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                placeholder = { Text(stringResource(R.string.console_input_hint)) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("console_command_input")
            )
            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = { submitCommand() },
                modifier = Modifier.testTag("console_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send))
            }
        }
    }
}
