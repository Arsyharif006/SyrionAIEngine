package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.AudioPlaybackState
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun MiniPlayerBar(
    playback: AudioPlaybackState,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val track = playback.currentTrack ?: return
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        color = Color(0xF5030408),
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenNowPlaying() }
            .testTag("mini_player_bar")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(BunnySurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .background(Color(0xFF244394))
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BunnySurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (track.artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = BunnyTextSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.testTag("mini_prev")) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        tint = BunnyWhite
                    )
                }
                IconButton(onClick = onTogglePlayPause, modifier = Modifier.testTag("mini_play_pause")) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Jeda" else "Putar",
                        tint = BunnyWhite
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.testTag("mini_next")) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Berikutnya",
                        tint = BunnyWhite
                    )
                }
                if (onStop != null) {
                    IconButton(onClick = onStop, modifier = Modifier.testTag("mini_stop")) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = "Matikan musik",
                            tint = Color(0xFFFF8896)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Vinyl Disc bubble with the signature curved dotted arrow handle & sparkle dots matching the user's screenshot.
 */
@Composable
fun VinylDiscBubble(
    playback: AudioPlaybackState,
    discSize: Dp = 56.dp,
    showDottedHandle: Boolean = true,
    isBubbleOnLeft: Boolean = false,
    modifier: Modifier = Modifier
) {
    val track = playback.currentTrack
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "disc_rotation"
    )
    val rockDeg by infiniteTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 980, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "disc_rock"
    )
    val floatBob by infiniteTransition.animateFloat(
        initialValue = -1.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "disc_bob"
    )
    val arrowCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1450, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "arrow_rise_cycle"
    )

    val outerBoxWidth = if (showDottedHandle) discSize + 14.dp else discSize
    val outerBoxHeight = if (showDottedHandle) discSize + 18.dp else discSize
    val discRotation = if (playback.isPlaying) {
        spinAngle + rockDeg * 0.55f
    } else {
        rockDeg * 0.72f
    }
    val discScale = if (playback.isPlaying) {
        1f + (1f - kotlin.math.abs(rockDeg) / 10f) * 0.025f
    } else {
        0.97f
    }

    Box(
        modifier = modifier.size(width = outerBoxWidth, height = outerBoxHeight),
        contentAlignment = if (isBubbleOnLeft) Alignment.BottomEnd else Alignment.BottomStart
    ) {
        if (showDottedHandle) {
            // Upward-rising curved dotted arc + arrowhead + twinkling sparkles curving from outer side inward
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerX = if (isBubbleOnLeft) size.width - discSize.toPx() * 0.50f else discSize.toPx() * 0.50f
                val centerY = size.height - discSize.toPx() * 0.50f
                val orbitR = discSize.toPx() * 0.66f
                val mirror = if (isBubbleOnLeft) -1f else 1f
                val liftWave = sin(arrowCycle * PI).toFloat().coerceAtLeast(0f)
                val riseShiftY = -4.2.dp.toPx() * liftWave

                // 9 graduated white spheres climbing upward toward the arrowhead
                val dotCount = 9
                val waveFront = (1f - arrowCycle) * (dotCount + 1.5f)
                for (i in 0 until dotCount) {
                    val t = i.toFloat() / (dotCount - 1)
                    val angleDeg = -78f + t * 92f
                    val rad = angleDeg * (PI / 180.0)
                    val distFromWave = kotlin.math.abs(i.toFloat() - waveFront)
                    val pulse = (1f - (distFromWave / 2.4f)).coerceIn(0f, 1f)
                    val px = centerX + mirror * (orbitR * cos(rad)).toFloat()
                    val py = centerY + (orbitR * sin(rad)).toFloat() + riseShiftY * (1f - t * 0.55f) - (1.8.dp.toPx() * pulse)
                    val baseR = (3.3.dp.toPx() * (1f - t * 0.58f)).coerceAtLeast(1.1.dp.toPx())
                    val radius = baseR * (0.92f + 0.34f * pulse)
                    val dotAlpha = ((0.55f - t * 0.14f) + 0.45f * pulse).coerceIn(0.28f, 1f)
                    drawCircle(
                        color = BunnyWhite.copy(alpha = dotAlpha),
                        radius = radius,
                        center = Offset(px, py)
                    )
                }

                // Curved triangle arrowhead lifting upward and pointing inward at the top of the arc
                val tipPulse = (1f - kotlin.math.abs(waveFront + 0.4f) / 2.2f).coerceIn(0f, 1f)
                val tipScale = 1f + 0.16f * tipPulse
                val tipRad = -98f * (PI / 180.0)
                val tipX = centerX + mirror * ((orbitR * cos(tipRad)).toFloat() - 2.dp.toPx())
                val tipY = centerY + (orbitR * sin(tipRad)).toFloat() + 2.dp.toPx() + riseShiftY * 1.25f
                val arrowPath = Path().apply {
                    moveTo(tipX - mirror * 6.dp.toPx() * tipScale, tipY + 2.dp.toPx() * tipScale)
                    lineTo(tipX + mirror * 4.dp.toPx() * tipScale, tipY - 5.dp.toPx() * tipScale)
                    lineTo(tipX + mirror * 3.dp.toPx() * tipScale, tipY + 7.dp.toPx() * tipScale)
                    close()
                }
                drawPath(arrowPath, color = BunnyWhite.copy(alpha = (0.78f + 0.22f * tipPulse).coerceAtMost(1f)))

                // Twinkling sparkle stars rising lightly near the arc
                val spark1Alpha = 0.40f + 0.55f * sin(arrowCycle * 2f * PI).toFloat().let { kotlin.math.abs(it) }
                val spark2Alpha = 0.35f + 0.55f * cos(arrowCycle * 2f * PI).toFloat().let { kotlin.math.abs(it) }
                drawCircle(
                    color = BunnyWhite.copy(alpha = spark1Alpha),
                    radius = (1.15.dp.toPx() * (0.85f + 0.35f * spark1Alpha)),
                    center = Offset(centerX + mirror * orbitR * 0.35f, centerY - orbitR * 1.15f + riseShiftY * 0.8f)
                )
                drawCircle(
                    color = BunnyWhite.copy(alpha = spark2Alpha),
                    radius = (1.0.dp.toPx() * (0.85f + 0.35f * spark2Alpha)),
                    center = Offset(centerX + mirror * orbitR * 0.78f, centerY - orbitR * 0.92f + riseShiftY * 0.5f)
                )
            }
        }

        // Vinyl disc body (rocks gently back-and-forth and spins when playing)
        Box(
            modifier = Modifier
                .size(discSize)
                .graphicsLayer {
                    rotationZ = discRotation
                    translationY = floatBob.dp.toPx()
                    scaleX = discScale
                    scaleY = discScale
                }
                .clip(CircleShape)
                .background(BunnyBlack)
                .border(2.2.dp, BunnyWhite.copy(alpha = 0.96f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (track != null && track.artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = track.artworkUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.5.dp)
                        .clip(CircleShape)
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.syrion_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.5.dp)
                        .clip(CircleShape)
                )
            }

            // Concentric vinyl record sheen ring
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color(0x55000000),
                    radius = size.minDimension * 0.45f,
                    style = Stroke(width = 3.dp.toPx())
                )
                drawCircle(
                    color = Color(0x44FFFFFF),
                    radius = size.minDimension * 0.39f,
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }

            // Center spindle hole
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(BunnyBlack)
                    .border(1.4.dp, BunnyWhite, CircleShape)
            )
        }
    }
}

/**
 * Lyric pill styled directly after Screenshot_20261221-222756_de257c3a.jpg:
 * Warm amber-rust double-glow border + dynamic white/gray karaoke split + secondary "next line" pill underneath.
 */
@Composable
fun LyricPillCluster(
    visible: Boolean,
    playback: AudioPlaybackState,
    onTapLyricCard: () -> Unit,
    isBubbleOnLeft: Boolean = false,
    lyricScale: Float = 0.85f,
    maxWidthDp: Dp = 210.dp,
    modifier: Modifier = Modifier
) {
    val track = playback.currentTrack ?: return
    val currentLine = playback.currentLyric.ifBlank { track.title }
    val nextLine = playback.nextLyric.ifBlank { track.artist }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.88f),
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.88f),
        modifier = modifier
    ) {
        LyricPillBox(
            currentLine = currentLine,
            lyricProgress = playback.currentLyricProgress,
            nextLine = nextLine,
            isBubbleOnLeft = isBubbleOnLeft,
            lyricScale = lyricScale,
            maxWidthDp = maxWidthDp,
            onTapLyricCard = onTapLyricCard,
            modifier = Modifier.testTag("floating_lyric_pill_cluster")
        )
    }
}

@Composable
fun LyricPillBox(
    currentLine: String,
    lyricProgress: Float,
    nextLine: String,
    isBubbleOnLeft: Boolean = false,
    lyricScale: Float = 0.85f,
    maxWidthDp: Dp = 210.dp,
    onTapLyricCard: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val s = lyricScale.coerceIn(0.70f, 1.35f)
    val cappedMainMax = (192f * s).dp.coerceAtMost(maxWidthDp)
    val cappedMainMin = (116f * s).dp.coerceAtMost(cappedMainMax)
    val cappedNextMax = (162f * s).dp.coerceAtMost((maxWidthDp - 12.dp).coerceAtLeast(110.dp))

    val styledLyric = remember(currentLine, lyricProgress) {
        val words = currentLine.split(" ").filter { it.isNotBlank() }
        val splitIndex = if (words.size <= 1) {
            words.size
        } else {
            (words.size * lyricProgress).roundToInt().coerceIn(1, words.size)
        }
        buildAnnotatedString {
            withStyle(SpanStyle(color = BunnyWhite, fontWeight = FontWeight.Bold)) {
                append(words.take(splitIndex).joinToString(" "))
            }
            if (splitIndex < words.size) {
                append(" ")
                withStyle(SpanStyle(color = Color(0xFF8E8E98), fontWeight = FontWeight.SemiBold)) {
                    append(words.drop(splitIndex).joinToString(" "))
                }
            }
        }
    }

    val containerModifier = if (onTapLyricCard != null) {
        modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onTapLyricCard)
    } else {
        modifier
    }

    Column(
        horizontalAlignment = if (isBubbleOnLeft) Alignment.Start else Alignment.End,
        modifier = containerModifier
    ) {
        Box(contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape((14f * s).dp),
                color = Color(0xF2020307),
                border = BorderStroke(
                    width = (1.5f * s).coerceIn(1.1f, 2f).dp,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xCC0A1432),
                            Color(0xEE244394),
                            Color(0xCC0A1432)
                        )
                    )
                ),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .widthIn(min = cappedMainMin, max = cappedMainMax)
                    .testTag("floating_lyric_card")
            ) {
                Box(
                    modifier = Modifier
                        .padding((2.2f * s).coerceAtLeast(1.8f).dp)
                        .border(
                            width = 0.8.dp,
                            color = Color(0x553459B8),
                            shape = RoundedCornerShape((11.8f * s).dp)
                        )
                ) {
                    Text(
                        text = styledLyric,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = (11.5f * s).sp,
                            lineHeight = (15f * s).sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(
                            horizontal = (13f * s).dp,
                            vertical = (6.5f * s).dp
                        )
                    )
                }
            }

            // Subtle corner sparkle dots mirrored symmetrically
            Box(
                modifier = Modifier
                    .align(if (isBubbleOnLeft) Alignment.TopEnd else Alignment.TopStart)
                    .offset(x = if (isBubbleOnLeft) (-14f * s).dp else (14f * s).dp, y = (-2).dp)
                    .size((3f * s).coerceIn(2.2f, 4f).dp)
                    .clip(CircleShape)
                    .background(BunnyWhite.copy(alpha = 0.7f))
                    .zIndex(2f)
            )
            Box(
                modifier = Modifier
                    .align(if (isBubbleOnLeft) Alignment.BottomStart else Alignment.BottomEnd)
                    .offset(x = if (isBubbleOnLeft) (14f * s).dp else (-14f * s).dp, y = 2.dp)
                    .size((2.6f * s).coerceIn(2f, 3.5f).dp)
                    .clip(CircleShape)
                    .background(BunnyWhite.copy(alpha = 0.65f))
                    .zIndex(2f)
            )
        }

        if (nextLine.isNotBlank()) {
            Spacer(modifier = Modifier.height((4.5f * s).dp))
            Surface(
                shape = RoundedCornerShape((12f * s).dp),
                color = Color(0xEB04060B),
                border = BorderStroke(0.9.dp, BunnyBorder),
                modifier = Modifier
                    .padding(
                        start = if (isBubbleOnLeft) (6f * s).dp else 0.dp,
                        end = if (isBubbleOnLeft) 0.dp else (6f * s).dp
                    )
                    .widthIn(max = cappedNextMax)
            ) {
                Text(
                    text = nextLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = (9.5f * s).sp,
                        lineHeight = (12.5f * s).sp
                    ),
                    color = Color(0xFFB4B4BE),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        horizontal = (10f * s).dp,
                        vertical = (4f * s).dp
                    )
                )
            }
        }
    }
}
