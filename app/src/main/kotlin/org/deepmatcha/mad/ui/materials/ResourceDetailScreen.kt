package org.deepmatcha.mad.ui.materials

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.FileInfo
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.ui.analysis.ResourceAnalysisSection
import org.deepmatcha.mad.ui.components.Button as MoaButton
import org.deepmatcha.mad.ui.components.NoAppForLinkMessage
import org.deepmatcha.mad.ui.components.openExternalUrl
import org.deepmatcha.mad.ui.theme.MoaBlue

private val DetailBackground = Color(0xFFF3F5F6)
private val DetailSheetColor = Color(0xFFFAFAFC)
private val DetailText = Color(0xFF171923)
private val DetailGray = Color(0xFF9297A2)
private val DetailBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)

@Composable
fun ResourceDetailScreen(
    resourceId: String,
    onBackClick: () -> Unit,
    onOpenAiReview: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var resource by remember(resourceId) { mutableStateOf<Resource?>(null) }
    var courseName by remember(resourceId) { mutableStateOf<String?>(null) }
    var isLoading by remember(resourceId) { mutableStateOf(true) }
    var menuExpanded by remember(resourceId) { mutableStateOf(false) }
    var isHiding by remember(resourceId) { mutableStateOf(false) }

    LaunchedEffect(resourceId, dependencies) {
        isLoading = true
        when (val result = dependencies.school.getResource(resourceId)) {
            is ApiResult.Success -> {
                resource = result.data
                when (val courseResult = dependencies.school.getCourse(result.data.courseId)) {
                    is ApiResult.Success -> courseName = courseResult.data.name
                    is ApiResult.Failure -> courseName = null
                }
            }
            is ApiResult.Failure -> {
                resource = null
            }
        }
        isLoading = false
    }

    fun launchExternalUrl(url: String) {
        if (!openExternalUrl(context, url)) {
            scope.launch {
                snackbarHostState.showSnackbar(NoAppForLinkMessage)
            }
        }
    }

    fun hideCurrentItem() {
        if (isHiding) return
        scope.launch {
            isHiding = true
            when (dependencies.school.setSchoolItemHidden(resourceId, true)) {
                is ApiResult.Success -> onBackClick()
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar("Couldn't hide this item.")
                }
            }
            isHiding = false
        }
    }

    val currentResource = resource

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = DetailBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            // Top bar: Back + Kind chip + overflow menu (Hide)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = DetailText,
                        modifier = Modifier.size(26.dp),
                    )
                }

                if (currentResource != null) {
                    val style = styleForResourceKind(currentResource.kind)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(style.bg)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = style.icon,
                            contentDescription = null,
                            tint = style.fg,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = materialKindLabel(currentResource.kind),
                            color = style.fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (currentResource?.kind == ResourceKind.NOTICE) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !isHiding,
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = DetailText,
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = Color.White,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Hide",
                                        color = DetailText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                enabled = !isHiding,
                                onClick = {
                                    menuExpanded = false
                                    hideCurrentItem()
                                },
                            )
                        }
                    }
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MoaBlue)
                    }
                }

                currentResource == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "This item is no longer available",
                            color = DetailGray,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        MoaButton(
                            text = "Go back",
                            onClick = onBackClick,
                        )
                    }
                }

                else -> {
                    // Header metadata above bottom sheet (same layout rhythm as TaskDetailScreen)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 26.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = currentResource.title,
                            color = DetailText,
                            fontSize = 24.sp,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.Bold,
                        )

                        val updatedLabel = formatMaterialUpdatedDate(
                            currentResource.source.remoteUpdatedAt
                        )
                        val metaLine = listOfNotNull(
                            courseName?.takeIf { it.isNotBlank() },
                            updatedLabel,
                        ).joinToString(" · ")

                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                color = DetailGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    val sheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .shadow(elevation = 12.dp, shape = sheetShape, clip = false)
                            .clip(sheetShape)
                            .background(DetailSheetColor),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 26.dp, vertical = 26.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            if (currentResource.kind == ResourceKind.FILE && currentResource.fileInfo != null) {
                                MaterialFileCard(
                                    fallbackName = currentResource.title,
                                    fileInfo = currentResource.fileInfo!!,
                                    onDownloadClick = ::launchExternalUrl,
                                )
                            }

                            val bodyText = currentResource.contentText
                                ?.trim()
                                ?.takeIf { it.isNotEmpty() }

                            if (bodyText != null || currentResource.kind != ResourceKind.FILE) {
                                Text(
                                    text = bodyText ?: "No content",
                                    color = if (bodyText != null) DetailText else DetailGray,
                                    fontSize = 15.sp,
                                    lineHeight = 23.sp,
                                )
                            }

                            ResourceAnalysisSection(
                                resourceId = currentResource.id,
                                dependencies = dependencies,
                                onOpenReviews = onOpenAiReview,
                            )
                        }

                        val eclassUrl = currentResource.source.url
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }

                        if (eclassUrl != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 18.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(SoftBlue)
                                        .clickable { launchExternalUrl(eclassUrl) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = null,
                                        tint = MoaBlue,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Open in eClass",
                                        color = MoaBlue,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialFileCard(
    fallbackName: String,
    fileInfo: FileInfo,
    onDownloadClick: (String) -> Unit,
) {
    val fileName = fileInfo.name?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
    val typeLabel = extractFileExtension(fileInfo)
        ?: fileInfo.mimeType?.trim()?.takeIf { it.isNotEmpty() }
    val sizeLabel = formatFileSize(fileInfo.sizeBytes)
    val metaLine = listOfNotNull(typeLabel, sizeLabel).joinToString(" · ")
    val downloadUrl = fileInfo.downloadUrl?.trim()?.takeIf { it.isNotEmpty() }
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White)
            .border(1.dp, DetailBorder, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SoftBlue),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MoaBlue,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = fileName,
                    color = DetailText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        color = DetailGray,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        if (downloadUrl != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoaBlue)
                    .clickable { onDownloadClick(downloadUrl) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Download",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
