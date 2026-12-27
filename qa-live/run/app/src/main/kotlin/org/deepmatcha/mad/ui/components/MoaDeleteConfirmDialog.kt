package org.deepmatcha.mad.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.deepmatcha.mad.ui.theme.MoaRed

/** Shared MOA-style confirmation. Caller owns authorization and deletion logic. */
@Composable
fun MoaDeleteConfirmDialog(
    title: String,
    message: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    error: String? = null,
) {
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFFF9FAFD))
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                IconButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.size(34.dp).clip(CircleShape)
                        .background(Color(0xFFEFF2F7))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close",
                        tint = Color(0xFF9297A2), modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(5.dp))
            Box(
                modifier = Modifier.size(62.dp).clip(CircleShape)
                    .background(Color(0xFFFFEBED)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null,
                    tint = MoaRed, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(17.dp))
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                color = Color(0xFF171923), textAlign = TextAlign.Center)
            Spacer(Modifier.height(9.dp))
            Text(message, fontSize = 13.sp, lineHeight = 20.sp,
                color = Color(0xFF9297A2), textAlign = TextAlign.Center)
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MoaRed, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(25.dp))
            Button(
                onClick = onConfirm,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MoaRed,
                    disabledContainerColor = Color(0xFFE5E7EB)
                ),
                shape = RoundedCornerShape(100.dp)
            ) {
                Text(if (busy) "Deleting..." else "Delete",
                    fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Cancel", color = Color(0xFF9297A2))
            }
        }
    }
}
