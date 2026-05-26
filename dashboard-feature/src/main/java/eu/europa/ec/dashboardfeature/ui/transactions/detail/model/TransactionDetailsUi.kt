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

package eu.europa.ec.dashboardfeature.ui.transactions.detail.model

import eu.europa.ec.uilogic.component.wrap.ExpandableListItemUi

data class TransactionDetailsUi(
    val transactionId: String,
    val transactionDetailsCardUi: TransactionDetailsCardUi,
    val transactionDetailsDataShared: TransactionDetailsDataSharedHolderUi,
    val transactionDetailsDataSigned: TransactionDetailsDataSignedHolderUi?,
    val transactionDetailsDataIssued: TransactionDetailsDataIssuedHolderUi? = null,
    val transactionDetailsDataRequested: TransactionDetailsDataRequestedHolderUi? = null,
    val transactionDetailsDataDeleted: TransactionDetailsDataDeletedHolderUi? = null,
)

data class TransactionDetailsCardUi(
    val transactionTypeLabel: String,
    val transactionStatusLabel: String,
    val transactionIsCompleted: Boolean,
    val transactionDate: String,
    val relyingPartyName: String?,
    /**
     * Secondary line shown under [relyingPartyName] (e.g. the signing provider type for a
     * SigningSealing transaction). `null` hides the row.
     */
    val interactingPartySubtitle: String? = null,
    /** Reason of non-completion (TS10 §3.1 `reasonOfNoncompletion`); shown only when not completed. */
    val transactionFailureReason: String? = null,
    /**
     * Who triggered the issuance (TS10 §3.5 `isUserTriggered`), pre-resolved to a display string
     * (e.g. "You" / "The issuer"). Set only for issuance/re-issuance; `null` hides the row.
     */
    val transactionTriggeredBy: String? = null,
)

data class TransactionDetailsDataSharedHolderUi(
    val dataSharedItems: List<ExpandableListItemUi.NestedListItem>,
)

data class TransactionDetailsDataSignedHolderUi(
    val dataSignedItems: List<ExpandableListItemUi.NestedListItem>,
)

data class TransactionDetailsDataIssuedHolderUi(
    val dataIssuedItems: List<ExpandableListItemUi.NestedListItem>,
)

data class TransactionDetailsDataRequestedHolderUi(
    val dataRequestedItems: List<ExpandableListItemUi.NestedListItem>,
)

data class TransactionDetailsDataDeletedHolderUi(
    val dataDeletedItems: List<ExpandableListItemUi.NestedListItem>,
)