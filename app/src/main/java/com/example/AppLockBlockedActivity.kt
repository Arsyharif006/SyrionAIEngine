package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.AppControlRepository
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTLTheme
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.SyrionElectricBlue

class AppLockBlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goToDeviceHome()
            }
        })

        val appName = intent?.getStringExtra(EXTRA_APP_LABEL).orEmpty().ifBlank { "Aplikasi" }
        val categoryLabel = intent?.getStringExtra(EXTRA_CATEGORY_LABEL).orEmpty().ifBlank { "Terkunci" }
        val reason = intent?.getStringExtra(EXTRA_REASON).orEmpty()
            .ifBlank { "Batas pemakaian harian tercapai." }
        val usageMillis = intent?.getLongExtra(EXTRA_USAGE_MILLIS, 0L) ?: 0L
        val unlockAtMillis = intent?.getLongExtra(EXTRA_UNLOCK_AT_MILLIS, 0L) ?: 0L

        setContent {
            BunnyTLTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BunnyBlack)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = BunnySurface,
                        border = BorderStroke(1.dp, BunnyBorderBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 420.dp)
                            .testTag("app_lock_blocked_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(BunnyDanger.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Aplikasi dikunci Syrion",
                                    tint = BunnyDanger,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SyrionElectricBlue.copy(alpha = 0.22f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = SyrionBlueGlow,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Kontrol Aplikasi · $categoryLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SyrionBlueGlow
                                    )
                                }
                            }

                            Text(
                                text = "$appName Dikunci Syrion",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = BunnyWhite,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = BunnyTextSecondary,
                                textAlign = TextAlign.Center
                            )

                            if (usageMillis > 0L || unlockAtMillis > 0L) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = BunnySurfaceElevated,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (usageMillis > 0L) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "Pemakaian hari ini",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = BunnyTextSecondary
                                                )
                                                Text(
                                                    text = AppControlRepository.formatDurationShort(usageMillis),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = BunnyWhite
                                                )
                                            }
                                        }
                                        if (unlockAtMillis > 0L) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "Dibuka kembali",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = BunnyTextSecondary
                                                )
                                                Text(
                                                    text = AppControlRepository.formatUnlockSchedule(unlockAtMillis),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = SyrionBlueGlow
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                onClick = { goToDeviceHome() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BunnyWhite,
                                    contentColor = BunnyBlack
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("app_lock_home_button")
                            ) {
                                Text("Kembali ke Beranda")
                            }

                            OutlinedButton(
                                onClick = {
                                    val openIntent = Intent(this@AppLockBlockedActivity, MainActivity::class.java).apply {
                                        putExtra(EXTRA_OPEN_TAB, "APP_CONTROL")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    }
                                    startActivity(openIntent)
                                    finish()
                                },
                                border = BorderStroke(1.dp, BunnyBorderBright),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("app_lock_manage_button")
                            ) {
                                Text("Atur di Kontrol Aplikasi Syrion", color = BunnyWhite)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun goToDeviceHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(homeIntent) }
        finish()
    }

    companion object {
        const val EXTRA_APP_LABEL = "extra_app_label"
        const val EXTRA_CATEGORY_LABEL = "extra_category_label"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_USAGE_MILLIS = "extra_usage_millis"
        const val EXTRA_UNLOCK_AT_MILLIS = "extra_unlock_at_millis"
        const val EXTRA_OPEN_TAB = "open_tab"
    }
}
