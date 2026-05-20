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

package eu.europa.ec.corelogic.model

import eu.europa.ec.corelogic.extension.toClaimPath
import eu.europa.ec.corelogic.model.ClaimPathDomain.Companion.isPrefixOf
import eu.europa.ec.corelogic.model.ClaimPathDomain.Companion.toStoragePath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.multipaz.request.JsonRequestedClaim
import org.multipaz.request.MdocRequestedClaim

class TestClaimPath {

    private fun sdJwt(path: List<String>) = JsonRequestedClaim(
        vctValues = listOf("vct"),
        claimPath = JsonArray(path.map { JsonPrimitive(it) }),
    )

    /**
     * Build an [JsonRequestedClaim] from raw [JsonElement]s, so wildcard ([JsonNull]) and
     * array-index ([JsonPrimitive] integer) path elements can be expressed verbatim — the
     * string-only [sdJwt] helper would coerce both to strings and obscure the type.
     */
    private fun sdJwtRaw(path: List<JsonElement>) = JsonRequestedClaim(
        vctValues = listOf("vct"),
        claimPath = JsonArray(path),
    )

    private fun mdoc(namespace: String, elementIdentifier: String) = MdocRequestedClaim(
        docType = "doctype",
        namespaceName = namespace,
        dataElementName = elementIdentifier,
        intentToRetain = false,
    )

    @Test
    fun `SdJwt - prefix match with deeper nesting`() {
        val requested1 = sdJwt(listOf("address")).toClaimPath()
        val requested2 = sdJwt(listOf("address", "formatted")).toClaimPath()

        val available1 = sdJwt(listOf("address", "country")).toClaimPath()
        val available2 = sdJwt(listOf("address", "street")).toClaimPath()
        val available3 = sdJwt(listOf("address", "street", "number")).toClaimPath()
        val available4 = sdJwt(listOf("addressA", "street")).toClaimPath()
        val available5 = sdJwt(listOf("addres", "street")).toClaimPath()
        val available6 = sdJwt(listOf("address", "formattedNo")).toClaimPath()

        assertTrue(requested1.isPrefixOf(available1))
        assertTrue(requested1.isPrefixOf(available2))
        assertTrue(requested1.isPrefixOf(available3))
        assertFalse(requested1.isPrefixOf(available4))
        assertFalse(requested1.isPrefixOf(available5))
        assertFalse(requested2.isPrefixOf(available6))
    }

    @Test
    fun `SdJwt - exact match returns true`() {
        val requested1 = sdJwt(listOf("family_name")).toClaimPath()
        val requested2 = sdJwt(listOf("family_name", "birth")).toClaimPath()

        val available1 = sdJwt(listOf("family_name")).toClaimPath()
        val available2 = sdJwt(listOf("family_name", "birth")).toClaimPath()

        assertTrue(requested1.isPrefixOf(available1))
        assertTrue(requested1.isPrefixOf(available2))
        assertFalse(requested2.isPrefixOf(available1))
        assertTrue(requested2.isPrefixOf(available2))
    }

    @Test
    fun `SdJwt - non-prefix should return false`() {
        val requested1 = sdJwt(listOf("family_name")).toClaimPath()
        val requested2 = sdJwt(listOf("family_name_birth")).toClaimPath()

        val available1 = sdJwt(listOf("family_name_birth")).toClaimPath()
        val available2 = sdJwt(listOf("family_name")).toClaimPath()

        assertFalse(requested1.isPrefixOf(available1))
        assertFalse(requested2.isPrefixOf(available2))
    }

    @Test
    fun `SdJwt - partial match but diverges deeper`() {
        val requested = sdJwt(listOf("claim1", "claim1_a", "claim1_b")).toClaimPath()

        val match1 = sdJwt(listOf("claim1", "claim1_a", "claim1_b", "claim1_c")).toClaimPath()
        val match2 = sdJwt(listOf("claim1", "claim1_a", "claim1_b", "claim2_c")).toClaimPath()
        val nonMatch =
            sdJwt(listOf("claim1", "claim1_a", "claim33_b", "claim2_c")).toClaimPath()

        assertTrue(requested.isPrefixOf(match1))
        assertTrue(requested.isPrefixOf(match2))
        assertFalse(requested.isPrefixOf(nonMatch))
    }

    @Test
    fun `SdJwt - requested path longer than available returns false`() {
        val requested = sdJwt(listOf("a", "b", "c")).toClaimPath()
        val available = sdJwt(listOf("a", "b")).toClaimPath()

        assertFalse(requested.isPrefixOf(available))
    }

    @Test
    fun `MsoMdoc - exact match`() {
        val requested = mdoc("ns", "family_name").toClaimPath()
        val available = mdoc("ns", "family_name").toClaimPath()

        assertTrue(requested.isPrefixOf(available))
    }

    @Test
    fun `MsoMdoc - partial match`() {
        val requested = mdoc("ns", "family_name").toClaimPath()
        val available = mdoc("ns", "family_name_birth").toClaimPath()

        assertFalse(requested.isPrefixOf(available))
    }

    @Test
    fun `MsoMdoc - different identifiers`() {
        val requested = mdoc("ns", "name").toClaimPath()
        val available = mdoc("ns", "surname").toClaimPath()

        assertFalse(requested.isPrefixOf(available))
    }

    @Test
    fun `MsoMdoc - different namespace`() {
        val requested = mdoc("ns1", "family_name").toClaimPath()
        val available = mdoc("ns2", "family_name").toClaimPath()

        assertFalse(requested.isPrefixOf(available))
    }

    @Test
    fun `MsoMdoc - namespace as prefix of sdjwt path`() {
        val msoClaimPath = mdoc("address", "city").toClaimPath()
        val sdjwtClaimPath = sdJwt(listOf("address", "city")).toClaimPath()

        assertFalse(msoClaimPath.isPrefixOf(sdjwtClaimPath))
        assertFalse(sdjwtClaimPath.isPrefixOf(msoClaimPath))
    }

    // ── toStoragePath ────────────────────────────────────────────────────────────
    //
    // Per SD-JWT VC Claim Path Pointer semantics (cross-referenced from OpenID4VP §7),
    // `null` is the AllArrayElements wildcard and an integer is an array index. Both
    // operators navigate INTO an array's contents. The wallet stores arrays as a single
    // `SdJwtVcClaim`, so for storage-level matching we truncate at the first such element.

    /**
     * Trailing wildcard — the canonical case from a verifier asking for "all entries of
     * the nationalities array". The storage targets just `["nationalities"]`.
     */
    @Test
    fun `toStoragePath truncates trailing AllArrayElements wildcard`() {
        val requested = sdJwtRaw(
            listOf(JsonPrimitive("nationalities"), JsonNull),
        ).toClaimPath()

        val truncated = requested.toStoragePath()

        assertEquals(listOf("nationalities"), truncated.value)
        assertEquals(requested.type, truncated.type)
    }

    /**
     * Wildcard in the middle of a path (e.g. "for each entry of `addresses`, the `city`")
     * — also truncated at the first wildcard, because navigation past it is no longer a
     * choice BETWEEN storage claims, it's navigation INTO the matched array's contents.
     */
    @Test
    fun `toStoragePath truncates at non-trailing AllArrayElements wildcard`() {
        val requested = sdJwtRaw(
            listOf(JsonPrimitive("addresses"), JsonNull, JsonPrimitive("city")),
        ).toClaimPath()

        val truncated = requested.toStoragePath()

        assertEquals(listOf("addresses"), truncated.value)
    }

    /**
     * An explicit array-index element (e.g. `nationalities[0]`) is also storage-navigation
     * INTO the array — must be truncated the same as a wildcard.
     */
    @Test
    fun `toStoragePath truncates at array-index element`() {
        val requested = sdJwtRaw(
            listOf(JsonPrimitive("nationalities"), JsonPrimitive(0)),
        ).toClaimPath()

        val truncated = requested.toStoragePath()

        assertEquals(listOf("nationalities"), truncated.value)
    }

    /**
     * A path of only `Claim` elements is not navigating into any array — it must be
     * returned unchanged (and ideally as the same instance for cheap call sites).
     */
    @Test
    fun `toStoragePath returns unchanged for plain Claim-only path`() {
        val path = sdJwt(listOf("address", "city")).toClaimPath()

        val truncated = path.toStoragePath()

        assertSame(
            "Paths with no wildcard/index elements should not be reallocated",
            path,
            truncated,
        )
    }

    /**
     * A single-element claim path also has nothing to truncate.
     */
    @Test
    fun `toStoragePath returns unchanged for single-element path`() {
        val path = sdJwt(listOf("family_name")).toClaimPath()

        val truncated = path.toStoragePath()

        assertSame(path, truncated)
    }

    /**
     * The behaviour combines naturally with [isPrefixOf]: the truncated requested path
     * must match the verifier's intent against the wallet's single-claim storage path —
     * this is exactly the failing case observed in the UI before the fix.
     */
    @Test
    fun `toStoragePath plus isPrefixOf matches storage path of array claim`() {
        val requested = sdJwtRaw(
            listOf(JsonPrimitive("nationalities"), JsonNull),
        ).toClaimPath().toStoragePath()
        val available = sdJwt(listOf("nationalities")).toClaimPath()

        assertTrue(
            "Verifier asking ['nationalities', null] must target storage ['nationalities']",
            requested.isPrefixOf(available),
        )
    }
}
