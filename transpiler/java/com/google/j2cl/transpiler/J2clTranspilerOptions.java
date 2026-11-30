/*
 * Copyright 2015 Google Inc.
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
package com.google.j2cl.transpiler;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.j2cl.common.EntryPointPattern;
import com.google.j2cl.common.OutputUtils.Output;
import com.google.j2cl.common.Problems;
import com.google.j2cl.common.SourceUtils.FileInfo;
import com.google.j2cl.transpiler.backend.Backend;
import com.google.j2cl.transpiler.backend.BackendOptions;
import com.google.j2cl.transpiler.frontend.Frontend;
import com.google.j2cl.transpiler.frontend.common.FrontendOptions;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** Configuration for the transpiler. */
@AutoValue
public abstract class J2clTranspilerOptions implements FrontendOptions, BackendOptions {

  public abstract Frontend getFrontend();

  public abstract Backend getBackend();

  public static Builder builder() {
    return new AutoValue_J2clTranspilerOptions.Builder()
        .setOptimizeAutoValue(false)
        .setNullMarkedSupported(false)
        .setEnableWasmCustomDescriptors(false)
        .setEnableWasmCustomDescriptorsJsInterop(false);
  }

  @Override
  @Nullable
  public abstract ImmutableList<EntryPointPattern> getWasmEntryPointPatterns();

  @Override
  public abstract ImmutableList<String> getStrippedAnnotationNames();

  @Override
  @Nullable
  public abstract String getKotlinNativeFrameworkHeaderPath();

  @Override
  public Predicate<String> getSupportedAnnotationFilter() {
    return getBackend()::isSupportedAnnotation;
  }

  /** A Builder for J2clTranspilerOptions. */
  @AutoValue.Builder
  public abstract static class Builder {

    public abstract Builder setSources(List<FileInfo> infos);

    public abstract Builder setNativeSources(List<FileInfo> files);

    public abstract Builder setClasspaths(List<Path> entries);

    public abstract Builder setSystem(@Nullable Path jdkSystem);

    public abstract Builder setAnnotationProcessors(List<String> annotationProcessors);

    public abstract Builder setAnnotationProcessorPath(List<Path> annotationProcessorPath);

    public abstract Builder setOutput(Output output);

    public abstract Builder setTargetLabel(String targetLabel);

    public abstract Builder setLibraryInfoOutput(@Nullable Path path);

    public abstract Builder setSourceGenPath(Path path);

    public abstract Builder setClassGenPath(Path path);

    public abstract Builder setEmitReadableLibraryInfo(boolean b);

    public abstract Builder setEmitReadableSourceMap(boolean b);

    public abstract Builder setSourceMappingPathPrefix(String value);

    public abstract Builder setGenerateKytheIndexingMetadata(boolean b);

    public abstract Builder setOptimizeAutoValue(boolean b);

    abstract Builder setFrontend(Frontend frontend);

    public abstract Builder setBackend(Backend backend);

    public Builder setWasmEntryPointStrings(List<String> wasmEntryPoints) {
      return setWasmEntryPointPatterns(
          wasmEntryPoints.stream().map(EntryPointPattern::from).collect(toImmutableList()));
    }

    abstract Builder setWasmEntryPointPatterns(List<EntryPointPattern> entryPointSpecs);

    public abstract Builder setEnableWasmCustomDescriptors(boolean enableWasmCustomDescriptors);

    public abstract Builder setEnableWasmCustomDescriptorsJsInterop(
        boolean enableWasmCustomDescriptorsJsInterop);

    public abstract Builder setNullMarkedSupported(boolean isNullMarkedSupported);

    public abstract Builder setJavacOptions(List<String> javacOptions);

    public abstract Builder setKotlincOptions(List<String> kotlincOptions);

    public abstract Builder setDependencyKlibs(List<Path> dependencyKlibs);

    public abstract Builder setFriendKlibs(List<Path> friendKlibs);

    public abstract Builder setStrippedAnnotationNames(List<String> annotations);

    public abstract Builder setObjCNamePrefix(String objCNamePrefix);

    public abstract Builder setKotlinNativeFrameworkHeaderPath(@Nullable String header);

    abstract ImmutableList<FileInfo> getSources();

    abstract ImmutableList<FileInfo> getNativeSources();

    abstract Output getOutput();

    abstract Backend getBackend();

    abstract J2clTranspilerOptions autoBuild();

    public J2clTranspilerOptions build(Problems problems) {

      ImmutableList<FileInfo> allSources = getSources();
      ImmutableList<FileInfo> allJavaSources =
          allSources.stream()
              .filter(p -> p.sourcePath().endsWith(".java"))
              .collect(toImmutableList());

      ImmutableList<FileInfo> allKotlinSources =
          allSources.stream()
              .filter(p -> p.sourcePath().endsWith(".kt"))
              .collect(toImmutableList());

      if (!allJavaSources.isEmpty() && !allKotlinSources.isEmpty()) {
        throw new AssertionError(
            "Transpilation of Java and Kotlin files together is not supported yet.");
      }

      boolean hasKotlinSources = !allKotlinSources.isEmpty();
      // Set the sources explicitly since original sources can include non-java/kotlin files.
      setSources(hasKotlinSources ? allKotlinSources : allJavaSources);
      setFrontend(hasKotlinSources ? Frontend.KOTLIN : Frontend.JAVAC);

      setSourceGenPath(getOutput().createTempDirectory("_sourcegen"));
      // Resources generated by annotation processors are written to a separate directory so that
      // they are not mistaken for generated sources (e.g. .js and .native.js files).
      setClassGenPath(getOutput().createTempDirectory("_classgen"));

      J2clTranspilerOptions options = autoBuild();

      // Validate the entry point syntax.
      for (EntryPointPattern entryPointPattern : options.getWasmEntryPointPatterns()) {
        if (!entryPointPattern.isValid()) {
          problems.error(
              "Invalid entry point syntax in '%s'.",
              entryPointPattern.getEntryPointPatternString());
        }
      }

      // Do not allow native sources for WASM backend without custom descriptors JsInterop.
      ImmutableList<FileInfo> allNativeSources = getNativeSources();
      if (getBackend() == Backend.WASM
          && !options.getEnableWasmCustomDescriptorsJsInterop()
          && !allNativeSources.isEmpty()) {
        problems.error(
            "Native sources are not supported for WASM backend: %s",
            Iterables.transform(allNativeSources, f -> Path.of(f.originalPath()).getFileName()));
      }

      problems.abortIfHasErrors();

      checkState(!options.getEmitReadableLibraryInfo() || options.getLibraryInfoOutput() != null);
      return options;
    }
  }
}
