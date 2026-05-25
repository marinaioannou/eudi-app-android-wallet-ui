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

package eu.europa.ec.commonfeature.ui.request.transformer

import eu.europa.ec.businesslogic.provider.UuidProvider
import eu.europa.ec.commonfeature.extension.toSelectiveExpandableListItems
import eu.europa.ec.commonfeature.ui.request.model.CombinationUi
import eu.europa.ec.commonfeature.ui.request.model.DocumentPayloadDomain
import eu.europa.ec.commonfeature.ui.request.model.DomainDocumentFormat
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.commonfeature.util.transformPathsToDomainClaims
import eu.europa.ec.corelogic.extension.toClaimPath
import eu.europa.ec.corelogic.extension.toClaimPaths
import eu.europa.ec.corelogic.model.ClaimPathDomain
import eu.europa.ec.corelogic.model.ClaimPathDomain.Companion.matches
import eu.europa.ec.corelogic.model.PresentationCombination
import eu.europa.ec.corelogic.model.PresentationMatch
import eu.europa.ec.corelogic.model.PresentationSelection
import eu.europa.ec.eudi.wallet.document.DocumentId
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.ListItemDataUi
import eu.europa.ec.uilogic.component.ListItemMainContentDataUi
import eu.europa.ec.uilogic.component.ListItemTrailingContentDataUi
import eu.europa.ec.uilogic.component.wrap.ExpandableListItemUi

object RequestTransformer {

    /**
     * Build the request screen's [DocumentPayloadDomain] items from the verifier's matches.
     *
     * One [DocumentPayloadDomain] per [PresentationMatch]: we look up the storage document by
     * [PresentationMatch.documentId], expand all claim paths the wallet stores for it, then
     * filter to the paths the verifier actually asked for using [matches] — which honours
     * OpenID4VP §7.1 claim path semantics (string keys match by name, array indices match
     * by exact index, `AllArrayElements` matches any index, and an ancestor request still
     * matches descendant leaves so a verifier asking for a parent claim surfaces all leaves
     * below it).
     *
     * No path truncation happens here: typed [eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement]s
     * survive end-to-end, so a request for `["nationalities", 0]` surfaces only the first
     * element, not the whole array.
     */
    fun transformToDomainItems(
        storageDocuments: List<IssuedDocument>,
        resourceProvider: ResourceProvider,
        uuidProvider: UuidProvider,
        requestMatches: List<PresentationMatch>,
    ): Result<List<DocumentPayloadDomain>> = runCatching {
        val resultList = mutableListOf<DocumentPayloadDomain>()

        requestMatches.forEach { presentationMatch ->

            val storageDocument = storageDocuments.firstOrNull {
                it.id == presentationMatch.documentId
            } ?: return@forEach

            val claimsPaths = storageDocument.data.claims.flatMap { claim ->
                claim.toClaimPaths()
            }

            val requestedItemsPaths = presentationMatch.requestedClaims
                .map { it.toClaimPath() }

            val filteredPaths = claimsPaths.filter { available ->
                requestedItemsPaths.any { requested ->
                    requested.matches(available)
                }
            }

            val domainClaims = transformPathsToDomainClaims(
                paths = filteredPaths,
                claims = storageDocument.data.claims,
                resourceProvider = resourceProvider,
                uuidProvider = uuidProvider
            )

            if (domainClaims.isNotEmpty()) {
                resultList.add(
                    DocumentPayloadDomain(
                        docName = storageDocument.name,
                        docId = storageDocument.id,
                        domainDocFormat = DomainDocumentFormat.getFormat(
                            format = storageDocument.format,
                        ),
                        docClaimsDomain = domainClaims,
                        queryId = presentationMatch.queryId,
                    )
                )
            }
        }

        resultList
    }


    /**
     * Project a list of [PresentationCombination]s onto the UI-level [CombinationUi] model
     * (one entry per page of the request screen's
     * [HorizontalPager][androidx.compose.foundation.pager.HorizontalPager]).
     *
     * For each combination:
     *  1. [transformToDomainItems] materialises the user-visible claim tree from storage
     *     (wildcard / array-index handling lives in exactly one place).
     *  2. Revoked documents are dropped — surfacing them as request lines would be
     *     misleading and the wallet refuses to disclose them downstream anyway.
     *  3. The resulting [RequestDocumentItemUi]s are wrapped in a [CombinationUi].
     *
     * **Single-combination invariant:** requests without `credential_sets` (ISO 18013-5
     * proximity, plain DCQL without alternatives) yield exactly one [PresentationCombination],
     * so the returned list has size 1 and the UI behaves identically to the pre-`credential_sets`
     * flow (no pager).
     */
    fun transformToCombinations(
        storageDocuments: List<IssuedDocument>,
        resourceProvider: ResourceProvider,
        uuidProvider: UuidProvider,
        combinations: List<PresentationCombination>,
        revokedDocumentIds: Set<DocumentId>,
    ): Result<List<CombinationUi>> = runCatching {
        combinations.map { combination ->
            val documentsDomain = transformToDomainItems(
                storageDocuments = storageDocuments,
                resourceProvider = resourceProvider,
                uuidProvider = uuidProvider,
                requestMatches = combination.matches,
            ).getOrThrow()
                .filterNot { it.docId in revokedDocumentIds }

            CombinationUi(
                items = transformToUiItems(
                    documentsDomain = documentsDomain,
                    resourceProvider = resourceProvider,
                )
            )
        }
    }


    fun transformToUiItems(
        documentsDomain: List<DocumentPayloadDomain>,
        resourceProvider: ResourceProvider,
    ): List<RequestDocumentItemUi> {
        return documentsDomain.map {
            RequestDocumentItemUi(
                domainPayload = it,
                headerUi = ExpandableListItemUi.NestedListItem(
                    header = ListItemDataUi(
                        itemId = it.docId,
                        mainContentData = ListItemMainContentDataUi.Text(text = it.docName),
                        supportingText = resourceProvider.getString(R.string.request_collapsed_supporting_text),
                        trailingContentData = ListItemTrailingContentDataUi.Icon(
                            iconData = AppIcons.KeyboardArrowDown
                        )
                    ),
                    nestedItems = it.toSelectiveExpandableListItems(),
                    isExpanded = false,
                ),
            )
        }
    }

    /**
     * Translate the user's UI selections back into [PresentationSelection]s.
     *
     * For each rendered document the originating [PresentationMatch] (by `documentId`)
     * is found and the user-checked item ids are projected onto `RequestedClaim`s via
     * the inverse encoding. Both UI ids and requested paths use typed
     * [eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement]s, so the round trip is a direct
     * identity comparison — no path truncation or wildcard collapsing.
     *
     * Documents whose match is missing or whose selected claim subset is empty are
     * dropped — passing them downstream would either fail at [PresentationMatch.match.copy]
     * time or produce empty disclosures the verifier didn't ask for.
     */
    fun createSelections(
        items: List<RequestDocumentItemUi>,
        matches: List<PresentationMatch>,
    ): List<PresentationSelection> {
        // Two PresentationMatches may share the same documentId (and even the same
        // credentialId) when the verifier sent multiple DCQL queries targeting the
        // same doctype — each query produces an independent match against the same
        // physical credential. Key the lookup by (documentId, queryId) so both
        // matches survive; a documentId-only key would silently drop one.
        val matchesByKey = matches.associateBy { it.documentId to it.queryId }

        fun ExpandableListItemUi.collectSelectedItemIds(): List<String> = when (this) {
            is ExpandableListItemUi.SingleListItem -> {
                val isSelected = header.trailingContentData is ListItemTrailingContentDataUi.Checkbox &&
                        (header.trailingContentData as ListItemTrailingContentDataUi.Checkbox)
                            .checkboxData.isChecked
                if (isSelected) listOf(header.itemId) else emptyList()
            }

            is ExpandableListItemUi.NestedListItem ->
                nestedItems.flatMap { it.collectSelectedItemIds() }
        }

        return items.mapNotNull { document ->
            val docId = document.domainPayload.docId
            val queryId = document.domainPayload.queryId
            val match = matchesByKey[docId to queryId] ?: return@mapNotNull null

            val selectedIds = document.headerUi.nestedItems
                .flatMap { it.collectSelectedItemIds() }
                .toSet()

            if (selectedIds.isEmpty()) return@mapNotNull null

            val selectedClaims = match.requestedClaims
                .filter { req ->
                    val requestedPath = req.toClaimPath()
                    // Resolve each selected UI id back to its typed storage path and check
                    // whether the requested path matches it under §7.1 semantics. A wildcard
                    // request like `["nationalities", null]` is considered selected when the
                    // user keeps any of its per-element children (`["nationalities", "0"]`,
                    // `["nationalities", "1"]`, ...) — raw string equality would miss those.
                    selectedIds.any { id ->
                        val storagePath = ClaimPathDomain.parseFromId(id, docId, requestedPath.type)
                        storagePath != null && requestedPath.matches(storagePath)
                    }
                }
                .toSet()

            if (selectedClaims.isEmpty()) return@mapNotNull null

            PresentationSelection(
                match = match.match,
                documentId = match.documentId,
                credentialId = match.credentialId,
                queryId = match.queryId,
                selectedClaims = selectedClaims,
                keyUnlockData = null,
            )
        }
    }
}
