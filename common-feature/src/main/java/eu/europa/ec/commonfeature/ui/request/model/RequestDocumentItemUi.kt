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

package eu.europa.ec.commonfeature.ui.request.model

import eu.europa.ec.corelogic.model.ClaimDomain
import eu.europa.ec.eudi.wallet.document.DocumentId
import eu.europa.ec.eudi.wallet.document.format.DocumentFormat
import eu.europa.ec.eudi.wallet.document.format.MsoMdocFormat
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcFormat
import eu.europa.ec.uilogic.component.wrap.ExpandableListItemUi

sealed class DomainDocumentFormat {
    data object SdJwtVc : DomainDocumentFormat()
    data object MsoMdoc : DomainDocumentFormat()

    companion object {
        fun getFormat(format: DocumentFormat): DomainDocumentFormat {
            return when (format) {
                is SdJwtVcFormat -> SdJwtVc
                is MsoMdocFormat -> MsoMdoc
            }
        }
    }
}

data class RequestDocumentItemUi(
    val domainPayload: DocumentPayloadDomain,
    val headerUi: ExpandableListItemUi.NestedListItem,
)

data class DocumentPayloadDomain(
    val docName: String,
    val docId: DocumentId,
    val domainDocFormat: DomainDocumentFormat,
    val docClaimsDomain: List<ClaimDomain>,
    /**
     * The originating DCQL query id (null for non-DCQL flows such as ISO 18013-5
     * proximity). Distinguishes two payloads that point to the same physical document
     * but originate from different queries — needed for downstream lookup when the
     * verifier sent multiple credential queries targeting the same doctype.
     */
    val queryId: String? = null,
)

/**
 * One page of the request screen's
 * [HorizontalPager][androidx.compose.foundation.pager.HorizontalPager] — i.e. the UI
 * projection of a single
 * [PresentationCombination][eu.europa.ec.corelogic.model.PresentationCombination].
 *
 * Each page renders [items] using the same vertical list the no-alternatives flow always
 * used; the pager just stacks several of them when the verifier sent `credential_sets`.
 *
 * Per-page check state is preserved across page swipes by keeping every combination's
 * [items] in the view-model's state and copying back the active one on each user
 * interaction. See `RequestViewModel.State.combinations`.
 */
data class CombinationUi(
    val items: List<RequestDocumentItemUi>,
)