package ru.silver.navigator

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class CardTone { Plain, Blue, Green, Rose }

@Composable
private fun cardColor(tone: CardTone): Color {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5
    return when (tone) {
        CardTone.Plain -> colors.surface
        CardTone.Blue -> colors.secondaryContainer
        CardTone.Green -> if (dark) Color(0xFF1F362E) else Color(0xFFE0EFE4)
        CardTone.Rose -> if (dark) Color(0xFF442B31) else Color(0xFFFBE4E2)
    }
}

@Composable
internal fun NavigatorCard(
    modifier: Modifier = Modifier,
    tone: CardTone = CardTone.Plain,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val colors = CardDefaults.cardColors(containerColor = cardColor(tone), contentColor = scheme.onSurface)
    val border = BorderStroke(1.dp, scheme.outlineVariant)
    val elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    if (onClick == null) {
        Card(modifier, shape, colors, elevation, border, content)
    } else {
        Card(onClick = onClick, modifier = modifier, shape = shape, colors = colors, elevation = elevation, border = border, content = content)
    }
}

@Composable
internal fun NavigatorHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge)
}

@Composable
internal fun NavigatorRow(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    tone: CardTone = CardTone.Plain,
    onClick: (() -> Unit)? = null
) {
    NavigatorCard(Modifier.fillMaxWidth(), tone, onClick) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 15.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(27.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            if (onClick != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
internal fun NavigatorButton(label: String, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        if (icon != null) {
            Icon(icon, null)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, fontSize = 17.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun NavigatorSkyline(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.navigator_skyline), null, modifier, contentScale = ContentScale.FillBounds)
}

@Composable
internal fun NavigatorBrand(compact: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Image(painterResource(R.drawable.navigator_lighthouse), null, Modifier.size(if (compact) 72.dp else 104.dp))
        Text(
            "Серебряный\nнавигатор", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
            fontSize = if (compact) 24.sp else 34.sp,
            lineHeight = if (compact) 24.sp else 34.sp, textAlign = TextAlign.Center
        )
        if (!compact) {
            Text(
                "Ваш помощник по льготам и услугам Санкт-Петербурга",
                modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
internal fun EkpArtwork(silver: Boolean = false, detail: String? = null) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape).background(
            Brush.linearGradient(listOf(Color(0xFF0F3456), Color(0xFF255F8F), Color(0xFF326D96)))
        )
    ) {
        NavigatorSkyline(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp))
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("ЕКП", color = Color.White, fontWeight = FontWeight.Bold)
                Icon(Icons.Filled.Contactless, null, tint = Color.White)
            }
            Text(
                if (silver) "Серебряный возраст" else "Единая карта петербуржца",
                style = MaterialTheme.typography.titleLarge, color = Color.White
            )
            detail?.let { Text(it, color = Color.White) }
        }
    }
}

internal fun openNavigatorLink(context: Context, url: String) {
    val uri = Uri.parse(url)
    val action = if (uri.scheme == "tel") Intent.ACTION_DIAL else Intent.ACTION_VIEW
    try {
        context.startActivity(Intent(action, uri))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
    }
}
