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
package com.google.j2cl.transpiler.backend.closure;

import static com.google.common.base.Preconditions.checkArgument;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.common.collect.ImmutableSet;
import com.google.j2cl.common.OutputUtils;
import com.google.j2cl.common.OutputUtils.Output;
import com.google.j2cl.common.Problems;
import com.google.j2cl.common.Problems.FatalError;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.SourceUtils.FileInfo;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.backend.common.ReadableSourceMapGenerator;
import com.google.j2cl.transpiler.backend.common.SourceFile;
import com.google.j2cl.transpiler.backend.common.SourceMapGenerator;
import com.google.j2cl.transpiler.backend.common.Utf8ByteOffsetConverter;
import com.google.j2cl.transpiler.backend.libraryinfo.LibraryInfoBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * The OutputGeneratorStage contains all necessary information for generating the JavaScript output
 * and source map files for the transpiler. It is responsible for pulling in native sources and then
 * generating header, implementation and sourcemap files for each Java Type.
 */
public class OutputGeneratorStage {
  private final List<FileInfo> nativeJavaScriptFiles;
  private final Problems problems;
  private final Output output;
  private final Path libraryInfoOutputPath;
  private final Path sourceGenPath;
  private final boolean shouldGenerateReadableSourceMaps;
  private final boolean shouldGenerateReadableLibraryInfo;
  private final boolean generateKytheIndexingMetadata;

  public OutputGeneratorStage(
      List<FileInfo> nativeJavaScriptFiles,
      Output output,
      Path libraryInfoOutputPath,
      Path sourceGenPath,
      boolean shouldGenerateReadableLibraryInfo,
      boolean shouldGenerateReadableSourceMaps,
      boolean generateKytheIndexingMetadata,
      Problems problems) {
    this.nativeJavaScriptFiles = nativeJavaScriptFiles;
    this.output = output;
    this.libraryInfoOutputPath = libraryInfoOutputPath;
    this.sourceGenPath = sourceGenPath;
    this.shouldGenerateReadableLibraryInfo = shouldGenerateReadableLibraryInfo;
    this.shouldGenerateReadableSourceMaps = shouldGenerateReadableSourceMaps;
    this.generateKytheIndexingMetadata = generateKytheIndexingMetadata;
    this.problems = problems;
  }

  public void generateOutputs(Library library) {

    NativeJavaScriptFileResolver nativeJavaScriptFileResolver =
        NativeJavaScriptFileResolver.create(nativeJavaScriptFiles, sourceGenPath, problems);
    LibraryInfoBuilder libraryInfoBuilder = new LibraryInfoBuilder();
    // Code can be emitted in a different file than the one it was written in (e.g. Kotlin inline
    // functions or inlined AutoValue implementations), so Kythe metadata can refer to any source
    // file in the library.
    Map<FileInfo, Utf8ByteOffsetConverter> byteOffsetConverterBySourceFile = new HashMap<>();
    if (generateKytheIndexingMetadata) {
      for (CompilationUnit compilationUnit : library.getCompilationUnits()) {
        if (!compilationUnit.isSynthetic()) {
          byteOffsetConverterBySourceFile.computeIfAbsent(
              compilationUnit.getFileInfo(), this::createByteOffsetConverter);
        }
      }
    }

    for (CompilationUnit compilationUnit : library.getCompilationUnits()) {
      problems.abortIfCancelled();

      for (Type type : compilationUnit.getTypes()) {
        List<Import> imports = ImportGatherer.gatherImports(type);
        JavaScriptImplGenerator jsImplGenerator =
            new JavaScriptImplGenerator(problems, type, imports);

        String typeRelativePath = getPackageRelativePath(type.getDeclaration());

        NativeJavaScriptFile matchingNativeFile =
            nativeJavaScriptFileResolver.getMatchingNativeFile(compilationUnit, type);

        if (matchingNativeFile != null) {
          jsImplGenerator.setNativeSource(matchingNativeFile);

          // Copy native js file to output.
          output.write(
              matchingNativeFile.getFileInfo().targetPath(), matchingNativeFile.getContent());
        }

        String javaScriptImplementationSource = jsImplGenerator.renderOutput();

        JavaScriptHeaderGenerator jsHeaderGenerator =
            new JavaScriptHeaderGenerator(problems, type, imports);
        String javaScriptHeaderSource = jsHeaderGenerator.renderOutput();

        String sourceMap =
            renderSourceMap(compilationUnit, type, jsImplGenerator.getSourceMappings());

        if (sourceMap != null) {
          javaScriptImplementationSource +=
              String.format(
                  "%n//# sourceMappingURL=%s\n",
                  type.getDeclaration().getSimpleBinaryName() + SOURCE_MAP_SUFFIX);
          output.write(typeRelativePath + SOURCE_MAP_SUFFIX, sourceMap);
        }
        if (shouldGenerateReadableSourceMaps && !compilationUnit.isSynthetic()) {
          outputReadableSourceMap(
              compilationUnit,
              type,
              javaScriptImplementationSource,
              jsImplGenerator.getSourceMappings(),
              matchingNativeFile);
        }

        // Kythe expects this metadata payload to be the last line of the file, so must be the last.
        if (generateKytheIndexingMetadata) {
          // Inline metadata so that Kythe can create edges between these files and the Java source
          // files.
          javaScriptHeaderSource +=
              renderKytheIndexingMetadata(
                  jsHeaderGenerator.getSourceMappings(),
                  byteOffsetConverterBySourceFile,
                  Utf8ByteOffsetConverter.create(javaScriptHeaderSource));
          javaScriptImplementationSource +=
              renderKytheIndexingMetadata(
                  jsImplGenerator.getSourceMappings(),
                  byteOffsetConverterBySourceFile,
                  Utf8ByteOffsetConverter.create(javaScriptImplementationSource));
        }

        String implRelativePath = typeRelativePath + jsImplGenerator.getSuffix();
        output.write(implRelativePath, javaScriptImplementationSource);

        String headerRelativePath = typeRelativePath + jsHeaderGenerator.getSuffix();
        output.write(headerRelativePath, javaScriptHeaderSource);

        problems.abortIfCancelled();

        if (libraryInfoOutputPath != null || shouldGenerateReadableLibraryInfo) {
          libraryInfoBuilder.addType(
              type,
              headerRelativePath,
              implRelativePath,
              jsImplGenerator.getOutputSourceInfoByMember());
          problems.abortIfCancelled();
        }
      }

      if (!compilationUnit.isSynthetic()) {
        // Copy java sources to output.
        output.copyFile(
            compilationUnit.getFileInfo().sourcePath(), compilationUnit.getPackageRelativePath());
      }
    }
    problems.abortIfCancelled();

    if (shouldGenerateReadableLibraryInfo) {
      output.write("library_info_debug.json", libraryInfoBuilder.toJson(problems));
    }

    if (libraryInfoOutputPath != null) {
      OutputUtils.writeToFile(libraryInfoOutputPath, libraryInfoBuilder.toByteArray(), problems);
    }

    // Error if any of the native implementation files were not used or are not supported.
    nativeJavaScriptFileResolver.validate(problems);
  }

  private static final String SOURCE_MAP_SUFFIX = ".js.map";

  private static final String READABLE_MAPPINGS_SUFFIX = ".js.mappings";

  private String renderKytheIndexingMetadata(
      Map<SourcePosition, SourcePosition> inputSourcePositionByOutputSourcePosition,
      Map<FileInfo, Utf8ByteOffsetConverter> byteOffsetConverterBySourceFile,
      Utf8ByteOffsetConverter javascriptByteOffsetConverter) {
    KytheIndexingMetadata metadata = new KytheIndexingMetadata();

    for (var entry : inputSourcePositionByOutputSourcePosition.entrySet()) {
      SourcePosition inputSourcePosition = entry.getValue();
      SourcePosition javaScriptSourcePosition = entry.getKey();

      if (!inputSourcePosition.hasValidPositions()
          || !javaScriptSourcePosition.hasValidPositions()) {
        continue;
      }

      // Skip if the source position is not in a source file of this library.
      FileInfo inputSourceFileInfo = inputSourcePosition.getFileInfo();
      Utf8ByteOffsetConverter inputSourceByteOffsetConverter =
          byteOffsetConverterBySourceFile.get(inputSourceFileInfo);
      if (inputSourceByteOffsetConverter == null) {
        continue;
      }

      int inputStartOffset = inputSourcePosition.getStartFilePosition().getCharOffset();
      int inputEndOffset = inputSourcePosition.getEndFilePosition().getCharOffset();

      // The FilePositions only give us the char offsets, but Kythe expects byte offsets.
      try {
        inputStartOffset = inputSourceByteOffsetConverter.getByteOffset(inputStartOffset);
        inputEndOffset = inputSourceByteOffsetConverter.getByteOffset(inputEndOffset);
      } catch (IndexOutOfBoundsException ex) {
        // TODO(b/267492636): Some positions from inlined Kotlin code are relative to the file the
        //   code was inlined from but refer to the file it was inlined into. Skip the ones that
        //   are detectably out of range.
        continue;
      }

      metadata.addAnchorAnchor(
          inputStartOffset,
          inputEndOffset,
          javascriptByteOffsetConverter.getByteOffset(
              javaScriptSourcePosition.getStartFilePosition().getCharOffset()),
          javascriptByteOffsetConverter.getByteOffset(
              javaScriptSourcePosition.getEndFilePosition().getCharOffset()),
          /* sourceCorpus= */ null,
          inputSourceFileInfo.originalPath(),
          /* sourceRoot= */ null);
    }

    return String.format("%n// kythe.proto.metadata.GeneratedCodeInfo: %s", metadata.toJson());
  }

  @Nullable
  private Utf8ByteOffsetConverter createByteOffsetConverter(FileInfo fileInfo) {
    try {
      return Utf8ByteOffsetConverter.create(
          Files.readString(Path.of(fileInfo.sourcePath()), UTF_8));
    } catch (IOException exception) {
      problems.fatal(FatalError.CANNOT_OPEN_FILE, fileInfo.sourcePath());
      return null;
    }
  }

  @Nullable
  private String renderSourceMap(
      CompilationUnit compilationUnit,
      Type type,
      Map<SourcePosition, SourcePosition> javaSourcePositionByOutputSourcePosition) {
    // Don't emit source maps for synthetic units. Synthetic CUs don't have a source file associated
    // with them so the call to get their FileInfo would fail below.
    if (compilationUnit.isSynthetic()) {
      return null;
    }

    try {
      return SourceMapGenerator.generateSourceMaps(
          compilationUnit.getFileInfo(),
          type.getDeclaration().getSimpleBinaryName() + SOURCE_MAP_SUFFIX,
          javaSourcePositionByOutputSourcePosition);
    } catch (IOException e) {
      problems.fatal(FatalError.CANNOT_WRITE_FILE, e.getMessage());
      return null;
    }
  }

  private void outputReadableSourceMap(
      CompilationUnit j2clUnit,
      Type type,
      String javaScriptImplementationFileContents,
      Map<SourcePosition, SourcePosition> javaSourcePositionByOutputSourcePosition,
      NativeJavaScriptFile nativeJavaScriptFile) {
    checkArgument(
        !j2clUnit.isSynthetic(), "Cannot generate sourcemap for synthetic CompilationUnit");
    var sourceFilesBuilder =
        ImmutableSet.<SourceFile>builder().add(SourceFile.from(j2clUnit.getFileInfo()));
    if (nativeJavaScriptFile != null) {
      sourceFilesBuilder.add(nativeJavaScriptFile);
    }
    String readableOutput =
        ReadableSourceMapGenerator.generate(
            javaSourcePositionByOutputSourcePosition,
            javaScriptImplementationFileContents,
            sourceFilesBuilder.build(),
            problems);
    if (!readableOutput.isEmpty()) {
      String readableSourceMapRelativePath =
          getPackageRelativePath(type.getDeclaration()) + READABLE_MAPPINGS_SUFFIX;
      output.write(readableSourceMapRelativePath, readableOutput);
    }
  }

  /** Returns the relative output path for a given type. */
  private static String getPackageRelativePath(TypeDeclaration typeDeclaration) {
    return OutputUtils.getPackageRelativePath(
        typeDeclaration.getPackageName(), typeDeclaration.getSimpleBinaryName());
  }
}
