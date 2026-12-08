package org.deepmatcha.mad.ui.materials

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.ui.theme.MoaBlue

internal enum class FolderContentTab {
    NOTES,
    MATERIALS,
}

private val MaterialInk = Color(0xFF171923)
private val MaterialGray = Color(0xFF9297A2)
private val MaterialCardBg = Color(0xFFF9FAFD)
private val MaterialBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)
private val SoftAmber = Color(0xFFFFF6E5)
private val AmberInk = Color(0xFF9A5B13)
private val SoftGreen = Color(0xFFEAF7EF)
private val GreenInk = Color(0xFF24804B)

internal data class MaterialKindStyle(
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
)

internal fun styleForResourceKind(kind: ResourceKind): MaterialKindStyle = when (kind) {
    ResourceKind.NOTICE -> MaterialKindStyle(
        icon = Icons.Outlined.Campaign,
        bg = SoftAmber,
        fg = AmberInk,
    )
    ResourceKind.FILE -> MaterialKindStyle(
        icon = Icons.Outlined.Description,
        bg = SoftBlue,
        fg = MoaBlue,
    )
    ResourceKind.LECTURE -> MaterialKindStyle(
        icon = Icons.Outlined.PlayCircleOutline,
        bg = SoftGreen,
        fg = GreenInk,
    )
    else -> MaterialKindStyle(
        icon = Icons.Outlined.Description,
        bg = SoftBlue,
        fg = MoaBlue,
    )
}

@Composable
internal fun FolderContentTabSelector(
    selectedTab: FolderContentTab,
    onTabChange: (FolderContentTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(100.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(shape)
            .background(Color(0xFFE8EAEE))
    ) {
        val innerPadding = 3.dp
        val tabWidth = (maxWidth - innerPadding * 2) / 2

        val targetX = when (selectedTab) {
            FolderContentTab.NOTES -> innerPadding
            FolderContentTab.MATERIALS -> innerPadding + tabWidth
        }

        val indicatorX by animateDpAsState(
            targetValue = targetX,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "FolderTabSlide",
        )

        Box(
            modifier = Modifier
                .offset(x = indicatorX, y = innerPadding)
                .width(tabWidth)
                .height(maxHeight - innerPadding * 2)
                .shadow(elevation = 4.dp, shape = shape)
                .clip(shape)
                .background(Color.White)
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                FolderContentTab.NOTES to "Notes",
                FolderContentTab.MATERIALS to "Materials",
            ).forEach { (tab, label) ->
                val isSelected = selectedTab == tab
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialInk else MaterialGray,
                    label = "FolderTabTextColor",
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(shape)
                        .clickable { onTabChange(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CourseMaterialsList(
    resources: List<Resource>,
    onResourceClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(resources) { groupAndSortMaterials(resources) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = 24.dp,
            end = 24.dp,
            top = 8.dp,
            bottom = 140.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (sections.isEmpty()) {
            item(key = "materials-empty") {
                Box(
                    modifier = Modifier.fillParentMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No materials synced for this course yet.",
                        color = MaterialGray,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
        } else {
            sections.forEach { section ->
                item(key = "section-${section.kind.name}") {
                    Text(
                        text = section.title,
                        color = MaterialInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                    )
                }

                items(
                    items = section.items,
                    key = { it.id },
                ) { resource ->
                    MaterialRowCard(
                        resource = resource,
                        onClick = { onResourceClick(resource.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialRowCard(
    resource: Resource,
    onClick: () -> Unit,
) {
    val style = styleForResourceKind(resource.kind)
    val subtitle = remember(resource) { formatResourceSubtitle(resource) }
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialCardBg)
            .border(1.dp, MaterialBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(style.bg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = materialKindLabel(resource.kind),
                tint = style.fg,
                modifier = Modifier.size(21.dp),
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = resource.title,
                color = MaterialInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = MaterialGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialGray,
            modifier = Modifier.size(20.dp),
        )
    }
}
