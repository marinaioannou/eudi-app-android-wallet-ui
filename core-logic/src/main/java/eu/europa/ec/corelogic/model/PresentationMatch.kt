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

package eu.europa.ec.corelogic.model

import org.multipaz.presentment.CredentialMatchSourceOpenID4VP
import org.multipaz.presentment.CredentialPresentmentSetOptionMemberMatch
import org.multipaz.request.RequestedClaim
import org.multipaz.securearea.KeyUnlockData

/**
 * Tree-flat snapshot of a single multipaz match for UI consumption — one entry per
 * candidate credential the verifier asked for (and the wallet can fulfill).
 *
 * The wallet-core's new `RequestProcessor.ProcessedRequest.Success.presentmentData` is a
 * hierarchy `sets → options → members → matches`. The eudi-app surfaces a flat list of
 * matches to the existing UI, then re-builds the hierarchy as a `CredentialPresentmentSelection`
 * when the user confirms (see [PresentationSelection]).
 *
 * Identity-bearing fields ([documentId], [credentialId], [requestedClaims]) are captured
 * **eagerly** — i.e. extracted from [match] at construction-time via [from] — so unit
 * tests can build fixtures without instantiating the multipaz `Document`/`Credential`
 * primitives (which have non-mockable static initialisers under JVM unit tests).
 *
 * @property match the underlying multipaz match — preserved verbatim so we can copy it with
 *   a filtered `claims` map at send-time without reconstructing source/transactionData.
 * @property documentId the multipaz `Document.identifier` (== EUDI `IssuedDocument.id`).
 * @property credentialId the multipaz `Credential.identifier` — used as the key for
 *   per-credential `KeyUnlockData` when calling `generateResponse`.
 * @property requestedClaims exactly the claims the verifier asked for **and** the wallet
 *   matched (matchers in `wallet-core` enforce hard-fail per-credential matching).
 */
data class PresentationMatch(
    val match: CredentialPresentmentSetOptionMemberMatch,
    val documentId: String,
    val credentialId: String,
    val queryId: String?,
    val requestedClaims: Set<RequestedClaim>,
) {
    companion object {
        /** Build a [PresentationMatch] from a multipaz match, projecting the identity fields. */
        fun from(match: CredentialPresentmentSetOptionMemberMatch): PresentationMatch =
            PresentationMatch(
                match = match,
                documentId = match.credential.document.identifier,
                credentialId = match.credential.identifier,
                // OpenID4VP DCQL query id when the match originated from a DCQL request;
                // null otherwise (e.g. proximity ISO 18013-5). Used to distinguish two
                // matches that target the same physical credential via different queries
                // (multi-query DCQL with same doctype) — without this, downstream
                // deduplication by (documentId, credentialId) silently drops one match.
                queryId = (match.source as? CredentialMatchSourceOpenID4VP)
                    ?.credentialQuery?.id,
                requestedClaims = match.claims.keys,
            )
    }
}

/**
 * The user's per-match decision: which subset of [PresentationMatch.requestedClaims] to
 * actually disclose, plus the [KeyUnlockData] for signing.
 *
 * The controller turns a list of [PresentationSelection]s into a multipaz
 * `CredentialPresentmentSelection` by copying each [match] with `claims =
 * match.claims.filterKeys { it in selectedClaims }`, and into a
 * `Map<credentialId, KeyUnlockData>` by collecting non-null [keyUnlockData]s keyed on
 * `match.credential.identifier`.
 */
data class PresentationSelection(
    val match: CredentialPresentmentSetOptionMemberMatch,
    val documentId: String,
    val credentialId: String,
    val queryId: String?,
    val selectedClaims: Set<RequestedClaim>,
    val keyUnlockData: KeyUnlockData? = null,
)

/**
 * One concrete "way to satisfy the verifier's request" — the user picks exactly **one**
 * combination via the request screen's [HorizontalPager][androidx.compose.foundation.pager].
 *
 * Built by expanding the multipaz `CredentialPresentmentData` hierarchy
 * (`credentialSets → options → members → matches`) into a Cartesian product over the
 * `options` of each `credentialSet` (mirroring multipaz `Consent.kt`'s `generateCombinations`).
 * Each combination flattens its chosen options' members back into a single
 * [List]<[PresentationMatch]> — i.e. exactly the documents the wallet would disclose if the
 * user confirmed that page.
 *
 * Notes:
 *  - A request without `credential_sets` (e.g. plain ISO 18013-5, or an OpenID4VP request
 *    that doesn't use the DCQL alternatives feature) yields **one** combination — the same
 *    document set that the old flat list path would have produced.
 *  - For an `optional` credentialSet we also emit a combination where that set is omitted
 *    (matching multipaz's `optional ? options.size + 1 : options.size` row count).
 *  - When a member exposes multiple `matches` (the wallet holds several credentials of the
 *    same type), Phase 1 picks the first match. Picking within-member is a future refinement;
 *    multipaz uses a `FlipCard` for that, but the typical eudi-app verifier produces 1 match
 *    per member so this is rare in practice.
 *
 * @property matches the documents the wallet would disclose for this combination, in tree
 *   order (the same order multipaz produces).
 */
data class PresentationCombination(
    val matches: List<PresentationMatch>,
)
