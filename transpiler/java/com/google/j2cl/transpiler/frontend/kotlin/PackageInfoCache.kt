/*
 * Copyright 2025 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler.frontend.kotlin

import com.google.j2cl.transpiler.frontend.common.PackageInfo
import org.jetbrains.kotlin.load.kotlin.VirtualFileFinder
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * A cache for information on package-info files that are needed for transpilation, like JsInterop
 * annotations.
 */
internal class PackageInfoCache(private val classFinder: VirtualFileFinder) {

  // Packages without a package-info.class map to PackageInfo.DEFAULT so that misses are cached too.
  private val packageInfoByName = HashMap<String, PackageInfo>()

  internal fun getJsNamespace(packageName: String): String? =
    packageInfoByName
      .getOrPut(packageName) { findPackageInfo(packageName) ?: PackageInfo.DEFAULT }
      .jsNamespace

  private fun findPackageInfo(packageName: String): PackageInfo? {
    // Delegate to kotlinc's already-warm JvmDependenciesIndex via VirtualFileFinder so we reuse its
    // package index instead of re-walking classpath roots. As in javac, the first match in
    // classpath order wins.
    val file =
      classFinder.findVirtualFileWithHeader(ClassId(FqName(packageName), PACKAGE_INFO_NAME))
        ?: return null
    if (file.isDirectory) {
      return null
    }
    return file.inputStream.use { PackageInfo.read(it) }
  }

  companion object {
    private val PACKAGE_INFO_NAME = Name.identifier("package-info")
  }
}
