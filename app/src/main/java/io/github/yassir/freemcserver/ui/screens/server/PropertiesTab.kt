package io.github.yassir.freemcserver.ui.screens.server

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import java.io.File

@Composable
fun PropertiesTab(server: ServerEntity) {
    val context = LocalContext.current
    val serverDir = remember(server.folderPath) { File(server.folderPath) }
    val initial = remember(server.id) { ServerPropertiesManager.readProperties(serverDir) }

    var motd by remember { mutableStateOf(initial["motd"] ?: server.name) }
    var maxPlayers by remember { mutableStateOf(initial["max-players"] ?: "20") }
    var gamemode by remember { mutableStateOf(initial["gamemode"] ?: "survival") }
    var difficulty by remember { mutableStateOf(initial["difficulty"] ?: "normal") }
    var pvp by remember { mutableStateOf((initial["pvp"] ?: "true") == "true") }
    var onlineMode by remember { mutableStateOf((initial["online-mode"] ?: "true") == "true") }
    var viewDistance by remember { mutableStateOf(initial["view-distance"] ?: "8") }
    var simDistance by remember { mutableStateOf(initial["simulation-distance"] ?: "6") }
    var whitelist by remember { mutableStateOf((initial["white-list"] ?: "false") == "true") }
    var spawnProtection by remember { mutableStateOf(initial["spawn-protection"] ?: "16") }
    var levelSeed by remember { mutableStateOf(initial["level-seed"] ?: "") }
    var levelName by remember { mutableStateOf(initial["level-name"] ?: "world") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(value = motd, onValueChange = { motd = it }, label = { Text("MOTD") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = maxPlayers,
                onValueChange = { maxPlayers = it.filter { c -> c.isDigit() } },
                label = { Text("Max Players") },
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = spawnProtection,
                onValueChange = { spawnProtection = it.filter { c -> c.isDigit() } },
                label = { Text("Spawn Protection") },
                modifier = Modifier.weight(1f)
            )
        }

        Text("Gamemode", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("survival", "creative", "adventure", "spectator").forEach { gm ->
                FilterChip(selected = gamemode == gm, onClick = { gamemode = gm }, label = { Text(gm) })
            }
        }

        Text("Difficulty", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("peaceful", "easy", "normal", "hard").forEach { d ->
                FilterChip(selected = difficulty == d, onClick = { difficulty = d }, label = { Text(d) })
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = viewDistance,
                onValueChange = { viewDistance = it.filter { c -> c.isDigit() } },
                label = { Text("View Distance") },
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = simDistance,
                onValueChange = { simDistance = it.filter { c -> c.isDigit() } },
                label = { Text("Simulation Distance") },
                modifier = Modifier.weight(1f)
            )
        }

        OutlinedTextField(value = levelName, onValueChange = { levelName = it }, label = { Text("Level Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = levelSeed, onValueChange = { levelSeed = it }, label = { Text("World Seed") }, modifier = Modifier.fillMaxWidth())

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("PvP Enabled", modifier = Modifier.weight(1f))
            Switch(checked = pvp, onCheckedChange = { pvp = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Whitelist", modifier = Modifier.weight(1f))
            Switch(checked = whitelist, onCheckedChange = { whitelist = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Online Mode (Mojang Auth)", modifier = Modifier.weight(1f))
            Switch(checked = onlineMode, onCheckedChange = { onlineMode = it })
        }
        if (!onlineMode) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null)
                    Text(
                        " Disabling online-mode skips Mojang account verification. Anyone can join with any username — enable whitelist or an auth plugin!",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Button(
            onClick = {
                val props = ServerPropertiesManager.readProperties(serverDir)
                props["motd"] = motd
                props["max-players"] = maxPlayers.ifBlank { "20" }
                props["gamemode"] = gamemode
                props["difficulty"] = difficulty
                props["pvp"] = pvp.toString()
                props["online-mode"] = onlineMode.toString()
                props["view-distance"] = viewDistance.ifBlank { "8" }
                props["simulation-distance"] = simDistance.ifBlank { "6" }
                props["white-list"] = whitelist.toString()
                props["spawn-protection"] = spawnProtection.ifBlank { "16" }
                props["level-seed"] = levelSeed
                props["level-name"] = levelName.ifBlank { "world" }
                ServerPropertiesManager.writeProperties(serverDir, props)
                Toast.makeText(context, context.getString(R.string.properties_saved), Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Icon(Icons.Default.Save, contentDescription = null)
            Text(" " + stringResource(R.string.save_properties))
        }
        Spacer(Modifier.height(16.dp))
    }
}
