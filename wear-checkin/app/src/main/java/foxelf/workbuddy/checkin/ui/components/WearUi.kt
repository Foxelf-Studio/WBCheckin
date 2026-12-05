package foxelf.workbuddy.checkin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight

val LocalWearBackAction = staticCompositionLocalOf<(() -> Unit)?> { null }
val LocalSurfaceTransformation = compositionLocalOf<SurfaceTransformation?> { null }
val LocalItemTransformModifier = compositionLocalOf<Modifier> { Modifier }

@Composable
fun WearBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    // 自己画一个圆形按钮：EdgeButton 在列表行里会被拉伸，小表盘上也不好控制尺寸。
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 把 Wear M3 的形变（fisheye）语义封进列表作用域。 */
class WearFisheyeScope internal constructor(
    private val lazyScope: TransformingLazyColumnScope,
    private val transformationSpec: TransformationSpec,
    private val isRound: Boolean,
) {
    fun surfaceItem(
        key: Any? = null,
        contentType: Any? = null,
        content: @Composable TransformingLazyColumnItemScope.() -> Unit,
    ) {
        lazyScope.item(key = key, contentType = contentType) {
            val transformation = if (isRound) SurfaceTransformation(transformationSpec) else null
            val heightModifier = if (isRound) {
                Modifier.transformedHeight(this, transformationSpec)
            } else {
                Modifier
            }
            CompositionLocalProvider(
                LocalSurfaceTransformation provides transformation,
                LocalItemTransformModifier provides heightModifier,
            ) {
                content()
            }
        }
    }

    fun item(
        key: Any? = null,
        contentType: Any? = null,
        content: @Composable TransformingLazyColumnItemScope.() -> Unit,
    ) {
        lazyScope.item(key = key, contentType = contentType) {
            val modifier = if (isRound) {
                Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec)
                    .graphicsLayer {
                        with(transformationSpec) { applyContainerTransformation(scrollProgress) }
                    }
            } else {
                Modifier.fillMaxWidth()
            }
            CompositionLocalProvider(
                LocalSurfaceTransformation provides null,
                LocalItemTransformModifier provides Modifier,
            ) {
                Box(modifier = modifier) { content() }
            }
        }
    }
}

@Composable
fun WearListScreen(
    title: String,
    modifier: Modifier = Modifier,
    scrollState: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
    content: WearFisheyeScope.() -> Unit,
) {
    val transformationSpec = rememberTransformationSpec()
    val isRound = LocalConfiguration.current.isScreenRound
    ScreenScaffold(
        modifier = modifier.fillMaxSize(),
        scrollState = scrollState,
    ) { contentPadding ->
        TransformingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = scrollState,
            contentPadding = contentPadding,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            with(WearFisheyeScope(this, transformationSpec, isRound)) {
                surfaceItem(key = "screen-title", contentType = "header") {
                    ListHeader(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(LocalItemTransformModifier.current),
                        transformation = LocalSurfaceTransformation.current,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                content()
            }
        }
    }
}

@Composable
fun ActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    secondary: String? = null,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
    loading: Boolean = false,
    secondaryMaxLines: Int = 2,
) {
    val transformation = LocalSurfaceTransformation.current
    val mergedModifier = modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .then(LocalItemTransformModifier.current)

    val iconSlot: (@Composable BoxScope.() -> Unit)? = if (loading) {
        {
            CircularProgressIndicator(
                modifier = Modifier.size(ButtonDefaults.IconSize),
                strokeWidth = 2.dp,
            )
        }
    } else {
        icon?.let { image ->
            { Icon(image, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize)) }
        }
    }

    val labelSlot: @Composable RowScope.() -> Unit = {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }

    val secondarySlot: (@Composable RowScope.() -> Unit)? =
        secondary?.takeIf(String::isNotBlank)?.let { value ->
            {
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = secondaryMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

    when {
        danger -> Button(
            onClick = onClick,
            enabled = enabled,
            modifier = mergedModifier,
            transformation = transformation,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                secondaryContentColor = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.82f),
                iconColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            icon = iconSlot,
            label = labelSlot,
            secondaryLabel = secondarySlot,
        )

        primary -> Button(
            onClick = onClick,
            enabled = enabled,
            modifier = mergedModifier,
            transformation = transformation,
            colors = ButtonDefaults.buttonColors(),
            icon = iconSlot,
            label = labelSlot,
            secondaryLabel = secondarySlot,
        )

        else -> FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = mergedModifier,
            transformation = transformation,
            colors = ButtonDefaults.filledTonalButtonColors(
                iconColor = MaterialTheme.colorScheme.primary,
            ),
            icon = iconSlot,
            label = labelSlot,
            secondaryLabel = secondarySlot,
        )
    }
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    enabled: Boolean = true,
) {
    SwitchButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(LocalItemTransformModifier.current),
        transformation = LocalSurfaceTransformation.current,
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        secondaryLabel = secondary?.takeIf(String::isNotBlank)?.let { value ->
            {
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

@Composable
fun SectionHeader(title: String, icon: ImageVector? = null) {
    ListSubHeader(
        modifier = Modifier
            .fillMaxWidth()
            .then(LocalItemTransformModifier.current),
        transformation = LocalSurfaceTransformation.current,
        contentColor = MaterialTheme.colorScheme.primary,
        icon = icon?.let { image ->
            {
                Icon(
                    image,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        },
        label = {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** 信息卡：标题 + 正文，正文可多行。 */
@Composable
fun InfoCard(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    titleColor: androidx.compose.ui.graphics.Color? = null,
) {
    TitleCard(
        title = {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor ?: MaterialTheme.colorScheme.primary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .then(LocalItemTransformModifier.current),
        transformation = LocalSurfaceTransformation.current,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleColor = titleColor ?: MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 大数字卡片：用于首页积分 / 签到进度。 */
@Composable
fun MetricCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    TitleCard(
        title = {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent ?: MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .then(LocalItemTransformModifier.current),
        transformation = LocalSurfaceTransformation.current,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleColor = accent ?: MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}

@Composable
fun StatusLine(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(LocalItemTransformModifier.current)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun EmptyHint(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(LocalItemTransformModifier.current)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
fun HorizontalGap(width: Int = 8) {
    Spacer(Modifier.width(width.dp))
}
