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

import static com.google.j2cl.transpiler.TranspilerTester.newTester;
import static com.google.j2cl.transpiler.TranspilerTester.newTesterWithDefaults;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import junit.framework.TestCase;

/** End to end test for command line invocations. */
public class CommandLineInvocationTest extends TestCase {
  public void testHelpFlag() {
    newTesterWithDefaults()
        .setArgs("-help")
        .assertTranspileSucceeds()
        // Just a smoke test to verify that we printing some flags with description
        .assertInfoMessagesContainsSnippets("-classpath")
        .assertInfoMessagesContainsSnippets("Specifies where to find");
  }

  public void testInvalidFlag() {
    newTesterWithDefaults()
        .setArgs("-unknown", "abc")
        .assertTranspileFails()
        .assertErrorsContainsSnippets(
            "\"-unknown\" is not a valid option\n"
                + "Usage: j2cl <options> <source files>\n"
                + "use -help for a list of possible options");
  }

  public void testSyntaxError() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "SyntaxError",
            """
            public class SyntaxError {
              =
            }
            """)
        .assertTranspileFails()
        .assertErrorsContainsMatchingSnippet(
            ".*((Syntax error on token \"=\")|(illegal start of type)).*");
  }

  public void testInvalidOutputLocation() throws IOException {
    // Output to a location that is not a directory and is not a zip file.
    Path outputLocation = Files.createTempFile("foo", ".txt");
    newTesterWithDefaults()
        .addCompilationUnit("Foo", "public class Foo {}")
        .setOutputPath(outputLocation)
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "Output location '" + outputLocation + "' must be a directory or .zip file.");
  }

  // TODO(b/459774514): Figure out how to make javac not pickup any jre.
  public void disabled_testMissingJreDependency() {
    // Create a clean tester so that the JRE dependency is not automatically added.
    newTester()
        .addCompilationUnit("EmptyClass", "public class EmptyClass {}")
        .assertTranspileFails()
        .assertErrorsContainsSnippets("The type java.lang.Object cannot be resolved.");
  }

  public void testMissingSrcjar() {
    newTesterWithDefaults()
        .addArgs("/foo/bar/Missing.srcjar")
        .assertTranspileFails()
        .assertErrorsContainsSnippets("File '/foo/bar/Missing.srcjar' not found.");
  }

  public void testCorruptSrcjar() {
    newTesterWithDefaults()
        .addFile("corrupt.srcjar", "This is not what an srcjar/zip file should contain.")
        .assertTranspileFails()
        .assertErrorsContainsSnippets("Cannot extract zip")
        .assertErrorsContainsSnippets("/corrupt.srcjar");
  }

  public void testNativeJsInSameDir() {
    Path sourcesPath = Paths.get("deep/package");
    newTesterWithDefaults()
        .addFile(
            sourcesPath.resolve("NativeClass.java"),
            """
            package random;
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFile(
            sourcesPath.resolve("NativeClass.native.js"),
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  public void testNativeJsInDifferentSourceJar() {
    newTesterWithDefaults()
        .addFileToZipFile(
            "sources.srcjar",
            "src/random/NativeClass.java",
            """
            package random;
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "src/random/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  // TODO(b/158564515): Enable when the bug is fixed.
  public void disabled_testNativeJsInSameDirSourceInDifferentSourceJar() {
    newTesterWithDefaults()
        .addFileToZipFile(
            "sources.srcjar",
            "src/random/NativeClass.java",
            """
            package random;
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFile(
            "src/random/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  public void testNativeJsInPackageRelativePath() {
    Path sourcesPath = Paths.get("deep/package");
    newTesterWithDefaults()
        .addFile(
            sourcesPath.resolve("NativeClass.java"),
            """
            package random;
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFile(
            "java/random/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  public void testNativeJsIsFullyQualified() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            @JsType(name = "SomethingElse")
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
              public static class InnerClass {
                @JsMethod public native void nativeInstanceMethod();
              }
            }
            """)
        .addFile(
            "this/can/be/anywhere/nativeclasstest.NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .addFile(
            "somewhere/else/nativeclasstest.NativeClass$InnerClass.native.js",
            "InnerClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  public void testNoMatchingSource() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/BadNameNativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "Unused native file 'nativeclasstest/BadNameNativeClass.native.js'.");
  }

  public void testNativeJsFileForJsEnum() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.ClosureEnum",
            """
            import jsinterop.annotations.*;
            @JsEnum
            public enum ClosureEnum{
              OK,
              CANCEL
            }
            """)
        .addNativeJsForCompilationUnit(
            "nativeclasstest.ClosureEnum", "const ClosureEnum ={ OK : 'OK', CANCEL : 'Cancel' }")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "JsEnum 'ClosureEnum' does not support having a '.native.js' file.");
  }

  public void testNativeJsFileForNativeJsEnum() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.ClosureEnum",
            """
            import jsinterop.annotations.*;
            @JsEnum(isNative=true)
            public enum ClosureEnum{
              OK,
              CANCEL
            }
            """)
        .addNativeJsForCompilationUnit(
            "nativeclasstest.ClosureEnum", "const ClosureEnum ={ OK : 'OK', CANCEL : 'Cancel' }")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "JsEnum 'ClosureEnum' does not support having a '.native.js' file.");
  }

  public void testNativeJsFileForNativeJsType() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true)
            public class NativeClass{
            }
            """)
        .addNativeJsForCompilationUnit("nativeclasstest.NativeClass", "Class NativeClass{}")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "Native JsType 'NativeClass' does not support having a '.native.js' file.");
  }

  public void testUnusedSource() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/ExtraClass.native.js",
            "ExtraClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "Unused native file 'nativeclasstest/ExtraClass.native.js'.");
  }

  public void testMultipleNativeSourceMatches() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/nativeclasstest.NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "Unused native file 'nativeclasstest/NativeClass.native.js'.");
  }

  public void testMultipleNativeSourcesWithSameName() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "nativeclasstest.NativeClass",
            """
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void nativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/NativeClass.native.js",
            "NativeClass.prototype.nativeInstanceMethod = function () {}")
        .addCompilationUnit(
            "nativeclasstest.subpackage.NativeClass",
            """
            import jsinterop.annotations.*;
            public class NativeClass {
              @JsMethod public native void otherNativeInstanceMethod();
            }
            """)
        .addFileToZipFile(
            "native.zip",
            "nativeclasstest/subpackage/NativeClass.native.js",
            "NativeClass.prototype.otherNativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();
  }

  public void testOutputsToDirectory() throws IOException {
    newTesterWithDefaults()
        .setOutputPath(Files.createTempDirectory("outputdir"))
        .addCompilationUnit(
            "test.Foo",
            """
            public class Foo {
              public class InnerFoo {}
            }
            """)
        .addCompilationUnit(
            "test.Bar",
            """
            import jsinterop.annotations.JsMethod;

            public class Bar {
              public class InnerBar {}

              @JsMethod
              public native void nativeInstanceMethod();
            }
            """)
        .addFile("java/test/Bar.native.js", "Bar.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds()
        .assertOutputFilesExist(
            "test/Foo.java.js",
            "test/Foo.impl.java.js",
            "test/Bar.java.js",
            "test/Bar.impl.java.js",
            "test/Foo.java",
            "test/Bar.java",
            "test/Bar.native_js")
        .assertOutputFilesDoNotExist("some/thing/Bogus.js");

    // Test transpilation of java file without java package
    newTesterWithDefaults()
        .setOutputPath(Files.createTempDirectory("outputdir"))
        .addCompilationUnit("Foo", "public class Foo {}")
        .assertTranspileSucceeds()
        .assertOutputFilesExist("Foo.java.js", "Foo.impl.java.js", "Foo.java");
  }

  public void testOutputsToZipFile() throws IOException {
    Path outputLocation = Files.createTempFile("output", ".zip");
    newTesterWithDefaults()
        .setOutputPath(outputLocation)
        .addCompilationUnit(
            "test.Foo",
            """
            public class Foo {
              public class InnerFoo {}
            }
            """)
        .addCompilationUnit(
            "test.Bar",
            """
            import jsinterop.annotations.JsMethod;

            public class Bar {
              public class InnerBar {}

              @JsMethod
              public native void nativeInstanceMethod();
            }
            """)
        .addFile("java/test/Bar.native.js", "Bar.prototype.nativeInstanceMethod = function () {}")
        .assertTranspileSucceeds();

    try (ZipFile zipFile = new ZipFile(outputLocation.toFile())) {
      assertNotNull(zipFile.getEntry("test/Foo.java.js"));
      assertNotNull(zipFile.getEntry("test/Foo.impl.java.js"));
      assertNotNull(zipFile.getEntry("test/Bar.java.js"));
      assertNotNull(zipFile.getEntry("test/Bar.impl.java.js"));
      assertNotNull(zipFile.getEntry("test/Foo.java"));
      assertNotNull(zipFile.getEntry("test/Bar.java"));
      assertNotNull(zipFile.getEntry("test/Bar.native_js"));
      assertNull(zipFile.getEntry("some/thing/Bogus.js"));
    }
  }

  public void testCodeStripping() {
    newTesterWithDefaults()
        .addArgs("-stripAnnotationName", "MyIncompatible")
        .assertWithInlineMessages(
            "annotation.MyIncompatible",
            """
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.CLASS)
            @Target({ElementType.METHOD})
            @interface MyIncompatible {}
            """,
            "annotation.ClassCallingIncompatibleMethod",
            """
            import jsinterop.annotations.*;
            // Tests that non-existent imports are also stripped.
            import non.existent.type.NonExistentType;

            class SuperClass {
            }
            public class ClassCallingIncompatibleMethod {
              public void callIncompatibleMethod() {
                incompatibleMethod();
            > Error: cannot find symbol
            >   symbol:   method incompatibleMethod()
            >   location: class annotation.ClassCallingIncompatibleMethod
              }

              @MyIncompatible public void incompatibleMethod() {}
            }
            """);
  }

  public void testClasspathJavaSourcesAreNotCompiled() throws IOException {
    Path cpJar = Files.createTempFile("classpath_sources", ".jar");
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(cpJar))) {
      zos.putNextEntry(new ZipEntry("dep/FromClasspath.java"));
      zos.write("package dep; public class FromClasspath {}".getBytes(UTF_8));
      zos.closeEntry();
    }

    newTesterWithDefaults()
        .addArgs("-cp", cpJar.toString())
        .addCompilationUnit("test.Foo", "public class Foo { dep.FromClasspath ref; }")
        .assertTranspileFails()
        .assertErrorsContainsSnippets("package dep does not exist");
  }

  public void testModuleInfoCompilationSucceeds() {
    newTesterWithDefaults()
        .addFile("module-info.java", "module test.mod {}")
        .addCompilationUnit("test.Foo", "public class Foo {}")
        .assertTranspileSucceeds();
  }

  public void testPatchModuleJavaSourcesAreNotCompiled() throws IOException {
    // Only test/Foo.java is passed as a source; dep/FromPatch.java is merely present in the
    // patch-module directory and must not be implicitly parsed and transpiled.
    Path patchDir = Files.createTempDirectory("patch_module_sources");
    Path foo = patchDir.resolve("test/Foo.java");
    Files.createDirectories(foo.getParent());
    Files.writeString(foo, "package test; public class Foo { dep.FromPatch ref; }");
    Path fromPatch = patchDir.resolve("dep/FromPatch.java");
    Files.createDirectories(fromPatch.getParent());
    Files.writeString(fromPatch, "package dep; public class FromPatch {}");

    newTesterWithDefaults()
        .addJavacOptions("--patch-module", "java.base=" + patchDir)
        .addArgs(foo.toString())
        .assertTranspileFails()
        .assertErrorsContainsSnippets("package dep does not exist");
  }

  public void testDeleteTempFilesLeavesNoTemporaryFiles() {
    var tempDir = Path.of(System.getProperty("java.io.tmpdir")).toFile();
    int tempFileCount = tempDir.list().length;

    var result =
        newTesterWithDefaults()
            .addCompilationUnit("test.Foo", "public class Foo {}")
            .assertTranspileSucceeds()
            .assertOutputFilesExist("test/Foo.impl.java.js");
    result.deleteTempFiles();

    assertEquals(tempFileCount, tempDir.list().length);
  }
}
