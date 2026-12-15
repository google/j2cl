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
import com.intellij.openapi.vfs.VirtualFile

/**
 * A cache for information on package-info files that are needed for transpilation, like JsInterop
 * annotations.
 */
internal class PackageInfoCache(private val classpath: List<VirtualFile>) {

  // Packages without a package-info.class map to PackageInfo.DEFAULT so that misses are cached too.
  private val packageInfoByName = HashMap<String, PackageInfo>()

  // Caches the classpath directories of each queried package and its parent packages (similar to
  // kotlinc's JvmDependenciesIndex), so shared prefixes such as com.google are resolved once
  // instead of re-walking all classpath roots on every lookup.
  private val dirsByPackage = HashMap<String, List<VirtualFile>>()

  internal fun getJsNamespace(packageName: String): String? =
    packageInfoByName
      .getOrPut(packageName) { findPackageInfo(packageName) ?: PackageInfo.DEFAULT }
      .jsNamespace

  private fun findPackageInfo(packageName: String): PackageInfo? {
    // package-info.class lives directly in its package directory. As in javac, the first match in
    // classpath order wins.
    for (dir in getPackageDirs(packageName)) {
      val file = dir.findChild("package-info.class") ?: continue
      if (!file.isDirectory) {
        return file.inputStream.use { PackageInfo.read(it) }
      }
    }
    return null
  }

  private fun getPackageDirs(packageName: String): List<VirtualFile> {
    if (packageName.isEmpty()) {
      return classpath
    }
    return dirsByPackage.getOrPut(packageName) {
      val lastDot = packageName.lastIndexOf('.')
      val parentPackageName = if (lastDot < 0) "" else packageName.substring(0, lastDot)
      val simpleName = packageName.substring(lastDot + 1)
      getPackageDirs(parentPackageName).mapNotNull { dir ->
        dir.findChild(simpleName)?.takeIf { it.isDirectory }
      }
    }
  }
}
