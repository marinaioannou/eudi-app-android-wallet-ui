/*
 * Copyright (c) 2023 European Commission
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

import eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement
import eu.europa.ec.eudi.wallet.document.NameSpace

sealed interface ClaimType {
    data object SdJwtVc : ClaimType
    data class MsoMdoc(val namespace: NameSpace) : ClaimType

    data object Unknown : ClaimType
}

/**
 * Typed claim path used by the request screen.
 *
 * The path is a list of [ClaimPathElement]s, matching the OpenID4VP §7.1 claim path
 * pointer model. Three element kinds:
 *
 *  - [ClaimPathElement.Claim] — object key (e.g. `"family_name"`).
 *  - [ClaimPathElement.ArrayElement] — array index (e.g. `0`).
 *  - [ClaimPathElement.AllArrayElements] — wildcard `null` (match every index).
 *
 * `mso_mdoc` paths always carry a single [ClaimPathElement.Claim] (the data element
 * name); the namespace is held by [type].
 */
data class ClaimPathDomain(
    val value: List<ClaimPathElement>,
    val type: ClaimType,
) {

    companion object {
        const val PATH_SEPARATOR = ","

        fun toElementIdentifier(itemId: String): String {
            return itemId
                .split(PATH_SEPARATOR)
                .drop(2)
                .first()
        }

        fun toNameSpace(itemId: String): NameSpace {
            return itemId
                .split(PATH_SEPARATOR)
                .drop(1)
                .first()
        }

        fun toSdJwtVcPath(itemId: String): List<String> {
            return itemId
                .split(PATH_SEPARATOR)
                .drop(1)
        }

        fun List<ClaimPathElement>.toClaimPathDomain(type: ClaimType): ClaimPathDomain {
            return ClaimPathDomain(value = this, type = type)
        }

        /**
         * Inverse of [toId] — parse a UI item id back into a typed [ClaimPathDomain] so
         * the round trip between request UI selections and DCQL requested claims can use
         * wildcard-aware [matches] instead of raw string equality.
         *
         * Encoding rules mirror [toId]:
         *  - First token is the doc id; rejected here if it doesn't match [docId].
         *  - For [ClaimType.MsoMdoc], the next token is the namespace (validated against
         *    [ClaimType.MsoMdoc.namespace]); the remaining tokens form the path.
         *  - For [ClaimType.SdJwtVc], every token after the doc id is a path element.
         *
         * Token-to-element rules (heuristic, mirroring [ClaimPathElement.toString]):
         *  - `"null"` -> [ClaimPathElement.AllArrayElements] (the wildcard).
         *  - all-digit token -> [ClaimPathElement.ArrayElement].
         *  - anything else -> [ClaimPathElement.Claim].
         *
         * Returns `null` when the id does not belong to [docId] or to [type].
         */
        fun parseFromId(itemId: String, docId: String, type: ClaimType): ClaimPathDomain? {
            val tokens = itemId.split(PATH_SEPARATOR)
            if (tokens.firstOrNull() != docId) return null
            val pathTokens = when (type) {
                is ClaimType.MsoMdoc -> {
                    if (tokens.size < 3 || tokens[1] != type.namespace) return null
                    tokens.drop(2)
                }
                is ClaimType.SdJwtVc -> tokens.drop(1)
                is ClaimType.Unknown -> return null
            }
            val pathElements = pathTokens.map { token ->
                when {
                    token == "null" -> ClaimPathElement.AllArrayElements
                    token.toIntOrNull() != null -> ClaimPathElement.ArrayElement(token.toInt())
                    else -> ClaimPathElement.Claim(token)
                }
            }
            return ClaimPathDomain(value = pathElements, type = type)
        }

        /**
         * Returns `true` when this path *matches* [other], honouring OpenID4VP §7.1:
         *
         *  - [ClaimPathElement.Claim] (string key) matches the same key only.
         *  - [ClaimPathElement.ArrayElement] (integer index) matches the same index only.
         *  - [ClaimPathElement.AllArrayElements] (the `null` wildcard) matches **any**
         *    [ClaimPathElement.ArrayElement].
         *
         * The match is hierarchical: any position the two paths share must match
         * element-by-element. An emitted path that is *shorter* than the request still
         * counts as a match — necessary so that an ancestor storage claim is released
         * together with the targeted child. Conversely an emitted path that is *longer*
         * than the request also matches — the targeted node is released together with
         * every descendant.
         *
         * Examples:
         * ```
         * ["nationalities", 0]               matches ["nationalities"]                 → true  (ancestor)
         * ["nationalities", 0]               matches ["nationalities", 0]              → true  (exact)
         * ["nationalities", 0]               matches ["nationalities", 1]              → false (sibling)
         * ["nationalities", null]            matches ["nationalities", 0]              → true  (wildcard)
         * ["nationalities", null]            matches ["nationalities", 1]              → true  (wildcard)
         * ["addresses", null, "city"]        matches ["addresses", 0, "city"]          → true
         * ["addresses", null, "city"]        matches ["addresses", 0, "street"]        → false
         * ```
         */
        fun ClaimPathDomain.matches(other: ClaimPathDomain): Boolean {
            if (type != other.type) return false
            val common = minOf(value.size, other.value.size)
            for (i in 0 until common) {
                if (!elementMatches(value[i], other.value[i])) return false
            }
            return true
        }

        private fun elementMatches(a: ClaimPathElement, b: ClaimPathElement): Boolean = when (a) {
            ClaimPathElement.AllArrayElements -> b is ClaimPathElement.ArrayElement
            is ClaimPathElement.ArrayElement -> b is ClaimPathElement.ArrayElement && a.index == b.index
            is ClaimPathElement.Claim -> b is ClaimPathElement.Claim && a.name == b.name
        }
    }

    val joined: String
        get() = value.joinToString(PATH_SEPARATOR) { it.toString() }

    fun toId(docId: String): String {
        val namespaceOrNull: String? = when (type) {
            is ClaimType.MsoMdoc -> type.namespace
            is ClaimType.SdJwtVc -> null
            is ClaimType.Unknown -> null
        }

        val finalId: String = buildList {
            add(docId)
            namespaceOrNull?.let { safeNamespace ->
                add(safeNamespace)
            }
            addAll(value.map { it.toString() })
        }.joinToString(separator = PATH_SEPARATOR)

        return finalId
    }
}
