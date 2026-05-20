/*
 * Copyright (c) 2025 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.commonfeature.ui.request

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.commonfeature.ui.request.model.CombinationUi
import eu.europa.ec.commonfeature.ui.request.model.DocumentPayloadDomain
import eu.europa.ec.commonfeature.ui.request.model.DomainDocumentFormat
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.commonfeature.util.TestTag
import eu.europa.ec.corelogic.model.ClaimDomain
import eu.europa.ec.corelogic.model.ClaimPathDomain
import eu.europa.ec.corelogic.model.ClaimType
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.warning
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.ErrorInfo
import eu.europa.ec.uilogic.component.ListItemDataUi
import eu.europa.ec.uilogic.component.ListItemMainContentDataUi
import eu.europa.ec.uilogic.component.ListItemTrailingContentDataUi
import eu.europa.ec.uilogic.component.RelyingPartyDataUi
import eu.europa.ec.uilogic.component.SectionTitle
import eu.europa.ec.uilogic.component.content.ContentHeader
import eu.europa.ec.uilogic.component.content.ContentHeaderConfig
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.content.ScreenNavigateAction
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModePreviews
import eu.europa.ec.uilogic.component.utils.OneTimeLaunchedEffect
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.BottomSheetTextDataUi
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.CheckboxDataUi
import eu.europa.ec.uilogic.component.wrap.ExpandableListItemUi
import eu.europa.ec.uilogic.component.wrap.SimpleBottomSheet
import eu.europa.ec.uilogic.component.wrap.StickyBottomConfig
import eu.europa.ec.uilogic.component.wrap.StickyBottomType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapExpandableListItem
import eu.europa.ec.uilogic.component.wrap.WrapModalBottomSheet
import eu.europa.ec.uilogic.component.wrap.WrapStickyBottomContent
import eu.europa.ec.uilogic.extension.applyTestTag
import eu.europa.ec.uilogic.extension.finish
import eu.europa.ec.uilogic.navigation.helper.IntentAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Size of one page-indicator dot when multiple credential_sets combinations are offered. */
private val PAGER_DOT_SIZE = 8.dp

/** Vertical breathing room around the page-indicator row. */
private val PAGER_DOT_ROW_HEIGHT = 24.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestScreen(
    intentAction: IntentAction?,
    navController: NavController,
    viewModel: RequestViewModel,
) {
    val state: State by viewModel.viewState.collectAsStateWithLifecycle()

    val context = LocalContext.current

    val isBottomSheetOpen = state.isBottomSheetOpen
    val scope = rememberCoroutineScope()
    val bottomSheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )

    ContentScreen(
        navigatableAction = ScreenNavigateAction.BACKABLE,
        isLoading = state.isLoading,
        onBack = { viewModel.setEvent(Event.OnBack) },
        stickyBottom = { paddingValues ->
            WrapStickyBottomContent(
                modifier = Modifier
                    .applyTestTag(TestTag.RequestScreen.BUTTON)
                    .fillMaxWidth()
                    .padding(paddingValues),
                stickyBottomConfig = StickyBottomConfig(
                    type = StickyBottomType.OneButton(
                        config = ButtonConfig(
                            type = ButtonType.PRIMARY,
                            enabled = !state.isLoading && state.allowShare,
                            onClick = { viewModel.setEvent(Event.StickyButtonPressed) }
                        )
                    )
                )
            ) {
                Text(text = stringResource(R.string.request_sticky_button_text))
            }
        },
        contentErrorConfig = state.error
    ) { paddingValues ->
        Content(
            state = state,
            effectFlow = viewModel.effect,
            onEventSend = { viewModel.setEvent(it) },
            onNavigationRequested = { navigationEffect ->
                when (navigationEffect) {

                    is Effect.Navigation.SwitchScreen -> {
                        navController.navigate(navigationEffect.screenRoute)
                    }

                    is Effect.Navigation.Pop -> {
                        navController.popBackStack()
                    }

                    is Effect.Navigation.PopTo -> {
                        navController.popBackStack(
                            route = navigationEffect.screenRoute,
                            inclusive = false
                        )
                    }

                    is Effect.Navigation.Finish -> {
                        context.finish()
                    }
                }
            },
            paddingValues = paddingValues,
            coroutineScope = scope,
            modalBottomSheetState = bottomSheetState
        )

        if (isBottomSheetOpen) {
            WrapModalBottomSheet(
                onDismissRequest = {
                    viewModel.setEvent(
                        Event.BottomSheet.UpdateBottomSheetState(
                            isOpen = false
                        )
                    )
                },
                sheetState = bottomSheetState
            ) {
                SheetContent(
                    sheetContent = state.sheetContent,
                )
            }
        }
    }

    OneTimeLaunchedEffect {
        viewModel.setEvent(Event.Init(intentAction = intentAction))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Content(
    state: State,
    effectFlow: Flow<Effect>,
    onEventSend: (Event) -> Unit,
    onNavigationRequested: (navigationEffect: Effect.Navigation) -> Unit,
    paddingValues: PaddingValues,
    coroutineScope: CoroutineScope,
    modalBottomSheetState: SheetState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                other = if (state.noItems) Modifier else Modifier.verticalScroll(
                    rememberScrollState()
                )
            )
            .padding(paddingValues),
        verticalArrangement = Arrangement.Top
    ) {
        // Screen Header.
        ContentHeader(
            modifier = Modifier.fillMaxWidth(),
            config = state.headerConfig,
            descriptionTestTag = TestTag.RequestScreen.CONTENT_HEADER_DESCRIPTION,
        )

        // Screen Main Content. When the verifier offered multiple credential_sets
        // alternatives (`combinations.size > 1`) we wrap the per-combination items in a
        // [HorizontalPager] with page-indicator dots — one page per combination, mirroring
        // multipaz Consent.kt's UX. For a single combination (the typical no-alternatives
        // request) we render the items directly to keep the layout identical to the
        // pre-credential_sets flow.
        DisplayRequestContent(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = SPACING_SMALL.dp),
            state = state,
            onEventSend = onEventSend,
        )
    }

    LaunchedEffect(Unit) {
        effectFlow.onEach { effect ->
            when (effect) {
                is Effect.Navigation -> onNavigationRequested(effect)

                is Effect.CloseBottomSheet -> {
                    coroutineScope.launch {
                        modalBottomSheetState.hide()
                    }.invokeOnCompletion {
                        if (!modalBottomSheetState.isVisible) {
                            onEventSend(Event.BottomSheet.UpdateBottomSheetState(isOpen = false))
                        }
                    }
                }

                is Effect.ShowBottomSheet -> {
                    onEventSend(Event.BottomSheet.UpdateBottomSheetState(isOpen = true))
                }
            }
        }.collect()
    }
}

/**
 * Picks the right rendering for the request body:
 *  - **No data**: a single [ErrorInfo] message; the share button stays disabled.
 *  - **Single combination**: identical to the pre-credential_sets flow — just the items
 *    in a vertical list. We bypass [HorizontalPager] altogether so the layout doesn't
 *    shift / re-measure when no alternatives are offered.
 *  - **Multiple combinations**: a [HorizontalPager] (one page per [CombinationUi]) with
 *    page-indicator dots. The pager is the only place that mutates
 *    [State.activeCombinationIndex]: we observe [HorizontalPager]'s `currentPage` and
 *    forward it to the view-model via [Event.CombinationChanged].
 */
@Composable
private fun DisplayRequestContent(
    modifier: Modifier,
    state: State,
    onEventSend: (Event) -> Unit,
) {
    if (state.noItems) {
        DisplayRequestItems(
            modifier = modifier,
            requestDocuments = state.items,
            noData = true,
            onEventSend = onEventSend,
        )
        return
    }

    val combinations = state.combinations
    if (combinations.size <= 1) {
        DisplayRequestItems(
            modifier = modifier,
            requestDocuments = state.items,
            noData = false,
            onEventSend = onEventSend,
        )
        return
    }

    val pagerState = rememberPagerState(
        initialPage = state.activeCombinationIndex.coerceIn(0, combinations.size - 1),
        pageCount = { combinations.size },
    )

    // The pager is the source of truth for the currently-shown page. Bridge its
    // settled-page state into the view-model so check-toggles know which combination's
    // items to mutate, and so wallet-core's `disclosedDocuments` reflects the active
    // combination (key-unlock and send-response both consume only that). We debounce via
    // `distinctUntilChanged` so transient mid-swipe page values don't ping-pong selections.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled -> onEventSend(Event.CombinationChanged(index = settled)) }
    }

    Column(modifier = modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            DisplayRequestItems(
                modifier = Modifier.fillMaxWidth(),
                requestDocuments = combinations[page].items,
                noData = false,
                onEventSend = onEventSend,
            )
        }

        PagerDotsIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SPACING_SMALL.dp),
            pageCount = pagerState.pageCount,
            currentPage = pagerState.currentPage,
        )
    }
}

/**
 * Small horizontal row of circular dots — one per credential_sets combination — that
 * highlights the currently-visible page. Visual mirror of multipaz Consent.kt's pager
 * indicator.
 */
@Composable
private fun PagerDotsIndicator(
    modifier: Modifier,
    pageCount: Int,
    currentPage: Int,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .wrapContentHeight()
            .height(PAGER_DOT_ROW_HEIGHT)
    ) {
        repeat(pageCount) { iteration ->
            val color = if (currentPage == iteration) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .2f)
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .clip(CircleShape)
                    .background(color)
                    .size(PAGER_DOT_SIZE)
            )
        }
    }
}

@Composable
private fun DisplayRequestItems(
    modifier: Modifier,
    requestDocuments: List<RequestDocumentItemUi>,
    noData: Boolean,
    onEventSend: (Event) -> Unit,
) {
    Column(
        modifier = modifier,
    ) {
        if (noData) {
            ErrorInfo(
                modifier = Modifier.fillMaxSize(),
                informativeText = stringResource(id = R.string.request_no_data),
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(SPACING_MEDIUM.dp)
            ) {
                requestDocuments.forEachIndexed { index, requestDocument ->
                    WrapExpandableListItem(
                        modifier = Modifier
                            .applyTestTag(TestTag.RequestScreen.requestedDocument(index = index))
                            .fillMaxWidth(),
                        header = requestDocument.headerUi.header,
                        data = requestDocument.headerUi.nestedItems,
                        onItemClick = { item ->
                            onEventSend(Event.UserIdentificationClicked(itemId = item.itemId))
                        },
                        onExpandedChange = { expandedItem ->
                            onEventSend(Event.ExpandOrCollapseRequestDocumentItem(itemId = expandedItem.itemId))
                        },
                        isExpanded = requestDocument.headerUi.isExpanded,
                        throttleClicks = false,
                        hideSensitiveContent = false,
                        collapsedMainContentVerticalPadding = SPACING_MEDIUM.dp,
                        expandedMainContentVerticalPadding = SPACING_MEDIUM.dp,
                    )
                }
            }

            if (requestDocuments.isNotEmpty()) {
                SectionTitle(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = SPACING_SMALL.dp),
                    text = stringResource(R.string.request_warning_text),
                    textConfig = TextConfig(
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                )
            }
        }
    }
}

@Composable
private fun SheetContent(
    sheetContent: RequestBottomSheetContent,
) {
    when (sheetContent) {
        RequestBottomSheetContent.WARNING -> {
            SimpleBottomSheet(
                textData = BottomSheetTextDataUi(
                    title = stringResource(id = R.string.request_bottom_sheet_warning_title),
                    message = stringResource(id = R.string.request_bottom_sheet_warning_subtitle),
                ),
                leadingIcon = AppIcons.Warning,
                leadingIconTint = MaterialTheme.colorScheme.warning
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@ThemeModePreviews
@Composable
private fun ContentPreview() {
    PreviewTheme {
        Content(
            state = State(
                headerConfig = ContentHeaderConfig(
                    description = stringResource(R.string.request_header_description),
                    mainText = stringResource(R.string.request_header_main_text),
                    relyingPartyData = RelyingPartyDataUi(
                        isVerified = true,
                        name = stringResource(R.string.request_relying_party_default_name),
                        description = stringResource(R.string.request_relying_party_description)
                    )
                ),
                items = listOf(
                    RequestDocumentItemUi(
                        domainPayload = DocumentPayloadDomain(
                            docName = "docName",
                            docId = "docId",
                            domainDocFormat = DomainDocumentFormat.MsoMdoc,
                            docClaimsDomain = listOf(
                                ClaimDomain.Primitive(
                                    key = "key",
                                    displayTitle = "title",
                                    value = "value",
                                    isRequired = false,
                                    path = ClaimPathDomain(
                                        value = listOf(),
                                        type = ClaimType.MsoMdoc(namespace = "namespace")
                                    )
                                ),
                            )
                        ),
                        headerUi = ExpandableListItemUi.NestedListItem(
                            header = ListItemDataUi(
                                itemId = "000",
                                mainContentData = ListItemMainContentDataUi.Text(text = "Digital ID"),
                                supportingText = stringResource(R.string.request_collapsed_supporting_text),
                                trailingContentData = ListItemTrailingContentDataUi.Icon(
                                    iconData = AppIcons.KeyboardArrowDown
                                ),
                            ),
                            nestedItems = listOf(
                                ExpandableListItemUi.SingleListItem(
                                    ListItemDataUi(
                                        itemId = "00",
                                        overlineText = "Family name",
                                        mainContentData = ListItemMainContentDataUi.Text(text = "Doe"),
                                        trailingContentData = ListItemTrailingContentDataUi.Checkbox(
                                            checkboxData = CheckboxDataUi(
                                                isChecked = true
                                            )
                                        )
                                    )
                                ),
                                ExpandableListItemUi.SingleListItem(
                                    ListItemDataUi(
                                        itemId = "01",
                                        overlineText = "Given name",
                                        mainContentData = ListItemMainContentDataUi.Text(text = "John"),
                                        trailingContentData = ListItemTrailingContentDataUi.Checkbox(
                                            checkboxData = CheckboxDataUi(
                                                isChecked = true
                                            )
                                        )
                                    ),
                                )

                            ),
                            isExpanded = true
                        )
                    )
                )
            ),
            effectFlow = Channel<Effect>().receiveAsFlow(),
            onEventSend = {},
            onNavigationRequested = {},
            paddingValues = PaddingValues(SPACING_MEDIUM.dp),
            coroutineScope = rememberCoroutineScope(),
            modalBottomSheetState = rememberModalBottomSheetState()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@ThemeModePreviews
@Composable
private fun ContentNoDataPreview() {
    PreviewTheme {
        Content(
            state = State(
                headerConfig = ContentHeaderConfig(
                    description = stringResource(R.string.request_header_description),
                    mainText = stringResource(R.string.request_header_main_text),
                    relyingPartyData = RelyingPartyDataUi(
                        isVerified = true,
                        name = stringResource(R.string.request_relying_party_default_name),
                        description = stringResource(R.string.request_relying_party_description)
                    )
                ),
                items = emptyList(),
                noItems = true,
            ),
            effectFlow = Channel<Effect>().receiveAsFlow(),
            onEventSend = {},
            onNavigationRequested = {},
            paddingValues = PaddingValues(SPACING_MEDIUM.dp),
            coroutineScope = rememberCoroutineScope(),
            modalBottomSheetState = rememberModalBottomSheetState()
        )
    }
}

@ThemeModePreviews
@Composable
private fun SheetContentWarningPreview() {
    PreviewTheme {
        SheetContent(
            sheetContent = RequestBottomSheetContent.WARNING,
        )
    }
}