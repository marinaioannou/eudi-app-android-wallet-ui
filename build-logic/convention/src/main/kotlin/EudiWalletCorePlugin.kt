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

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import project.convention.logic.libs

class EudiWalletCorePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("kotlinx-serialization")
                apply("project.wallet.storage")
            }
            dependencies {
                add("api", libs.findLibrary("eudi.wallet.core").get())
                // Runtime provider for the AndroidX Credentials Registry used by
                // wallet-core's DCAPI implementation. The wallet-core library deliberately
                // does not bundle this dependency to leave the choice of provider to the
                // consumer app (e.g. AOSP/non-GMS builds may omit it).
                add(
                    "implementation",
                    libs.findLibrary("androidx.credentials.registry.provider.play.services").get()
                )
            }
        }
    }
}