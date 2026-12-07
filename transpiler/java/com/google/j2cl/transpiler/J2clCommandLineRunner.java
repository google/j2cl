/*
 * Copyright 2018 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.j2cl.common.SourceUtils.checkSourceFiles;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.google.j2cl.common.CommandLineParser;
import com.google.j2cl.common.CommandLineTool;
import com.google.j2cl.common.OutputUtils;
import com.google.j2cl.common.OutputUtils.Output;
import com.google.j2cl.common.Problems;
import com.google.j2cl.common.SourceUtils;
import com.google.j2cl.common.SourceUtils.FileInfo;
import com.google.j2cl.transpiler.backend.Backend;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import org.kohsuke.args4j.Argument;
import org.kohsuke.args4j.Option;

/** A javac-like command line driver for J2clTranspiler. */
public final class J2clCommandLineRunner extends CommandLineTool {

  @Argument(metaVar = "<source files>", required = true)
  List<Path> files = new ArrayList<>();

  @Option(
      name = "-classpath",
      aliases = "-cp",
      metaVar = "<path>",
      usage = "Specifies where to find user class files and annotation processors.",
      handler = CommandLineParser.MultiPathOptionHandler.class)
  List<Path> classPath = new ArrayList<>();

  @Option(
      name = "-system",
      metaVar = "<path>",
      usage = "Specifies the location of the system modules.")
  Path system;

  @Option(
      name = "-processor",
      metaVar = "<class>",
      usage = "Names of the annotation processors to run.")
  List<String> processors = new ArrayList<>();

  @Option(
      name = "-processorpath",
      metaVar = "<path>",
      usage = "Specifies where to find annotation processors.",
      handler = CommandLineParser.MultiPathOptionHandler.class)
  List<Path> processorPath = new ArrayList<>();

  @Option(
      name = "-nativesourcepath",
      metaVar = "<path>",
      usage = "Specifies where to find zip files containing native.js files for native methods.",
      handler = CommandLineParser.MultiPathOptionHandler.class)
  List<Path> nativeSourcePath = new ArrayList<>();

  @Option(
      name = "-d",
      metaVar = "<path>",
      usage = "Directory or zip into which to place compiled output.")
  Path output = Paths.get(".");

  @Option(
      name = "-libraryinfooutput",
      metaVar = "<path>",
      usage = "Specifies the file into which to place the call graph.")
  Path libraryInfoOutput;

  @Option(name = "-optimizeautovalue", usage = "Enables optimizations of AutoValue types.")
  boolean optimizeAutoValue = true;

  @Option(
      name = "-readablesourcemaps",
      usage = "Coerces generated source maps to human readable form.",
      hidden = true)
  boolean readableSourceMaps = false;

  @Option(
      name = "-generatekytheindexingmetadata",
      usage =
          "Generates Kythe indexing metadata and appends it onto the generated JavaScript files.",
      hidden = true)
  boolean generateKytheIndexingMetadata = false;

  @Option(
      name = "-backend",
      metaVar = "(CLOSURE | WASM | KOTLIN)",
      usage =
          "Select the backend to use: CLOSURE (default), WASM (experimental), KOTLIN"
              + " (experimental).",
      hidden = true)
  Backend backend = Backend.CLOSURE;

  @Option(
      name =
          "-experimentalenablejspecifysupportdonotenablewithoutjspecifystaticcheckingoryoumightcauseanoutage",
      usage =
          "Enables support for JSpecify semantics. Do not use if the code is not being actually"
              + " separately checked by a static checker. When these annotations applied the code"
              + " will mislead developers to think that a null check is unnecessary without the"
              + " compile time validation. Such misleading code has caused outages in the past for"
              + " products.",
      hidden = true)
  boolean enableJSpecifySupport = false;

  @Option(
      name = "-javacOptions",
      metaVar = "<option>",
      usage = "Options to pass to Javac.",
      hidden = true)
  List<String> javacOptions = new ArrayList<>();

  @Option(name = "-kotlincOptions", hidden = true)
  List<String> kotlincOptions = new ArrayList<>();

  @Option(name = "-generateWasmExport", hidden = true)
  List<String> wasmEntryPoints = new ArrayList<>();

  @Option(name = "-experimentalEnableWasmCustomDescriptorsJsInterop", hidden = true)
  boolean enableWasmCustomDescriptorsJsInterop = false;

  @Option(
      name = "-stripAnnotationName",
      metaVar = "<annotation>",
      usage = "The name(s) of annotations to strip.",
      hidden = true)
  List<String> strippedAnnotationNames = new ArrayList<>();

  @Option(
      name = "-klibs",
      metaVar = "<path>",
      usage = "Paths to cross-platform libraries in the .klib format.",
      handler = CommandLineParser.MultiPathOptionHandler.class)
  List<Path> dependencyKlibs = new ArrayList<>();

  @Option(
      name = "-friendKlibs",
      metaVar = "<path>",
      usage = "Paths to friend cross-platform libraries in the .klib format.",
      handler = CommandLineParser.MultiPathOptionHandler.class)
  List<Path> friendKlibs = new ArrayList<>();

  @Option(
      name = "-kotlinNativeFrameworkHeaderPath",
      metaVar = "<string>",
      usage = "Specifies the Kotlin/Native framework header to include in J2ObjC compat headers.",
      hidden = true)
  String kotlinNativeFrameworkHeaderPath = null;

  private J2clCommandLineRunner() {
    super("j2cl");
  }

  @VisibleForTesting
  J2clCommandLineRunner(Problems problems) {
    super("j2cl", problems);
  }

  @VisibleForTesting
  void executeForTesting(Collection<String> args) {
    var unused = super.execute(args, System.out);
  }

  @Override
  protected void run() {
    problems.abortIfCancelled();
    try (Output out = OutputUtils.initOutput(this.output, this.tempDir, problems)) {
      problems.abortIfCancelled();
      J2clTranspiler.transpile(createOptions(out), problems);
    }
  }

  private J2clTranspilerOptions createOptions(Output output) {
    checkSourceFiles(problems, files, ".java", ".srcjar", ".jar", ".kt");

    ImmutableList<FileInfo> allSources =
        SourceUtils.getAllSources(
                this.files.stream(), output.createTempDirectory("_source_jars"), problems)
            .collect(toImmutableList());
    problems.abortIfCancelled();

    ImmutableList<FileInfo> allNativeSources =
        SourceUtils.getAllSources(
                this.nativeSourcePath.stream(),
                output.createTempDirectory("_native_sources"),
                problems)
            .filter(p -> p.sourcePath().endsWith(".native.js"))
            .collect(toImmutableList());
    problems.abortIfCancelled();

    return J2clTranspilerOptions.builder()
        .setSources(allSources)
        .setNativeSources(allNativeSources)
        .setClasspaths(this.classPath)
        .setSystem(this.system)
        .setAnnotationProcessors(this.processors)
        // Fall back to classpath when processors are requested without an explicit -processorpath.
        .setAnnotationProcessorPath(
            this.processorPath.isEmpty() && !this.processors.isEmpty()
                ? this.classPath
                : this.processorPath)
        .setOutput(output)
        .setLibraryInfoOutput(this.libraryInfoOutput)
        .setEmitReadableLibraryInfo(false)
        .setEmitReadableSourceMap(this.readableSourceMaps)
        .setOptimizeAutoValue(this.optimizeAutoValue)
        .setGenerateKytheIndexingMetadata(this.generateKytheIndexingMetadata)
        .setBackend(this.backend)
        .setWasmEntryPointStrings(wasmEntryPoints)
        .setEnableWasmCustomDescriptorsJsInterop(this.enableWasmCustomDescriptorsJsInterop)
        .setNullMarkedSupported(this.enableJSpecifySupport)
        .setJavacOptions(javacOptions)
        .setKotlincOptions(kotlincOptions)
        .setStrippedAnnotationNames(strippedAnnotationNames)
        .setDependencyKlibs(this.dependencyKlibs)
        .setFriendKlibs(this.friendKlibs)
        .setObjCNamePrefix("J2kt")
        .setKotlinNativeFrameworkHeaderPath(kotlinNativeFrameworkHeaderPath)
        .build(problems);
  }

  /**
   * Entry point to programmatically run the transpiler.
   *
   * <p>Note: J2CL has no static state, but rather uses thread local variables. Because of this, the
   * compiler should be invoked on a different thread each time called from the same process.
   */
  public static int run(Collection<String> args, PrintStream stdErr) {
    return new J2clCommandLineRunner().execute(args, stdErr);
  }

  public static void main(String[] args) {
    System.exit(run(Arrays.asList(args), System.err));
  }
}
