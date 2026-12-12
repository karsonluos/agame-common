package com.robining.games.sportui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.GlassScene
import com.robining.games.sportui.glass.dialogGlassAppearance

/** Hosts supply localized quota text and decide whether to open their paywall. */
@Composable
fun SportRecordingLimitDialog(
    title: String,
    message: String,
    upgradeLabel: String,
    cancelLabel: String,
    scene: GlassScene,
    light: Boolean,
    accent: Color,
    onAccent: Color,
    onDismiss: () -> Unit,
    onUpgrade: () -> Unit,
) {
    val appearance = dialogGlassAppearance(scene, light)
    val foreground = appearance.contentColor
    val ink = if (light) accent else lerp(accent, Color.White, .32f)
    val glass = SportDialogGlass(
        blurred = appearance.surfaceColor.copy(alpha = if (scene == GlassScene.FULLSCREEN_MAP) .82f else .78f),
        fallback = appearance.surfaceColor.copy(alpha = appearance.fillAlpha ?: 1f),
        border = Color.White.copy(alpha = if (light) .75f else .16f),
        lightBackground = light,
        dimAmount = if (light) .30f else .42f,
    )
    SportGlassDialogWindow(SportDialogPlacement.Center, glass, onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.size(56.dp).background(ink.copy(alpha = .12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Route, contentDescription = null, Modifier.size(30.dp), tint = ink)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                title, Modifier.semantics { heading() }, color = foreground, textAlign = TextAlign.Center,
                fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                message, color = foreground.copy(alpha = if (light) .72f else .8f),
                textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 22.sp,
            )
            Spacer(Modifier.height(24.dp))
            // Keep both targets full width for long translations and large fonts.
            val action = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            val shape = RoundedCornerShape(16.dp)
            Button(
                onClick = onUpgrade, modifier = action, shape = shape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
            ) {
                Text(upgradeLabel, textAlign = TextAlign.Center, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onDismiss, modifier = action, shape = shape) {
                Text(cancelLabel, color = foreground.copy(alpha = .78f), fontSize = 15.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
