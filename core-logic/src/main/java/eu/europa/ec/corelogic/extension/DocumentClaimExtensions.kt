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

package eu.europa.ec.corelogic.extension

import eu.europa.ec.corelogic.model.ClaimPathDomain
import eu.europa.ec.corelogic.model.ClaimType
import eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement
import eu.europa.ec.eudi.wallet.document.format.DocumentClaim
import eu.europa.ec.eudi.wallet.document.format.MsoMdocClaim
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcClaim

/**
 * Polymorphic string identifier for a [DocumentClaim], for UI keys / look-ups that
 * pre-date the typed [ClaimPathElement] model:
 *
 *  - [SdJwtVcClaim] -> `pathElement.toString()` (object keys verbatim, array indices as
 *    their integer string, [ClaimPathElement.AllArrayElements] as the literal `"null"`).
 *  - [MsoMdocClaim] -> `dataElementName`.
 */
val DocumentClaim.identifierString: String
    get() = when (this) {
        is SdJwtVcClaim -> pathElement.toString()
        is MsoMdocClaim -> dataElementName
    }

/**
 * Recursively expands a [DocumentClaim] into the list of leaf paths the wallet stores
 * for it, with each path element typed per OpenID4VP §7.1.
 *
 * For [SdJwtVcClaim]s:
 *  - The claim's own [SdJwtVcClaim.pathElement] is appended to [parentPath].
 *  - When the claim has no [SdJwtVcClaim.children], the resulting path is a leaf.
 *  - Otherwise we recurse into every child — including children whose value is a
 *    `Collection<*>` such as a `nationalities` array, where the children carry typed
 *    [ClaimPathElement.ArrayElement] entries. Per-element addressing therefore appears
 *    end-to-end in the path list.
 *
 * For [MsoMdocClaim]s, the path is a single [ClaimPathElement.Claim] holding the
 * `dataElementName`; the namespace is carried in [ClaimType.MsoMdoc].
 */
fun DocumentClaim.toClaimPaths(
    parentPath: List<ClaimPathElement> = emptyList()
): List<ClaimPathDomain> {
    return when (this) {
        is SdJwtVcClaim -> {
            val currentPath: List<ClaimPathElement> = parentPath + this.pathElement
            if (children.isEmpty()) {
                listOf(ClaimPathDomain(value = currentPath, type = ClaimType.SdJwtVc))
            } else {
                children.flatMap { child ->
                    child.toClaimPaths(currentPath)
                }
            }
        }

        is MsoMdocClaim -> {
            listOf(
                ClaimPathDomain(
                    value = listOf(ClaimPathElement.Claim(this.dataElementName)),
                    type = ClaimType.MsoMdoc(this.nameSpace)
                )
            )
        }
    }
}
