/*
 * Copyright (c) 2023-2025 European Commission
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
import eu.europa.ec.corelogic.model.ClaimPathDomain.Companion.toClaimPathDomain
import eu.europa.ec.corelogic.model.ClaimType
import eu.europa.ec.eudi.sdjwt.vc.ClaimPathElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.multipaz.request.JsonRequestedClaim
import org.multipaz.request.MdocRequestedClaim
import org.multipaz.request.RequestedClaim

/**
 * Maps a [RequestedClaim] to the [ClaimPathDomain] used by the request UI.
 *
 *  - [MdocRequestedClaim] → single [ClaimPathElement.Claim] for the data element name;
 *    the namespace is carried in [ClaimType.MsoMdoc].
 *  - [JsonRequestedClaim] → element-typed path mirroring [JsonRequestedClaim.claimPath]:
 *    string primitives become [ClaimPathElement.Claim], integer primitives become
 *    [ClaimPathElement.ArrayElement], and [JsonNull] becomes
 *    [ClaimPathElement.AllArrayElements]. Typed elements let the UI tell
 *    `nationalities[0]` (one entry) apart from `nationalities` (the whole array).
 */
fun RequestedClaim.toClaimPath(): ClaimPathDomain = when (this) {
    is MdocRequestedClaim -> listOf(ClaimPathElement.Claim(dataElementName))
        .toClaimPathDomain(type = ClaimType.MsoMdoc(namespace = namespaceName))

    is JsonRequestedClaim -> claimPath
        .map { element ->
            when {
                element is JsonNull -> ClaimPathElement.AllArrayElements
                element is JsonPrimitive && element.isString ->
                    ClaimPathElement.Claim(element.content)
                element is JsonPrimitive -> {
                    val index = element.intOrNull
                        ?: error("Numeric claim path element is not a valid integer: $element")
                    ClaimPathElement.ArrayElement(index)
                }
                else -> error("Unsupported claim path element: $element")
            }
        }
        .toClaimPathDomain(type = ClaimType.SdJwtVc)
}
