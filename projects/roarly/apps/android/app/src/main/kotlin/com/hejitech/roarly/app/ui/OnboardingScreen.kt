package com.hejitech.roarly.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class OnboardingPage(val emoji: String, val title: String, val text: String)

private val PAGES = listOf(
    OnboardingPage(
        emoji = "🦁",
        title = "Stories that roar back",
        text = "Tell any story out loud: one you know, one you're making up. When the lion roars, Roarly roars. When it starts to rain, the rain begins.",
    ),
    OnboardingPage(
        emoji = "🐯",
        title = "It follows the story",
        text = "“A tiger is chasing you!” gets a growl. “The tiger ran away” doesn't. When Roarly isn't sure, it shows the sound and you tap it, right on time.",
    ),
    OnboardingPage(
        emoji = "🌙",
        title = "Made for bedtime",
        text = "Bedtime mode keeps big sounds soft and waits for your tap when it isn't sure. Say “good night” or “the end” and the rain and other loops fade out. Roarly listens only while the lantern is lit.",
    ),
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { PAGES.size })
    val scope = rememberCoroutineScope()

    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
            ) { index ->
                val page = PAGES[index]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(page.emoji, fontSize = 96.sp)
                    Spacer(Modifier.height(22.dp))
                    Text(
                        page.title,
                        style = RoarlyTheme.title(30.sp),
                        color = RoarlyTheme.Moon,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        page.text,
                        style = RoarlyTheme.body(17.sp),
                        color = RoarlyTheme.Ink,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 24.dp),
            ) {
                repeat(PAGES.size) { i ->
                    Box(
                        modifier = Modifier
                            .size(if (pagerState.currentPage == i) 9.dp else 7.dp)
                            .clip(CircleShape)
                            .background(
                                if (pagerState.currentPage == i) RoarlyTheme.Lantern else RoarlyTheme.Ink.copy(alpha = 0.35f),
                            ),
                    )
                }
            }

            LanternButton(
                text = if (pagerState.currentPage < PAGES.lastIndex) "Next" else "Let's begin",
                onClick = {
                    if (pagerState.currentPage < PAGES.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    } else {
                        onFinish()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
            )
        }
    }
}
