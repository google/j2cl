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
package com.google.j2cl.transpiler.frontend.javac;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.util.stream.Collectors.toMap;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.google.j2cl.common.Problems;
import com.google.j2cl.common.Problems.FatalError;
import com.google.j2cl.common.SourceUtils.FileInfo;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.frontend.common.FrontendOptions;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.tools.javac.api.JavacTaskImpl;
import com.sun.tools.javac.api.JavacTool;
import com.sun.tools.javac.code.ClassFinder;
import com.sun.tools.javac.file.CacheFSInfo;
import com.sun.tools.javac.file.FSInfo;
import com.sun.tools.javac.file.JavacFileManager;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.JCTree.JCCompilationUnit;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Options;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import javax.tools.Diagnostic;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.DiagnosticListener;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/**
 * A delegator of Javac ASTParser that provides a more convenient interface for parsing source files
 * into compilation unit.
 */
public class JavacParser {
  private final Problems problems;

  public JavacParser(Problems problems) {
    this.problems = problems;
  }

  /** Returns a map from file paths to compilation units after Javac parsing. */
  @Nullable
  public Library parseFiles(FrontendOptions options) {
    // The map must be ordered because it will be iterated over later and if it was not ordered then
    // our output would be unstable
    final Map<String, FileInfo> fileInfoBySourcePath =
        options.getSources().stream()
            .collect(
                toMap(
                    FileInfo::sourcePath,
                    Function.identity(),
                    (u, v) -> {
                      throw new IllegalStateException("Duplicate source path: " + u);
                    },
                    LinkedHashMap::new));

    problems.abortIfCancelled();
    JavacTaskImpl task =
        createCompilationTask(
            options.getClasspaths(),
            options.getSystem(),
            options.getAnnotationProcessorPath(),
            getJavacOptions(options),
            fileInfoBySourcePath.keySet().stream().map(Path::of).collect(toImmutableList()),
            options.getSourceGenPath(),
            options.getClassGenPath(),
            problems);
    try {
      List<CompilationUnitTree> javacCompilationUnits = Lists.newArrayList();
      task.addTaskListener(
          new TaskListener() {
            @Override
            public void started(TaskEvent taskEvent) {
              problems.abortIfCancelled();
            }

            @Override
            public void finished(TaskEvent taskEvent) {
              problems.abortIfCancelled();
              if (taskEvent.getKind() == TaskEvent.Kind.PARSE) {
                // Collect parsed compilation units; these include compilation units for the
                // provided source files and source file that might be generated during compilation.

                var cu = (JCCompilationUnit) taskEvent.getCompilationUnit();
                var sourcePath = cu.getSourceFile().getName();
                var isGenerated = !fileInfoBySourcePath.containsKey(sourcePath);

                if (isGenerated) {
                  // Generators are not supposed to emit code with annotation that need stripping.
                  // Note that this is not the only tool that strips annotations and in other
                  // parts of the pipeline, the stripper is run before running APTs.
                  checkForbiddenAnnotations(cu, options.getStrippedAnnotationNames(), problems);
                  // Add the generated compilation unit to the map.
                  fileInfoBySourcePath.put(sourcePath, FileInfo.create(sourcePath));
                } else {
                  // Remove incompatible nodes and unused imports only from provided source files.
                  AnnotatedNodeStripper.strip(cu, options.getStrippedAnnotationNames());
                }

                javacCompilationUnits.add(checkNotNull(cu));
              }
            }
          });

      problems.abortIfCancelled();
      task.parse();
      task.analyze();

      reportDiagnosticErrors(task.getContext(), problems);
      problems.abortIfHasErrors();

      JavaEnvironment javaEnvironment =
          new JavaEnvironment(task.getContext(), options.getSupportedAnnotationFilter(), problems);
      CompilationUnitBuilder compilationUnitBuilder =
          new CompilationUnitBuilder(javaEnvironment, problems);

      ImmutableList.Builder<CompilationUnit> compilationUnits = ImmutableList.builder();
      for (var cu : javacCompilationUnits) {
        String sourcePath = cu.getSourceFile().getName();
        compilationUnits.add(
            compilationUnitBuilder.buildCompilationUnit(
                checkNotNull(fileInfoBySourcePath.get(sourcePath)), cu));
        problems.abortIfCancelled();
      }
      return Library.builder()
          .setCompilationUnits(compilationUnits.build())
          .setDisposableListener(javaEnvironment::close)
          .build();
    } catch (Throwable t) {
      // Only close on failure; on success the returned Library owns closing context.
      closeContext(task.getContext());
      throw t;
    }
  }

  public static JavaEnvironment createEnvironment(
      List<Path> classpaths,
      Path system,
      Predicate<String> supportedAnnotationFilter,
      Problems problems) {
    var task =
        createCompilationTask(
            classpaths.stream()
                .flatMap(p -> Arrays.stream(p.toString().split(File.pathSeparator)))
                .map(Path::of)
                .collect(toImmutableList()),
            system,
            /* processorPath= */ ImmutableList.of(),
            getJavacOptionsBuilder().add("-proc:none").build(),
            /* sources= */ ImmutableList.of(),
            /* sourceGenPath= */ null,
            /* classGenPath= */ null,
            problems);
    try {
      reportDiagnosticErrors(task.getContext(), problems);
      return new JavaEnvironment(task.getContext(), supportedAnnotationFilter, problems);
    } catch (Throwable t) {
      // Only close on failure; on success the returned JavaEnvironment owns closing context.
      closeContext(task.getContext());
      throw t;
    }
  }

  static void closeContext(Context context) {
    try {
      context.get(JavaFileManager.class).close();
    } catch (IOException ignored) {
      // Best-effort cleanup of file handles.
    }
  }

  private static JavacTaskImpl createCompilationTask(
      List<Path> classPath,
      Path system,
      List<Path> processorPath,
      List<String> javacOptions,
      Collection<Path> sources,
      Path sourceGenPath,
      Path classGenPath,
      Problems problems) {
    JavacTool compiler = (JavacTool) ToolProvider.getSystemJavaCompiler();
    problems.abortIfCancelled();

    Context context = new Context();
    // Register the cancellation-aware compiler components to ensure that cancellation is checked
    // during parsing and type checking.
    CancellationChecker.register(context, problems);
    // Restrict ClassFinder package lookups to .class files so javac does not implicitly parse and
    // transpile .java files found on CLASS_PATH. (Setting an empty SOURCE_PATH instead would break
    // single-module compilations with module-info.java via Modules.checkSourceLocation.)
    ClassOnlyClassFinder.register(context);
    context.put(DiagnosticListener.class, new DiagnosticCollector<JavaFileObject>());
    // Disable JAR manifest Class-Path expansion. Setting expandJarClassPaths=false is honored by
    // JDKs that support it (skipping both manifest reads and path canonicalization in Locations),
    // while overriding CacheFSInfo.getJarClassPath skips manifest reads on stock OpenJDK as well.
    context.put(
        FSInfo.class,
        new CacheFSInfo() {
          @Override
          public ImmutableList<Path> getJarClassPath(Path file) {
            return ImmutableList.of();
          }
        });
    Options.instance(context).put("expandJarClassPaths", "false");

    try {
      JavacFileManager fileManager =
          new JavacFileManager(context, /* register= */ true, StandardCharsets.UTF_8);
      if (system != null) {
        fileManager.setLocationFromPaths(StandardLocation.SYSTEM_MODULES, ImmutableList.of(system));
        // Clear PLATFORM_CLASS_PATH so javac does not initialize the default host JDK bootclasspath
        // or JRTIndex in ClassFinder.
        fileManager.setLocationFromPaths(StandardLocation.PLATFORM_CLASS_PATH, ImmutableList.of());
      } else {
        // Without --system (e.g. compiling the JRE itself), supply the JRE via PLATFORM_CLASS_PATH.
        fileManager.setLocationFromPaths(StandardLocation.PLATFORM_CLASS_PATH, classPath);
      }
      fileManager.setLocationFromPaths(StandardLocation.CLASS_PATH, classPath);
      if (sourceGenPath != null) {
        fileManager.setLocationFromPaths(
            StandardLocation.SOURCE_OUTPUT, ImmutableList.of(sourceGenPath));
      }
      if (classGenPath != null) {
        // Annotation processors might also write resources to CLASS_OUTPUT. If that location is not
        // set, javac writes them next to the source file of the originating element or in the
        // current working directory.
        fileManager.setLocationFromPaths(
            StandardLocation.CLASS_OUTPUT, ImmutableList.of(classGenPath));
      }
      // Always set ANNOTATION_PROCESSOR_PATH (even when empty) so javac does not fall back to
      // scanning CLASS_PATH for auto-start plugins via ServiceLoader.
      fileManager.setLocationFromPaths(StandardLocation.ANNOTATION_PROCESSOR_PATH, processorPath);
      return (JavacTaskImpl)
          compiler.getTask(
              /* out= */ null,
              fileManager,
              /* diagnosticListener= */ null, // registered in context
              javacOptions,
              /* classes= */ null,
              fileManager.getJavaFileObjectsFromPaths(sources),
              context);
    } catch (IOException e) {
      // No cleanup needed on setup failure: the file manager only opens archives on first lookup.
      problems.fatal(FatalError.CANNOT_OPEN_FILE, e.getMessage());
      throw new AssertionError("Unreachable");
    }
  }

  private static final ImmutableSet<String> ALLOWED_JAVAC_OPTIONS =
      ImmutableSet.of("--source", "--patch-module");

  private static ImmutableList<String> getJavacOptions(FrontendOptions options) {
    ImmutableList.Builder<String> builder = getJavacOptionsBuilder();

    if (!options.getAnnotationProcessors().isEmpty()) {
      builder.add("-processor");
      builder.add(String.join(",", options.getAnnotationProcessors()));
    } else {
      // Explicitly disable annotation processing so javac does not scan the classpath for
      // processors via ServiceLoader.
      builder.add("-proc:none");
    }

    ImmutableList<String> javacOptions = options.getJavacOptions();
    for (int i = 0; i < javacOptions.size(); i++) {
      String javacOption = javacOptions.get(i);
      if (javacOption.startsWith("-A")) {
        // Directly forward APT options; these are owned by processors (not javac or J2CL).
        builder.add(javacOption);
        continue;
      }

      JavacOption parsedOption = parseJavacOption(javacOption);
      if (ALLOWED_JAVAC_OPTIONS.contains(parsedOption.key())) {
        builder.add(parsedOption.key());
        if (parsedOption.value() != null) {
          // Option was in key=value format
          builder.add(parsedOption.value());
        } else if (i + 1 < javacOptions.size() && !javacOptions.get(i + 1).startsWith("-")) {
          // Option value is the next element
          builder.add(javacOptions.get(i + 1));
          i++; // Skip next element as it's the value
        }
      }
    }
    return builder.build();
  }

  private static ImmutableList.Builder<String> getJavacOptionsBuilder() {
    return ImmutableList.<String>builder()
        // Allow JRE classes to depend on internal annotations (in the unnamed module). This is
        // needed for both JRE and non-JRE compilation; some JRE methods are annotated with
        // internal annotations which are then read by some backends.
        .add("--add-reads")
        .add("java.base=ALL-UNNAMED");
  }

  private static JavacOption parseJavacOption(String opt) {
    int equalsIndex = opt.indexOf('=');
    if (equalsIndex > 0) {
      return new JavacOption(opt.substring(0, equalsIndex), opt.substring(equalsIndex + 1));
    }
    return new JavacOption(opt, null);
  }

  private static record JavacOption(String key, @Nullable String value) {}

  private static void reportDiagnosticErrors(Context context, Problems problems) {
    var diagnosticCollector = (DiagnosticCollector<?>) context.get(DiagnosticListener.class);
    for (Diagnostic<?> diagnostic : diagnosticCollector.getDiagnostics()) {
      if (diagnostic.getKind() == Kind.ERROR) {
        String errorMessage = diagnostic.getMessage(Locale.US);
        if (diagnostic.getSource() instanceof JavaFileObject source) {
          problems.error((int) diagnostic.getLineNumber(), source.getName(), "%s", errorMessage);
        } else {
          problems.error("%s", errorMessage);
        }
      }
    }
  }

  private static void checkForbiddenAnnotations(
      CompilationUnitTree compilationUnit,
      ImmutableList<String> forbiddenAnnotations,
      Problems problems) {
    // Here we check for instances of forbidden annotations in the ast. If that is the case, we
    // throw an error since these should have been stripped by the build system already.
    var collector =
        new AnnotatedNodeCollector(forbiddenAnnotations, /* stopTraversalOnMatch= */ false);
    collector.visitCompilationUnit(compilationUnit, null);
    for (var forbiddenAnnotation : forbiddenAnnotations) {
      var nodesWithForbiddenAnnotations = collector.getNodesWithAnnotation(forbiddenAnnotation);
      if (!nodesWithForbiddenAnnotations.isEmpty()) {
        var sampleNode = (JCTree) Iterables.getFirst(nodesWithForbiddenAnnotations, null);
        problems.fatal(
            (int) (compilationUnit.getLineMap().getLineNumber(sampleNode.getStartPosition()) - 1),
            compilationUnit.getSourceFile().getName(),
            FatalError.INCOMPATIBLE_ANNOTATION_FOUND_IN_COMPILE,
            forbiddenAnnotation);
      }
    }
  }

  private static final class ClassOnlyClassFinder extends ClassFinder {
    static void register(Context context) {
      context.put(classFinderKey, (Context.Factory<ClassFinder>) ClassOnlyClassFinder::new);
    }

    private ClassOnlyClassFinder(Context context) {
      super(context);
    }

    @Override
    protected EnumSet<JavaFileObject.Kind> getPackageFileKinds() {
      return EnumSet.of(JavaFileObject.Kind.CLASS);
    }
  }
}
