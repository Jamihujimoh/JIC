package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.JicConnectionOrb
import com.example.ui.theme.JicBlue
import com.example.ui.theme.JicCyan
import com.example.ui.theme.JicEmerald
import com.example.ui.theme.JicNavyAbyss
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(
    initialized: Boolean,
    onFinish: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
        delay(1300L)
        if (initialized) onFinish()
    }
    LaunchedEffect(initialized) {
        if (initialized) {
            delay(1300L)
            onFinish()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(JicNavyAbyss, Color(0xFF09172E), JicNavyAbyss)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        val previewPainter = if (LocalInspectionMode.current) {
            painterResource(R.drawable.img_hero_network_1798710367664)
        } else null
        AsyncImage(
            model = R.drawable.img_hero_network_1798710367664,
            contentDescription = null,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            alpha = 0.20f,
            modifier = Modifier.fillMaxSize()
        )

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + scaleIn(initialScale = 0.88f)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                JicConnectionOrb(active = true, accent = JicCyan, size = 154.dp) {
                    Surface(
                        modifier = Modifier.size(86.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xFF0A1B33),
                        border = BorderStroke(1.5.dp, JicCyan.copy(alpha = 0.6f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Hub,
                                contentDescription = "JIC Logo",
                                tint = JicCyan,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
                Text(
                    text = "JIC",
                    style = MaterialTheme.typography.displayLarge,
                    color = Color.White,
                    letterSpacing = androidx.compose.ui.unit.TextUnit(4f, androidx.compose.ui.unit.TextUnitType.Sp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Jimskay Internet Connection",
                    style = MaterialTheme.typography.titleLarge,
                    color = JicCyan,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Encrypted remote internet sharing across networks",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF9EB4D6),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(34.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .width(160.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = JicCyan,
                    trackColor = Color(0xFF1A2F4D)
                )
            }
        }
    }
}

private data class OnboardingPage(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val body: String,
    val accent: Color,
    val imageRes: Int
)

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit
) {
    val pages = remember {
        listOf(
            OnboardingPage(
                icon = Icons.Filled.Hub,
                badge = "REMOTE SHARING",
                title = "Share internet anywhere",
                body = "Phone A stays on mobile data or Wi-Fi and acts as a secure gateway. Phone B connects remotely across networks and countries—no local Wi-Fi hotspot needed.",
                accent = JicCyan,
                imageRes = R.drawable.img_hero_network_1798710367664
            ),
            OnboardingPage(
                icon = Icons.Filled.QrCode2,
                badge = "UNIQUE DEVICE ID",
                title = "Pair with an ID or QR code",
                body = "When sharing is enabled, your backend issues a unique JIC ID (e.g. JIC-ABCD-1234) and QR code. Knowing an ID alone never grants access—you must approve every request.",
                accent = JicBlue,
                imageRes = R.drawable.img_tunnel_illustration_1798710368920
            ),
            OnboardingPage(
                icon = Icons.Filled.Router,
                badge = "USERSPACE GATEWAY",
                title = "How Android forwarding works",
                body = "Unrooted Android restricts kernel NAT. JIC runs a real userspace TCP/UDP gateway on the provider phone with protected sockets so ordinary apps keep working normally.",
                accent = JicEmerald,
                imageRes = R.drawable.img_tunnel_illustration_1798710368920
            ),
            OnboardingPage(
                icon = Icons.Filled.VpnKey,
                badge = "VPN PERMISSION",
                title = "System-wide routing via VPNService",
                body = "On the receiving phone, JIC asks for Android VPN permission to route browser, messaging, and app traffic through the encrypted tunnel—not just inside JIC.",
                accent = JicCyan,
                imageRes = R.drawable.img_hero_network_1798710367664
            ),
            OnboardingPage(
                icon = Icons.Filled.Lock,
                badge = "PRIVACY & SECURITY",
                title = "Encrypted & explicitly approved",
                body = "All tunnel frames use AES-256-GCM authenticated encryption with Android Keystore credential storage. The receiving phone shares the provider's public IP while connected.",
                accent = JicEmerald,
                imageRes = R.drawable.img_tunnel_illustration_1798710368920
            )
        )
    }
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "JIC",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(
                onClick = onComplete,
                modifier = Modifier.testTag("onboarding_skip_button")
            ) {
                Text("Skip", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { index ->
            val page = pages[index]
            val previewPainter = if (LocalInspectionMode.current) painterResource(page.imageRes) else null
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, page.accent.copy(alpha = 0.35f)),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                ) {
                    Box {
                        AsyncImage(
                            model = page.imageRes,
                            contentDescription = page.title,
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, JicNavyAbyss.copy(alpha = 0.72f))
                                    )
                                )
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(14.dp),
                            shape = RoundedCornerShape(99.dp),
                            color = JicNavyAbyss.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, page.accent.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    tint = page.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = page.badge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = page.accent
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = page.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            repeat(pages.size) { i ->
                val selected = i == pagerState.currentPage
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .height(6.dp)
                        .width(if (selected) 24.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline
                        )
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = {
                if (pagerState.currentPage < pages.lastIndex) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                } else {
                    onComplete()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("onboarding_next_button"),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(
                text = if (pagerState.currentPage < pages.lastIndex) "Next" else "Get Started",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
