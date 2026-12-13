/*
 * Copyright 2026 Google Inc.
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

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.READ;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.sun.tools.javac.file.JavacFileManager;
import com.sun.tools.javac.main.Option;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Options;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.tools.DiagnosticCollector;
import javax.tools.DiagnosticListener;
import javax.tools.FileObject;
import javax.tools.JavaFileObject;
import javax.tools.JavaFileObject.Kind;
import javax.tools.StandardLocation;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link FastClassPathFileManager}. */
@RunWith(JUnit4.class)
public final class FastClassPathFileManagerTest {

  @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

  @Test
  public void listAndLookup_matchesStandardJavacFileManager() throws Exception {
    Path jarA =
        writeJar(
            "a.jar",
            ImmutableMap.of(
                "RootClass.class", "root-bytes",
                "com/example/Foo.class", "foo-class",
                "com/example/Foo$Inner.class", "foo-inner",
                "com/example/Foo.java", "package com.example; class Foo {}",
                "com/example/sub/Bar.class", "bar-class",
                "com/example/data.txt", "resource-data",
                "not-a-pkg/Ignored.class", "ignored",
                "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n",
                "p/\u00fc/Unicode.class", "unicode-bytes"),
            /* comment= */ null,
            /* stored= */ false);
    Path zipB =
        writeJar(
            "b.zip",
            ImmutableMap.of(
                "com/example/Baz.class", "baz-stored",
                "com/other/Qux.class", "qux-stored"),
            /* comment= */ null,
            /* stored= */ true);

    ImmutableList<Path> classpath = ImmutableList.of(jarA, zipB);
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);

      Set<Kind> classOnly = EnumSet.of(Kind.CLASS);
      Set<Kind> classAndSource = EnumSet.of(Kind.CLASS, Kind.SOURCE);
      Set<Kind> allKinds = EnumSet.allOf(Kind.class);

      for (String pkg :
          ImmutableList.of(
              "", "com", "com.example", "com.example.sub", "com.other", "p.\u00fc", "missing")) {
        for (Set<Kind> kinds : ImmutableList.of(classOnly, classAndSource, allKinds)) {
          for (boolean recurse : new boolean[] {false, true}) {
            assertThat(
                    listBinaryNamesAndContents(
                        fast, StandardLocation.CLASS_PATH, pkg, kinds, recurse))
                .containsExactlyElementsIn(
                    listBinaryNamesAndContents(
                        standard, StandardLocation.CLASS_PATH, pkg, kinds, recurse));
          }
        }
      }

      // Direct class and resource lookups.
      JavaFileObject fastFoo =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.CLASS);
      JavaFileObject stdFoo =
          standard.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.CLASS);
      assertThat(fastFoo).isNotNull();
      assertThat(readString(fastFoo)).isEqualTo(readString(stdFoo));
      assertThat(fastFoo.getLastModified()).isEqualTo(0L);
      assertThat(fast.inferBinaryName(StandardLocation.CLASS_PATH, fastFoo))
          .isEqualTo("com.example.Foo");
      assertThat(fastFoo.isNameCompatible("Foo", Kind.CLASS)).isTrue();
      assertThat(fastFoo.isNameCompatible("Foo", Kind.SOURCE)).isFalse();
      assertThat(fastFoo.isNameCompatible("Bar", Kind.CLASS)).isFalse();
      assertThat(fast.contains(StandardLocation.CLASS_PATH, fastFoo)).isTrue();
      assertThat(fast.isSameFile(fastFoo, fastFoo)).isTrue();

      JavaFileObject fastFooAgain =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.CLASS);
      assertThat(fast.isSameFile(fastFoo, fastFooAgain)).isTrue();

      JavaFileObject fastSrc =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.SOURCE);
      assertThat(fastSrc.getCharContent(/* ignoreEncodingErrors= */ false).toString())
          .isEqualTo("package com.example; class Foo {}");
      assertThat(fast.isSameFile(fastFoo, fastSrc)).isFalse();

      FileObject fastRes =
          fast.getFileForInput(StandardLocation.CLASS_PATH, "com.example", "data.txt");
      assertThat(fastRes).isNotNull();
      assertThat(readString(fastRes)).isEqualTo("resource-data");

      // Invalid package directory entries are skipped just like JavacFileManager.
      assertThat(fast.getFileForInput(StandardLocation.CLASS_PATH, "", "META-INF/MANIFEST.MF"))
          .isNull();
      assertThat(standard.getFileForInput(StandardLocation.CLASS_PATH, "", "META-INF/MANIFEST.MF"))
          .isNull();
    }
  }

  @Test
  public void classpathOrdering_interleavedJarsDirectoriesAndMultiReleaseJars() throws Exception {
    Path jar1 =
        writeJar(
            "first.jar",
            ImmutableMap.of(
                "com/example/Dup.class", "from-jar1",
                "com/example/OnlyJar1.class", "only-jar1"),
            null,
            false);

    Path dir = tempFolder.newFolder("exploded").toPath();
    Files.createDirectories(dir.resolve("com/example"));
    Files.writeString(dir.resolve("com/example/Dup.class"), "from-dir", UTF_8);
    Files.writeString(dir.resolve("com/example/OnlyDir.class"), "only-dir", UTF_8);

    Path mrJar =
        writeJar(
            "mr.jar",
            ImmutableMap.of(
                "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMulti-Release: true\n",
                "com/example/Dup.class", "from-mr-base",
                "com/example/MrOnly.class", "mr-base",
                "META-INF/versions/17/com/example/MrOnly.class", "mr-v17"),
            null,
            false);

    Path jar2 =
        writeJar(
            "last.jar",
            ImmutableMap.of(
                "com/example/Dup.class", "from-jar2",
                "com/example/OnlyJar2.class", "only-jar2"),
            null,
            false);

    ImmutableList<Path> classpath = ImmutableList.of(jar1, dir, mrJar, jar2);
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.handleOption(Option.MULTIRELEASE.primaryName, ImmutableList.of("17").iterator());
      standard.handleOption(Option.MULTIRELEASE.primaryName, ImmutableList.of("17").iterator());
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);

      // Exact set match and exact cross-container shadowing order across jar1 -> dir -> mrJar ->
      // jar2.
      List<String> fastEntries =
          listBinaryNamesAndContents(
              fast, StandardLocation.CLASS_PATH, "com.example", EnumSet.of(Kind.CLASS), false);
      assertThat(fastEntries)
          .containsExactlyElementsIn(
              listBinaryNamesAndContents(
                  standard,
                  StandardLocation.CLASS_PATH,
                  "com.example",
                  EnumSet.of(Kind.CLASS),
                  false));
      assertThat(fastEntries.stream().filter(s -> s.startsWith("com.example.Dup=")).toList())
          .containsExactly(
              "com.example.Dup=from-jar1",
              "com.example.Dup=from-dir",
              "com.example.Dup=from-mr-base",
              "com.example.Dup=from-jar2")
          .inOrder();

      // Multi-release entry resolves v17 when multi-release=17.
      JavaFileObject mrOnly =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.MrOnly", Kind.CLASS);
      assertThat(mrOnly).isNotNull();
      assertThat(readString(mrOnly)).isEqualTo("mr-v17");
      assertThat(fast.inferBinaryName(StandardLocation.CLASS_PATH, mrOnly))
          .isEqualTo("com.example.MrOnly");
      assertThat(fast.contains(StandardLocation.CLASS_PATH, mrOnly)).isTrue();

      // First entry wins on shadowing (jar1 before dir before mrJar before jar2).
      JavaFileObject dup =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Dup", Kind.CLASS);
      assertThat(readString(dup)).isEqualTo("from-jar1");

      // Re-configuring multi-release=8 invalidates index and resolves base entry.
      fast.handleOption(Option.MULTIRELEASE.primaryName, ImmutableList.of("8").iterator());
      JavaFileObject mrBase =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.MrOnly", Kind.CLASS);
      assertThat(readString(mrBase)).isEqualTo("mr-base");

      // Directory entry works with inferBinaryName and contains.
      JavaFileObject dirOnly =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.OnlyDir", Kind.CLASS);
      assertThat(dirOnly).isNotNull();
      assertThat(readString(dirOnly)).isEqualTo("only-dir");
      assertThat(fast.inferBinaryName(StandardLocation.CLASS_PATH, dirOnly))
          .isEqualTo("com.example.OnlyDir");
      assertThat(fast.contains(StandardLocation.CLASS_PATH, dirOnly)).isTrue();
    }
  }

  @Test
  public void zipCommentAndSpacesInPath() throws Exception {
    Path dirWithSpace = tempFolder.newFolder("dir with spaces").toPath();
    Path jar = dirWithSpace.resolve("my lib.jar");
    writeJar(
        jar,
        ImmutableMap.of("com/example/Spaced.class", "spaced-bytes"),
        "a custom zip archive comment for eocd scanning",
        /* stored= */ false);

    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jar));
      JavaFileObject fo =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Spaced", Kind.CLASS);
      assertThat(fo).isNotNull();
      assertThat(readString(fo)).isEqualTo("spaced-bytes");
      // Ensure %20 is not double-encoded into %2520.
      assertThat(fo.toUri().toString())
          .contains("dir%20with%20spaces/my%20lib.jar!/com/example/Spaced.class");
      assertThat(fo.toUri().toString()).doesNotContain("%2520");
    }
  }

  @Test
  public void duplicateAndMissingPathsAndLocationReset() throws Exception {
    Path jar1 = writeJar("one.jar", ImmutableMap.of("com/a/A.class", "a1"), null, false);
    Path jar2 = writeJar("two.jar", ImmutableMap.of("com/a/A.class", "a2"), null, false);
    Path missing = tempFolder.getRoot().toPath().resolve("does-not-exist.jar");

    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(missing, jar1, jar1));
      assertThat(
              listBinaryNamesAndContents(
                  fast, StandardLocation.CLASS_PATH, "com.a", EnumSet.of(Kind.CLASS), false))
          .containsExactly("com.a.A=a1");

      // Updating location invalidates old index.
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jar2));
      assertThat(
              listBinaryNamesAndContents(
                  fast, StandardLocation.CLASS_PATH, "com.a", EnumSet.of(Kind.CLASS), false))
          .containsExactly("com.a.A=a2");
    }
  }

  @Test
  public void untouchedJarIsNotKeptOpen() throws Exception {
    Path usedJar =
        writeJar("used.jar", ImmutableMap.of("com/used/Used.class", "used"), null, false);
    Path unusedJar =
        writeJar("unused.jar", ImmutableMap.of("com/unused/Unused.class", "unused"), null, false);

    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(usedJar, unusedJar));

      // Trigger index build + list() only: no FileChannel is opened for reading yet.
      assertThat(fast.list(StandardLocation.CLASS_PATH, "com.used", EnumSet.of(Kind.CLASS), false))
          .hasSize(1);
      TestFds.assertOpenFdsUnder(tempFolder.getRoot().toPath(), 0);

      // Reading com.used.Used opens only usedJar via the pool.
      JavaFileObject used =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.used.Used", Kind.CLASS);
      assertThat(readString(used)).isEqualTo("used");
      TestFds.assertOpenFdsUnder(tempFolder.getRoot().toPath(), 1);

      // Deleting unused.jar after indexing proves its channel was never reopened.
      Files.delete(unusedJar);
      assertThat(fast.list(StandardLocation.CLASS_PATH, "com.used", EnumSet.of(Kind.CLASS), false))
          .hasSize(1);
    }
    TestFds.assertOpenFdsUnder(tempFolder.getRoot().toPath(), 0);
  }

  @Test
  public void parallelScanAndBoundedFileDescriptorPool() throws Exception {
    int jarCount = 80; // Exceeds PARALLEL_SCAN_THRESHOLD (64) to exercise parallel CEN scanning.
    int maxOpen = 4;
    List<Path> jars = new ArrayList<>(jarCount);
    for (int i = 0; i < jarCount; i++) {
      jars.add(
          writeJar(
              "lib_" + i + ".jar",
              ImmutableMap.of(
                  "com/pkg" + i + "/C" + i + ".class",
                  "bytes-" + i,
                  "com/shared/Dup.class",
                  "dup-" + i),
              /* comment= */ null,
              /* stored= */ i % 2 == 0));
    }

    try (FastClassPathFileManager fast = newFastFileManager(maxOpen)) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, jars);

      // Indexing and listing use only the in-memory CentralDirectory and keep 0 FDs open.
      List<String> sharedEntries = new ArrayList<>();
      for (JavaFileObject fo :
          fast.list(StandardLocation.CLASS_PATH, "com.shared", EnumSet.of(Kind.CLASS), false)) {
        sharedEntries.add(fast.inferBinaryName(StandardLocation.CLASS_PATH, fo));
      }
      assertThat(sharedEntries).hasSize(jarCount);
      TestFds.assertOpenFdsUnder(tempFolder.getRoot().toPath(), 0);

      // First jar in classpath order wins on shadowing even after parallel scan.
      JavaFileObject dup =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.shared.Dup", Kind.CLASS);
      assertThat(readString(dup)).isEqualTo("dup-0");

      // Reading from all 80 jars stays bounded by maxOpen in the LRU channel pool.
      for (int i = 0; i < jarCount; i++) {
        JavaFileObject fo =
            fast.getJavaFileForInput(
                StandardLocation.CLASS_PATH, "com.pkg" + i + ".C" + i, Kind.CLASS);
        assertThat(fo).isNotNull();
        assertThat(readString(fo)).isEqualTo("bytes-" + i);
      }
      TestFds.assertOpenFdsAtMost(tempFolder.getRoot().toPath(), maxOpen);
    }
    TestFds.assertOpenFdsUnder(tempFolder.getRoot().toPath(), 0);
  }

  @Test
  public void corruptJarFallsBackAndMutatedJarSizeThrowsOnRead() throws Exception {
    Path corrupt = tempFolder.newFile("corrupt.jar").toPath();
    Files.writeString(corrupt, "not a valid zip archive", UTF_8);
    Path valid = writeJar("valid.jar", ImmutableMap.of("com/ok/Ok.class", "ok-bytes"), null, false);

    ImmutableList<Path> classpath = ImmutableList.of(corrupt, valid);
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);

      // Corrupt jar delegates to JavacFileManager (throwing ZipException, never Zip's
      // AssertionError), matching standard JavacFileManager behavior.
      assertThrows(
          ZipException.class,
          () -> fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.ok.Ok", Kind.CLASS));
      assertThrows(
          ZipException.class,
          () -> standard.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.ok.Ok", Kind.CLASS));
      assertThrows(
          ZipException.class,
          () -> fast.list(StandardLocation.CLASS_PATH, "com.ok", EnumSet.of(Kind.CLASS), false));
      assertThrows(
          ZipException.class,
          () ->
              standard.list(StandardLocation.CLASS_PATH, "com.ok", EnumSet.of(Kind.CLASS), false));

      // When a valid jar precedes a corrupt jar, fast path resolves valid without touching corrupt.
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(valid, corrupt));
      JavaFileObject ok =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.ok.Ok", Kind.CLASS);
      assertThat(ok).isNotNull();
      assertThat(readString(ok)).isEqualTo("ok-bytes");
    }

    // Mutating jar size after scan is rejected when opening the pooled channel for reading.
    Path mutated =
        writeJar("mutated.jar", ImmutableMap.of("com/mut/Mut.class", "short"), null, false);
    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(mutated));
      JavaFileObject mut =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.mut.Mut", Kind.CLASS);
      assertThat(mut).isNotNull();
      writeJar(mutated, ImmutableMap.of("com/mut/Mut.class", "much-longer-payload"), null, false);
      IOException e = assertThrows(IOException.class, () -> readString(mut));
      assertThat(e).hasMessageThat().contains("classpath jar changed after it was scanned");
    }
  }

  @Test
  public void customPlatformClassPathUsesFastPathAndInvalidArgsThrow() throws Exception {
    Path bootJar =
        writeJar("boot.jar", ImmutableMap.of("java/lang/Object.class", "custom-obj"), null, false);

    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.PLATFORM_CLASS_PATH, ImmutableList.of(bootJar));
      JavaFileObject obj =
          fast.getJavaFileForInput(
              StandardLocation.PLATFORM_CLASS_PATH, "java.lang.Object", Kind.CLASS);
      assertThat(obj).isNotNull();
      assertThat(readString(obj)).isEqualTo("custom-obj");

      assertThrows(
          IllegalArgumentException.class,
          () ->
              fast.getJavaFileForInput(
                  StandardLocation.PLATFORM_CLASS_PATH, "java.lang.Object", Kind.OTHER));
      assertThrows(
          IllegalArgumentException.class,
          () -> fast.getFileForInput(StandardLocation.PLATFORM_CLASS_PATH, "java.lang", "../bad"));
    }
  }

  @Test
  public void isSupportedEntryChecksCompressionOffsetAndSizeBounds() throws Exception {
    Path validDeflate =
        writeJar("deflate.jar", ImmutableMap.of("com/a/A.class", "payload"), null, false);
    Path validStored =
        writeJar("stored.jar", ImmutableMap.of("com/a/B.class", "payload"), null, true);

    assertThat(isOnlyEntrySupported(validDeflate)).isTrue();
    assertThat(isOnlyEntrySupported(validStored)).isTrue();

    // Mutate CENHOW to an unsupported compression method (0x0009 = Deflate64).
    Path unsupportedCompression = patchCen(validDeflate, "bad_how.jar", Zip.CENHOW, (short) 9);
    assertThat(isOnlyEntrySupported(unsupportedCompression)).isFalse();

    // Mutate CENHOW high byte non-zero (0x0108).
    Path unsupportedHighByte = patchCen(validDeflate, "bad_how_hi.jar", Zip.CENHOW, (short) 0x0108);
    assertThat(isOnlyEntrySupported(unsupportedHighByte)).isFalse();

    // Mutate CENOFF to ZIP64 sentinel (0xFFFFFFFF) or beyond fileSize.
    Path zip64Offset = patchCenInt(validDeflate, "zip64_off.jar", Zip.CENOFF, 0xFFFF_FFFF);
    assertThat(isOnlyEntrySupported(zip64Offset)).isFalse();
    int deflateFileSize = Math.toIntExact(Files.size(validDeflate));
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validDeflate, "oob_off.jar", Zip.CENOFF, deflateFileSize)))
        .isFalse();
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validDeflate, "oob_off_hdr.jar", Zip.CENOFF, deflateFileSize - 10)))
        .isFalse();

    // CENSIZ bounds for DEFLATE: fits within fileSize -> supported; +1, 0x7FFFFFFF, 0x80000000 ->
    // unsupported.
    int maxFittingDeflateSize = deflateFileSize - (Zip.LOCHDR + "com/a/A.class".length());
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validDeflate, "ok_csz.jar", Zip.CENSIZ, maxFittingDeflateSize)))
        .isTrue();
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validDeflate, "oob_csz.jar", Zip.CENSIZ, maxFittingDeflateSize + 1)))
        .isFalse();
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validDeflate, "maxint_csz.jar", Zip.CENSIZ, 0x7FFF_FFFF)))
        .isFalse();
    assertThat(
            isOnlyEntrySupported(patchCenInt(validDeflate, "big_csz.jar", Zip.CENSIZ, 0x8000_0000)))
        .isFalse();

    // CENLEN bounds for STORED: fits within fileSize -> supported; +1, 0x7FFFFFFF, 0x80000000 ->
    // unsupported.
    int storedFileSize = Math.toIntExact(Files.size(validStored));
    int maxFittingStoredSize = storedFileSize - (Zip.LOCHDR + "com/a/B.class".length());
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validStored, "ok_usz.jar", Zip.CENLEN, maxFittingStoredSize)))
        .isTrue();
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validStored, "oob_usz.jar", Zip.CENLEN, maxFittingStoredSize + 1)))
        .isFalse();
    assertThat(
            isOnlyEntrySupported(
                patchCenInt(validStored, "maxint_usz.jar", Zip.CENLEN, 0x7FFF_FFFF)))
        .isFalse();
    assertThat(
            isOnlyEntrySupported(patchCenInt(validStored, "big_usz.jar", Zip.CENLEN, 0x8000_0000)))
        .isFalse();
  }

  @Test
  public void edgeCases_rootPathLeadingSlashNonFastContainsAndBadEncoding() throws Exception {
    Path normalJar =
        writeJar("normal.jar", ImmutableMap.of("com/example/Ok.class", "ok-bytes"), null, false);

    // Root path (where Path.getFileName() returns null) falls back cleanly without throwing NPE.
    Path root = normalJar.getRoot();
    assertThat(LazyJarIndex.JarScan.tryScan(root)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(normalJar, root));
      JavaFileObject ok =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Ok", Kind.CLASS);
      assertThat(ok).isNotNull();
      assertThat(readString(ok)).isEqualTo("ok-bytes");

      // contains() on non-fast locations returns false (instead of IllegalArgumentException), and
      // getLocationForModule() returns null.
      assertThat(fast.contains(StandardLocation.SOURCE_PATH, ok)).isFalse();
      assertThat(fast.contains(StandardLocation.ANNOTATION_PROCESSOR_PATH, ok)).isFalse();
      assertThat(fast.getLocationForModule(StandardLocation.PATCH_MODULE_PATH, ok)).isNull();
    }

    // JAR with leading-slash entry falls back to JavacFileManager and matches its behavior.
    Path leadingSlashJar =
        writeJar("leading_slash.jar", ImmutableMap.of("/Foo.class", "leading-bytes"), null, false);
    assertThat(LazyJarIndex.JarScan.tryScan(leadingSlashJar)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(leadingSlashJar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(leadingSlashJar));
      assertThat(
              listBinaryNamesAndContents(
                  fast, StandardLocation.CLASS_PATH, "", EnumSet.of(Kind.CLASS), false))
          .containsExactlyElementsIn(
              listBinaryNamesAndContents(
                  standard, StandardLocation.CLASS_PATH, "", EnumSet.of(Kind.CLASS), false));
      JavaFileObject fastFoo =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "Foo", Kind.CLASS);
      JavaFileObject stdFoo =
          standard.getJavaFileForInput(StandardLocation.CLASS_PATH, "Foo", Kind.CLASS);
      assertThat(fastFoo == null).isEqualTo(stdFoo == null);
      if (fastFoo != null) {
        assertThat(readString(fastFoo)).isEqualTo(readString(stdFoo));
      }
    }

    // getCharContent() attributes encoding errors to the LazyJarFileObject via log.useSource().
    Path badEncodingJar = tempFolder.getRoot().toPath().resolve("bad_encoding.jar");
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(badEncodingJar))) {
      zos.putNextEntry(new ZipEntry("com/example/Bad.java"));
      zos.write(new byte[] {(byte) 0xFF, (byte) 0xFE});
      zos.closeEntry();
    }
    Context context = new Context();
    Options.instance(context).put("expandJarClassPaths", "false");
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    context.put(DiagnosticListener.class, diagnostics);
    try (FastClassPathFileManager fast = new FastClassPathFileManager(context, UTF_8)) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(badEncodingJar));
      JavaFileObject bad =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Bad", Kind.SOURCE);
      assertThat(bad).isNotNull();
      CharSequence unused = bad.getCharContent(/* ignoreEncodingErrors= */ false);
      assertThat(diagnostics.getDiagnostics()).isNotEmpty();
      assertThat(diagnostics.getDiagnostics().get(0).getSource()).isEqualTo(bad);
      assertThat(fast.log.currentSourceFile()).isNull();
    }
  }

  @Test
  public void fileObjectMetadataMatchesStandardJarFileObject() throws Exception {
    Path jar =
        writeJar(
            "meta with space.jar",
            ImmutableMap.of(
                ".class", "dot-class",
                "Root.class", "root-class",
                "com/example/Foo.class", "foo-class",
                "com/example/Foo bar.class", "space-class"),
            null,
            false);

    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jar));

      for (String pkg : ImmutableList.of("", "com.example")) {
        List<String> fastMeta = new ArrayList<>();
        for (JavaFileObject fo :
            fast.list(StandardLocation.CLASS_PATH, pkg, EnumSet.of(Kind.CLASS), false)) {
          fastMeta.add(
              fast.inferBinaryName(StandardLocation.CLASS_PATH, fo)
                  + "|"
                  + fo.getName()
                  + "|"
                  + fo.toUri());
        }
        List<String> stdMeta = new ArrayList<>();
        for (JavaFileObject fo :
            standard.list(StandardLocation.CLASS_PATH, pkg, EnumSet.of(Kind.CLASS), false)) {
          stdMeta.add(
              standard.inferBinaryName(StandardLocation.CLASS_PATH, fo)
                  + "|"
                  + fo.getName()
                  + "|"
                  + fo.toUri());
        }
        assertThat(fastMeta).containsExactlyElementsIn(stdMeta);
      }

      FileObject fastFoo =
          fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.CLASS);
      FileObject stdFoo =
          standard.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.Foo", Kind.CLASS);
      assertThat(fastFoo.getName()).isEqualTo(stdFoo.getName());
      assertThat(fastFoo.toUri()).isEqualTo(stdFoo.toUri());
    }
  }

  @Test
  public void duplicateEntriesWithinJarLastWinsAndAcrossJarsFirstWins() throws Exception {
    // Write two distinct entries of identical name length, then rename the second to duplicate the
    // first in both its local header and central directory entry.
    Path template =
        writeJar(
            "dup_template.jar",
            ImmutableMap.of(
                "com/dup/A.class", "first-in-jar1",
                "com/dup/B.class", "b-in-jar1",
                "com/dup/X.class", "second-in-jar1"),
            null,
            true);
    byte[] bytes = Files.readAllBytes(template);
    byte[] placeholder = "com/dup/X.class".getBytes(UTF_8);
    byte[] target = "com/dup/A.class".getBytes(UTF_8);
    int replaced = replaceAllBytes(bytes, placeholder, target);
    assertThat(replaced).isEqualTo(2); // local header + central directory
    Path dupJar1 = tempFolder.getRoot().toPath().resolve("dup1.jar");
    Files.write(dupJar1, bytes);
    Path dupJar2 =
        writeJar("dup2.jar", ImmutableMap.of("com/dup/A.class", "from-jar2"), null, true);

    assertThat(LazyJarIndex.JarScan.tryScan(dupJar1)).isNotNull();
    for (ImmutableList<Path> cp :
        ImmutableList.of(ImmutableList.of(dupJar1), ImmutableList.of(dupJar1, dupJar2))) {
      try (FastClassPathFileManager fast = newFastFileManager();
          JavacFileManager standard = newStandardFileManager()) {
        fast.setLocationFromPaths(StandardLocation.CLASS_PATH, cp);
        standard.setLocationFromPaths(StandardLocation.CLASS_PATH, cp);

        List<String> fastList =
            listBinaryNamesAndContents(
                fast, StandardLocation.CLASS_PATH, "com.dup", EnumSet.of(Kind.CLASS), false);
        List<String> stdList =
            listBinaryNamesAndContents(
                standard, StandardLocation.CLASS_PATH, "com.dup", EnumSet.of(Kind.CLASS), false);
        assertThat(fastList).containsExactlyElementsIn(stdList);
        if (cp.size() == 2) {
          assertThat(fastList.indexOf("com.dup.A=second-in-jar1"))
              .isLessThan(fastList.indexOf("com.dup.A=from-jar2"));
        }
        JavaFileObject fastA =
            fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.dup.A", Kind.CLASS);
        JavaFileObject stdA =
            standard.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.dup.A", Kind.CLASS);
        assertThat(readString(fastA)).isEqualTo("second-in-jar1");
        assertThat(readString(stdA)).isEqualTo("second-in-jar1");
      }
    }
  }

  @Test
  public void fallbackSegmentDoesNotExpandManifestClassPath() throws Exception {
    // FallbackSegment uses PLATFORM_CLASS_PATH so it never re-expands manifest Class-Path entries
    // even on a plain Context without expandJarClassPaths=false or a custom CacheFSInfo.
    Path extraJar =
        writeJar(
            "manifest_extra.jar", ImmutableMap.of("com/extra/Extra.class", "extra"), null, false);
    Path mrWithClassPath =
        writeJar(
            "mr_manifest_cp.jar",
            ImmutableMap.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\nMulti-Release: true\nClass-Path: "
                    + extraJar.getFileName()
                    + "\n",
                "META-INF/versions/21/com/mr/Mr.class",
                "v21"),
            null,
            false);
    try (FastClassPathFileManager plain = new FastClassPathFileManager(new Context(), UTF_8)) {
      plain.setLocationFromPaths(
          StandardLocation.PLATFORM_CLASS_PATH, ImmutableList.of(mrWithClassPath));
      assertThat(
              plain.getJavaFileForInput(
                  StandardLocation.PLATFORM_CLASS_PATH, "com.extra.Extra", Kind.CLASS))
          .isNull();
    }
  }

  @Test
  public void containsDoesNotTriggerIndexing() throws Exception {
    Path jarA = writeJar("contains_a.jar", ImmutableMap.of("com/a/A.class", "a"), null, false);
    Path jarOther =
        writeJar("contains_other.jar", ImmutableMap.of("com/o/O.class", "o"), null, false);

    JavaFileObject foA;
    JavaFileObject foOther;
    try (FastClassPathFileManager fm1 = newFastFileManager()) {
      fm1.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jarA, jarOther));
      foA = fm1.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.a.A", Kind.CLASS);
      foOther = fm1.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.o.O", Kind.CLASS);
    }

    // contains() checks getLocationAsPaths() directly without indexing the location, so a JAR
    // rewritten after contains() is indexed with its new contents on the first lookup.
    try (FastClassPathFileManager fm2 = newFastFileManager()) {
      fm2.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(jarA));
      assertThat(fm2.contains(StandardLocation.CLASS_PATH, foA)).isTrue();
      assertThat(fm2.contains(StandardLocation.CLASS_PATH, foOther)).isFalse();
      writeJar(jarA, ImmutableMap.of("com/a/B.class", "b"), null, false);
      assertThat(fm2.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.a.B", Kind.CLASS))
          .isNotNull();
    }
  }

  @Test
  public void malformedCentralDirectoryThrowsZipExceptionAndFallsBack() throws Exception {
    Path valid = writeJar("cen_valid.jar", ImmutableMap.of("com/m/M.class", "m"), null, false);
    byte[] bytes = Files.readAllBytes(valid);
    int eocdOffset = bytes.length - Zip.ENDHDR;
    int cdOffset =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(eocdOffset + Zip.ENDOFF);

    // Central directory larger than the archive, i.e. at a negative offset (rejected before
    // allocating a buffer for it).
    byte[] oversizedCd = bytes.clone();
    ByteBuffer.wrap(oversizedCd)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(eocdOffset + Zip.ENDSIZ, 0x7FFF_FFFF);
    // Corrupt CEN signature.
    byte[] badCenSignature = bytes.clone();
    badCenSignature[cdOffset] = 0;
    // CEN extra field extending past the end of the central directory.
    byte[] oversizedCenExtra = bytes.clone();
    ByteBuffer.wrap(oversizedCenExtra)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putChar(cdOffset + Zip.CENEXT, (char) 0x0400);
    // CEN header cut short by the end of the central directory.
    int truncatedLength = 30;
    byte[] truncatedCen = new byte[cdOffset + truncatedLength + Zip.ENDHDR];
    System.arraycopy(bytes, 0, truncatedCen, 0, cdOffset + truncatedLength);
    System.arraycopy(bytes, eocdOffset, truncatedCen, cdOffset + truncatedLength, Zip.ENDHDR);
    ByteBuffer.wrap(truncatedCen)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(cdOffset + truncatedLength + Zip.ENDSIZ, truncatedLength);

    ImmutableMap<String, byte[]> malformedJars =
        ImmutableMap.of(
            "oob_endsiz.jar", oversizedCd,
            "bad_censig.jar", badCenSignature,
            "oob_cenext.jar", oversizedCenExtra,
            "truncated_cen.jar", truncatedCen);
    for (Map.Entry<String, byte[]> entry : malformedJars.entrySet()) {
      Path jar = tempFolder.getRoot().toPath().resolve(entry.getKey());
      Files.write(jar, entry.getValue());
      assertThrows(ZipException.class, () -> scanCentralDirectory(jar));
      assertThat(LazyJarIndex.JarScan.tryScan(jar)).isNull();
    }
  }

  @Test
  public void corruptLocalHeaderThrowsZipExceptionOnRead() throws Exception {
    Path valid =
        writeJar("loc_valid.jar", ImmutableMap.of("com/example/A.class", "payload"), null, true);

    // 1. Corrupt LOCSIG (bytes 0..3) while leaving CEN/EOCD intact.
    byte[] badSigBytes = Files.readAllBytes(valid);
    badSigBytes[0] = 0;
    badSigBytes[1] = 0;
    Path badSigJar = tempFolder.getRoot().toPath().resolve("bad_locsig.jar");
    Files.write(badSigJar, badSigBytes);
    assertThat(LazyJarIndex.JarScan.tryScan(badSigJar)).isNotNull();

    // 2. Inflate LOCEXT within EXTRA_FIELD_SLACK (<= 128) so LOCHDR + name + locExt + size
    // exceeds the clamped buffer limit (fileSize - offset).
    byte[] badExtSlackBytes = Files.readAllBytes(valid);
    ByteBuffer.wrap(badExtSlackBytes)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putChar(Zip.LOCEXT, (char) 100);
    Path badExtSlackJar = tempFolder.getRoot().toPath().resolve("bad_locext_slack.jar");
    Files.write(badExtSlackJar, badExtSlackBytes);
    assertThat(LazyJarIndex.JarScan.tryScan(badExtSlackJar)).isNotNull();

    // 3. Inflate LOCEXT beyond EXTRA_FIELD_SLACK (> 128) past EOF.
    byte[] badExtLargeBytes = Files.readAllBytes(valid);
    ByteBuffer.wrap(badExtLargeBytes)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putChar(Zip.LOCEXT, (char) 500);
    Path badExtLargeJar = tempFolder.getRoot().toPath().resolve("bad_locext_large.jar");
    Files.write(badExtLargeJar, badExtLargeBytes);
    assertThat(LazyJarIndex.JarScan.tryScan(badExtLargeJar)).isNotNull();

    for (Path badJar : ImmutableList.of(badSigJar, badExtSlackJar, badExtLargeJar)) {
      try (FastClassPathFileManager fast = newFastFileManager()) {
        fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(badJar));
        JavaFileObject fo =
            fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.example.A", Kind.CLASS);
        assertThat(fo).isNotNull();
        assertThrows(ZipException.class, () -> readString(fo));
      }
    }
  }

  @Test
  public void prependedStubAndEncryptedEntriesFallBack() throws Exception {
    Path baseJar =
        writeJar("stub_base.jar", ImmutableMap.of("com/stub/Stub.class", "stub-bytes"), null, true);

    // Prepend an executable shell stub (locpos > 0) without adjusting CENOFF/ENDOFF.
    byte[] stubPrefix = "#!/bin/sh\nexit 0\n".getBytes(UTF_8);
    byte[] baseBytes = Files.readAllBytes(baseJar);
    byte[] prefixed = new byte[stubPrefix.length + baseBytes.length];
    System.arraycopy(stubPrefix, 0, prefixed, 0, stubPrefix.length);
    System.arraycopy(baseBytes, 0, prefixed, stubPrefix.length, baseBytes.length);
    Path stubJar = tempFolder.getRoot().toPath().resolve("prefixed_stub.jar");
    Files.write(stubJar, prefixed);

    assertThat(LazyJarIndex.JarScan.tryScan(stubJar)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(stubJar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(stubJar));
      assertThat(
              listBinaryNamesAndContents(
                  fast, StandardLocation.CLASS_PATH, "com.stub", EnumSet.of(Kind.CLASS), false))
          .containsExactlyElementsIn(
              listBinaryNamesAndContents(
                  standard,
                  StandardLocation.CLASS_PATH,
                  "com.stub",
                  EnumSet.of(Kind.CLASS),
                  false));
      assertThat(
              readString(
                  fast.getJavaFileForInput(
                      StandardLocation.CLASS_PATH, "com.stub.Stub", Kind.CLASS)))
          .isEqualTo("stub-bytes");
    }

    // Encrypted entry (CENFLG bit 0 set) falls back to JavacFileManager (which throws
    // ZipException).
    Path encryptedJar = patchCen(baseJar, "encrypted.jar", Zip.CENFLG, (short) 1);
    assertThat(isOnlyEntrySupported(encryptedJar)).isFalse();
    assertThat(LazyJarIndex.JarScan.tryScan(encryptedJar)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(encryptedJar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(encryptedJar));
      assertThrows(
          ZipException.class,
          () -> fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.stub.Stub", Kind.CLASS));
      assertThrows(
          ZipException.class,
          () ->
              standard.getJavaFileForInput(
                  StandardLocation.CLASS_PATH, "com.stub.Stub", Kind.CLASS));
    }
  }

  @Test
  public void zip64EndRecordWithSentinelOffsetUsesFastPath() throws Exception {
    Path baseJar =
        writeJar("zip64_base.jar", ImmutableMap.of("com/z/Z.class", "z-bytes"), null, false);
    byte[] bytes = Files.readAllBytes(baseJar);
    ByteBuffer in = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    int eocdOffset = bytes.length - Zip.ENDHDR;
    long entryCount = in.getChar(eocdOffset + Zip.ENDTOT);
    long cdSize = Integer.toUnsignedLong(in.getInt(eocdOffset + Zip.ENDSIZ));
    long cdOffset = Integer.toUnsignedLong(in.getInt(eocdOffset + Zip.ENDOFF));

    // Like singlejar, append ZIP64 end records and store sentinels in the regular EOCD record.
    ByteBuffer out =
        ByteBuffer.allocate(eocdOffset + Zip.ZIP64_ENDHDR + Zip.ZIP64_LOCHDR + Zip.ENDHDR)
            .order(ByteOrder.LITTLE_ENDIAN);
    out.put(bytes, 0, eocdOffset);
    out.putInt(Zip.ZIP64_ENDSIG)
        .putLong(Zip.ZIP64_ENDHDR - 12) // size of the rest of the ZIP64 EOCD record
        .putShort((short) 45) // version made by
        .putShort((short) 45) // version needed to extract
        .putInt(0) // number of this disk
        .putInt(0) // disk with the start of the central directory
        .putLong(entryCount) // entries on this disk
        .putLong(entryCount) // total entries
        .putLong(cdSize)
        .putLong(cdOffset);
    out.putInt(Zip.ZIP64_LOCSIG)
        .putInt(0) // disk with the ZIP64 EOCD record
        .putLong(eocdOffset) // offset of the ZIP64 EOCD record
        .putInt(1); // total number of disks
    out.putInt((int) ZipFile.ENDSIG)
        .putShort((short) 0) // number of this disk
        .putShort((short) 0) // disk with the start of the central directory
        .putShort((short) Zip.ZIP64_MAGICCOUNT) // entries on this disk
        .putShort((short) Zip.ZIP64_MAGICCOUNT) // total entries
        .putInt((int) Zip.ZIP64_MAGICVAL) // central directory size
        .putInt((int) Zip.ZIP64_MAGICVAL) // central directory offset
        .putShort((short) 0); // comment length
    Path zip64Jar = tempFolder.getRoot().toPath().resolve("zip64_sentinel.jar");
    Files.write(zip64Jar, out.array());

    assertThat(LazyJarIndex.JarScan.tryScan(zip64Jar)).isNotNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(zip64Jar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(zip64Jar));
      for (JavacFileManager fm : ImmutableList.of(fast, standard)) {
        assertThat(
                listBinaryNamesAndContents(
                    fm, StandardLocation.CLASS_PATH, "com.z", EnumSet.of(Kind.CLASS), false))
            .containsExactly("com.z.Z=z-bytes");
      }
    }
  }

  @Test
  public void doubleSlashAndDotSegmentsFallBack() throws Exception {
    // Double-slash entry paths normalize in ZipFileSystem; LazyJarIndex must fall back.
    Path doubleSlashJar =
        writeJar(
            "double_slash.jar",
            ImmutableMap.of(
                "com//ds/First.class", "first-bytes",
                "com/ds//Second.class", "second-bytes"),
            null,
            false);
    assertThat(LazyJarIndex.JarScan.tryScan(doubleSlashJar)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(doubleSlashJar));
      standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(doubleSlashJar));
      assertThat(
              listBinaryNamesAndContents(
                  fast, StandardLocation.CLASS_PATH, "com.ds", EnumSet.of(Kind.CLASS), false))
          .containsExactlyElementsIn(
              listBinaryNamesAndContents(
                  standard, StandardLocation.CLASS_PATH, "com.ds", EnumSet.of(Kind.CLASS), false));
      assertThat(
              readString(
                  fast.getJavaFileForInput(
                      StandardLocation.CLASS_PATH, "com.ds.First", Kind.CLASS)))
          .isEqualTo("first-bytes");
      assertThat(
              readString(
                  fast.getJavaFileForInput(
                      StandardLocation.CLASS_PATH, "com.ds.Second", Kind.CLASS)))
          .isEqualTo("second-bytes");
    }

    // META-INF//versions/... must not miss the multi-release fallback.
    Path mrDoubleSlashJar =
        writeJar(
            "mr_double_slash.jar",
            ImmutableMap.of(
                "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMulti-Release: true\n",
                "com/mr/Mr.class", "base-mr",
                "META-INF//versions/21/com/mr/Mr.class", "v21-mr"),
            null,
            false);
    assertThat(LazyJarIndex.JarScan.tryScan(mrDoubleSlashJar)).isNull();
    try (FastClassPathFileManager fast = newFastFileManager();
        JavacFileManager standard = newStandardFileManager()) {
      fast.handleOption(Option.MULTIRELEASE.primaryName, ImmutableList.of("21").iterator());
      standard.handleOption(Option.MULTIRELEASE.primaryName, ImmutableList.of("21").iterator());
      fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(mrDoubleSlashJar));
      standard.setLocationFromPaths(
          StandardLocation.CLASS_PATH, ImmutableList.of(mrDoubleSlashJar));
      assertThat(
              readString(
                  fast.getJavaFileForInput(StandardLocation.CLASS_PATH, "com.mr.Mr", Kind.CLASS)))
          .isEqualTo(
              readString(
                  standard.getJavaFileForInput(
                      StandardLocation.CLASS_PATH, "com.mr.Mr", Kind.CLASS)));
    }

    // "." and ".." segments (file or directory entries) fall back and throw ZipException like
    // ZipFileSystem.
    ImmutableList<String> dotEntries =
        ImmutableList.of("com/./Dot.class", "com/../DotDot.class", "com/example/.", "com/../");
    for (int i = 0; i < dotEntries.size(); i++) {
      String badEntry = dotEntries.get(i);
      Path dotJar =
          writeJar(
              "dot_" + i + ".jar",
              ImmutableMap.of(badEntry, badEntry.endsWith("/") ? "" : "bytes"),
              null,
              false);
      assertThat(LazyJarIndex.JarScan.tryScan(dotJar)).isNull();
      try (FastClassPathFileManager fast = newFastFileManager();
          JavacFileManager standard = newStandardFileManager()) {
        fast.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(dotJar));
        standard.setLocationFromPaths(StandardLocation.CLASS_PATH, ImmutableList.of(dotJar));
        assertThrows(
            ZipException.class,
            () -> fast.list(StandardLocation.CLASS_PATH, "com", EnumSet.of(Kind.CLASS), false));
        assertThrows(
            ZipException.class,
            () -> standard.list(StandardLocation.CLASS_PATH, "com", EnumSet.of(Kind.CLASS), false));
      }
    }
  }

  private static boolean isOnlyEntrySupported(Path jar) throws IOException {
    try (FileChannel chan = FileChannel.open(jar, READ)) {
      Zip.CentralDirectory cd = Zip.CentralDirectory.read(jar, chan);
      return cd.isSupportedEntry(0);
    }
  }

  private static void scanCentralDirectory(Path jar) throws IOException {
    try (FileChannel chan = FileChannel.open(jar, READ)) {
      Zip.CentralDirectory.read(jar, chan).forEachEntry((cdindex, buf, offset, length) -> {});
    }
  }

  private Path patchCen(Path sourceJar, String newName, int fieldOffset, short value)
      throws IOException {
    byte[] bytes = Files.readAllBytes(sourceJar);
    int cenStart = findFirstCenOffset(bytes);
    bytes[cenStart + fieldOffset] = (byte) (value & 0xFF);
    bytes[cenStart + fieldOffset + 1] = (byte) ((value >>> 8) & 0xFF);
    Path out = tempFolder.getRoot().toPath().resolve(newName);
    Files.write(out, bytes);
    return out;
  }

  private Path patchCenInt(Path sourceJar, String newName, int fieldOffset, int value)
      throws IOException {
    byte[] bytes = Files.readAllBytes(sourceJar);
    int cenStart = findFirstCenOffset(bytes);
    bytes[cenStart + fieldOffset] = (byte) (value & 0xFF);
    bytes[cenStart + fieldOffset + 1] = (byte) ((value >>> 8) & 0xFF);
    bytes[cenStart + fieldOffset + 2] = (byte) ((value >>> 16) & 0xFF);
    bytes[cenStart + fieldOffset + 3] = (byte) ((value >>> 24) & 0xFF);
    Path out = tempFolder.getRoot().toPath().resolve(newName);
    Files.write(out, bytes);
    return out;
  }

  private static int findFirstCenOffset(byte[] zipBytes) {
    for (int i = 0; i <= zipBytes.length - 4; i++) {
      if (zipBytes[i] == 'P'
          && zipBytes[i + 1] == 'K'
          && zipBytes[i + 2] == 1
          && zipBytes[i + 3] == 2) {
        return i;
      }
    }
    throw new AssertionError("No CEN header found");
  }

  private static int replaceAllBytes(byte[] haystack, byte[] needle, byte[] replacement) {
    int count = 0;
    for (int i = 0; i <= haystack.length - needle.length; i++) {
      boolean match = true;
      for (int j = 0; j < needle.length; j++) {
        if (haystack[i + j] != needle[j]) {
          match = false;
          break;
        }
      }
      if (match) {
        System.arraycopy(replacement, 0, haystack, i, replacement.length);
        count++;
        i += needle.length - 1;
      }
    }
    return count;
  }

  private static FastClassPathFileManager newFastFileManager() {
    Context context = new Context();
    Options.instance(context).put("expandJarClassPaths", "false");
    return new FastClassPathFileManager(context, UTF_8);
  }

  private static FastClassPathFileManager newFastFileManager(int maxOpenChannels) {
    Context context = new Context();
    Options.instance(context).put("expandJarClassPaths", "false");
    return new FastClassPathFileManager(context, UTF_8, maxOpenChannels);
  }

  private static JavacFileManager newStandardFileManager() {
    Context context = new Context();
    Options.instance(context).put("expandJarClassPaths", "false");
    return new JavacFileManager(context, /* register= */ true, UTF_8);
  }

  private static List<String> listBinaryNamesAndContents(
      JavacFileManager fm,
      StandardLocation location,
      String packageName,
      Set<Kind> kinds,
      boolean recurse)
      throws IOException {
    List<String> result = new ArrayList<>();
    for (JavaFileObject fo : fm.list(location, packageName, kinds, recurse)) {
      result.add(fm.inferBinaryName(location, fo) + "=" + readString(fo));
    }
    return result;
  }

  private static String readString(FileObject fo) throws IOException {
    try (InputStream in = fo.openInputStream()) {
      return new String(in.readAllBytes(), UTF_8);
    }
  }

  private Path writeJar(String name, Map<String, String> entries, String comment, boolean stored)
      throws IOException {
    Path jarPath = tempFolder.getRoot().toPath().resolve(name);
    writeJar(jarPath, entries, comment, stored);
    return jarPath;
  }

  private static void writeJar(
      Path jarPath, Map<String, String> entries, String comment, boolean stored)
      throws IOException {
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(jarPath))) {
      if (comment != null) {
        zos.setComment(comment);
      }
      for (Map.Entry<String, String> e : entries.entrySet()) {
        byte[] bytes = e.getValue().getBytes(UTF_8);
        ZipEntry entry = new ZipEntry(e.getKey());
        if (stored) {
          entry.setMethod(ZipEntry.STORED);
          entry.setSize(bytes.length);
          entry.setCompressedSize(bytes.length);
          CRC32 crc = new CRC32();
          crc.update(bytes);
          entry.setCrc(crc.getValue());
        }
        zos.putNextEntry(entry);
        zos.write(bytes);
        zos.closeEntry();
      }
    }
  }
}
