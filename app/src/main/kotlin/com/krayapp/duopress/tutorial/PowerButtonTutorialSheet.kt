package com.krayapp.duopress.tutorial

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.krayapp.duopress.R
import com.krayapp.duopress.ui.theme.AppTheme
import kotlinx.coroutines.launch

/**
 * Показывает полноэкранный туториал включения двойного нажатия кнопки питания.
 *
 * @param onDismiss закрывает туториал после завершения анимации скрытия.
 * @param onOpenSettings открывает настройки смартфона для Global-инструкции.
 * @param onOpenVivoWallet открывает vivo 钱包 либо поиск приложения для Chinese-инструкции.
 * @param modifier модификатор корневой области bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerButtonTutorialSheet(
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVivoWallet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismiss()
        }
        Unit
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.fillMaxSize().testTag("tutorial_sheet"),
        sheetState = sheetState,
        sheetMaxWidth = Dp.Unspecified,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        PowerButtonTutorialContent(dismiss, onOpenSettings, onOpenVivoWallet, Modifier.fillMaxSize())
    }
}

/**
 * Показывает содержимое туториала отдельно от окна bottom sheet для проверки компактных размеров.
 *
 * Сохраняет выбранный регион и независимые позиции Global- и Chinese-пейджеров на время показа.
 *
 * @param onDismiss передаёт запрос на закрытие туториала.
 * @param onOpenSettings открывает настройки смартфона для Global-инструкции.
 * @param onOpenVivoWallet открывает vivo 钱包 либо поиск приложения для Chinese-инструкции.
 * @param modifier модификатор корневого контейнера содержимого.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PowerButtonTutorialContent(
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVivoWallet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedRegion by rememberSaveable { mutableStateOf(TutorialRegion.Global) }
    val globalPagerState = rememberPagerState { GlobalPages.size }
    val chinesePagerState = rememberPagerState { ChinesePages.size }
    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.tutorial_title),
                    modifier = Modifier.semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.btn_close))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = BottomSheetDefaults.ContainerColor,
            ),
        )
        PrimaryTabRow(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(999.dp)),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            selectedTabIndex = selectedRegion.ordinal,
            divider = {
            },
            indicator = {
                Box(
                    modifier = Modifier
                        .tabIndicatorOffset(selectedRegion.ordinal)
                        .fillMaxSize()
                        .padding(4.dp)
                        .background(MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(999.dp))
                        .height(2.dp),
                )
            },
        ) {
            TutorialRegion.entries.forEach { region ->
                CompositionLocalProvider(
                    LocalRippleConfiguration provides null,
                ) {
                    val selected = selectedRegion == region
                    Row(
                        modifier = Modifier
                            .zIndex(1f)
                            .semantics(mergeDescendants = true) { this.selected = selected }
                            .padding(vertical = 20.dp)
                            .fillMaxSize()
                            .combinedClickable(onClick = { selectedRegion = region }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringResource(region.label),
                            style = MaterialTheme.typography.labelLarge,
                            color = tabForegroundColor(selected),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val pagerState = if (selectedRegion == TutorialRegion.Global) globalPagerState else chinesePagerState
        val pages = if (selectedRegion == TutorialRegion.Global) GlobalPages else ChinesePages
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("tutorial_pager"),
        ) { page ->
            TutorialPage(
                page = pages[page],
                region = selectedRegion,
                index = page,
                onOpenSettings = onOpenSettings,
                onOpenVivoWallet = onOpenVivoWallet,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PagerIndicators(selectedRegion, pagerState)
    }
}

@Composable
private fun TutorialPage(
    page: TutorialPage,
    region: TutorialRegion,
    index: Int,
    onOpenSettings: () -> Unit,
    onOpenVivoWallet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .testTag("tutorial_page_${region.key}_$index"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(page.text), style = MaterialTheme.typography.titleMedium)
        when (page.action) {
            TutorialAction.Settings -> TutorialButton(R.string.tutorial_open_settings, onOpenSettings)
            TutorialAction.VivoWallet -> TutorialButton(R.string.tutorial_open_vivo_wallet, onOpenVivoWallet)
            null -> Unit
        }
        Image(
            painter = painterResource(page.image),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("tutorial_image_${region.key}_$index"),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun TutorialButton(@StringRes label: Int, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(label))
    }
}

@Composable
private fun tabForegroundColor(selected: Boolean) =
    if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary

@Composable
private fun PagerIndicators(region: TutorialRegion, pagerState: PagerState) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            val selected = pagerState.currentPage == index
            val description = stringResource(R.string.tutorial_step, index + 1, 3)
            Box(
                Modifier
                    .testTag("tutorial_page_indicator_${region.key}_$index")
                    .semantics {
                        this.contentDescription = description
                        this.selected = selected
                    }
                    .padding(6.dp)
                    .size(8.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

private enum class TutorialRegion(@StringRes val label: Int, val key: String) {
    Global(R.string.tutorial_tab_global, "global"),
    Chinese(R.string.tutorial_tab_chinese, "chinese"),
}

private enum class TutorialAction { Settings, VivoWallet }

private data class TutorialPage(
    @StringRes val text: Int,
    @DrawableRes val image: Int,
    val action: TutorialAction? = null,
)

private val GlobalPages = listOf(
    TutorialPage(R.string.tutorial_global_step_1, R.drawable.tutorial_global_1, TutorialAction.Settings),
    TutorialPage(R.string.tutorial_global_step_2, R.drawable.tutorial_global_2),
    TutorialPage(R.string.tutorial_global_step_3, R.drawable.tutorial_global_3),
)

private val ChinesePages = listOf(
    TutorialPage(R.string.tutorial_chinese_step_1, R.drawable.tutorial_chinese_1, TutorialAction.VivoWallet),
    TutorialPage(R.string.tutorial_chinese_step_2, R.drawable.tutorial_chinese_2),
    TutorialPage(R.string.tutorial_chinese_step_3, R.drawable.tutorial_chinese_3),
)

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PowerButtonTutorialPreview() {
    AppTheme { PowerButtonTutorialContent(onDismiss = {}, onOpenSettings = {}, onOpenVivoWallet = {}) }
}
