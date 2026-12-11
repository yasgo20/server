package io.github.yassir.freemcserver.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.util.NetworkUtils

fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, context.getString(R.string.copied_toast), Toast.LENGTH_SHORT).show()
}

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_address)))
}

@Composable
fun ErrorBannerWithCopy(
    error: String,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.error_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (onDismiss != null) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                    }
                }
            }
            Text(text = error, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { copyToClipboard(context, "BlockHost Error", error) },
                modifier = Modifier.testTag("copy_error_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.copy_error))
            }
        }
    }
}

@Composable
fun ServerStateChip(state: ServerState) {
    val (dotColor, bgColor, labelRes) = when (state) {
        ServerState.RUNNING -> Triple(Color(0xFF10B981), Color(0xFF064E3B), R.string.state_running)
        ServerState.STARTING -> Triple(Color(0xFFFBBF24), Color(0xFF78350F), R.string.state_starting)
        ServerState.INSTALLING -> Triple(Color(0xFF38BDF8), Color(0xFF0C4A6E), R.string.state_installing)
        ServerState.STOPPING -> Triple(Color(0xFFF59E0B), Color(0xFF78350F), R.string.state_stopping)
        ServerState.CRASHED -> Triple(Color(0xFFEF4444), Color(0xFF7F1D1D), R.string.state_crashed)
        ServerState.STOPPED -> Triple(Color(0xFF94A3B8), MaterialTheme.colorScheme.surfaceVariant, R.string.state_stopped)
    }
    AssistChip(
        onClick = {},
        label = { Text(stringResource(labelRes), style = MaterialTheme.typography.labelMedium) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = bgColor.copy(alpha = 0.35f)
        )
    )
}

@Composable
fun TelemetryLineChart(
    title: String,
    currentValueText: String,
    values: List<Float>,
    maxValue: Float,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(
                    currentValueText,
                    style = MaterialTheme.typography.titleMedium,
                    color = lineColor,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                val safeMax = maxValue.coerceAtLeast(1f)
                val gridColor = Color.Gray.copy(alpha = 0.25f)
                drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
                if (values.size >= 2) {
                    val path = Path()
                    val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                    values.forEachIndexed { idx, v ->
                        val x = idx * stepX
                        val norm = (v / safeMax).coerceIn(0f, 1f)
                        val y = size.height - (norm * size.height)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = lineColor, style = Stroke(width = 4f, cap = StrokeCap.Round))
                } else if (values.size == 1) {
                    val norm = (values[0] / safeMax).coerceIn(0f, 1f)
                    val y = size.height - (norm * size.height)
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
                }
            }
        }
    }
}

@Composable
fun QrCodeDialog(
    address: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val bitmap = remember(address) { NetworkUtils.generateQrBitmap(address, 520) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qr_dialog_title)) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = address,
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(address, style = MaterialTheme.typography.labelLarge)
            }
        },
        confirmButton = {
            Button(onClick = { copyToClipboard(context, "Server Address", address) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.copy))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { shareText(context, address) }) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.share))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.close))
                }
            }
        }
    )
}
